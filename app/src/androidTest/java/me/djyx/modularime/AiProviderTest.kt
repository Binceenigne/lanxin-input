package me.djyx.modularime

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.ai.CompletionClient
import me.djyx.modularime.data.SecretStore
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Opt-in real provider smoke test. Synthetic text/image only; credentials are never APK assets. */
@RunWith(AndroidJUnit4::class)
class AiProviderTest {
    @Test fun realFlashTextAndThreeParallelImageReplies(){
        assumeTrue(InstrumentationRegistry.getArguments().getString("externalAi")=="true")
        val inst=InstrumentationRegistry.getInstrumentation();val context=inst.targetContext
        val staged=java.io.File(context.filesDir,"ai-test-key")
        if(staged.isFile){val key=staged.readText().trim();staged.delete();SecretStore(context).put("apiKey",key)}
        val key=SecretStore(context).get("apiKey");assertTrue("Private test credential missing",key.isNotBlank())
        context.getSharedPreferences("preferences",0).edit()
            .putString("apiBase","https://nl.easyclin.cn/v1").putString("model","deepseek-flash")
            .putBoolean("aiConsent",true).putString("aiApps","me.djyx.modularime.test")
            .putBoolean("aiWake",true).putBoolean("aiInline",false).putBoolean("aiInputMode",false).putBoolean("aiProofread",false).commit()
        val config=CompletionClient.Config(baseUrl="https://nl.easyclin.cn/v1",key=key,model="deepseek-flash")
        val clients=List(3){CompletionClient()}
        val failures=java.util.Collections.synchronizedList(mutableListOf<String>())
        try {
            val textDone=CountDownLatch(1)
            clients[0].requestWork(config,CompletionClient.Work("","用中文写一句欢迎使用蓝心输入法的话，不超过20字",CompletionClient.Task.WRITE,maxChars=80)){event->
                when(event){is CompletionClient.Event.Text->if(event.done){if(event.text.isBlank())failures.add("empty text");textDone.countDown()};is CompletionClient.Event.Error->{failures.add(event.message);textDone.countDown()}}
            }
            assertTrue("Text provider timeout",textDone.await(60,TimeUnit.SECONDS));assertTrue(failures.joinToString(),failures.isEmpty())
            val bitmap=Bitmap.createBitmap(640,320,Bitmap.Config.ARGB_8888)
            Canvas(bitmap).apply {drawColor(Color.WHITE);drawText("Friend: Meet at 3 PM?",30f,120f,Paint(Paint.ANTI_ALIAS_FLAG).apply {textSize=34f;color=Color.BLACK})}
            val image=ByteArrayOutputStream().use {bitmap.compress(Bitmap.CompressFormat.JPEG,70,it);it.toByteArray()};bitmap.recycle()
            val replyDone=CountDownLatch(3);val lengths=IntArray(3)
            repeat(3){i->clients[i].requestWork(config,CompletionClient.Work("","根据图片对话回复一句英文，不超过20个单词",CompletionClient.Task.REPLY,"en",image,i,512,if(i==0)"disabled"else if(i==1)"low"else"medium",160)){event->
                when(event){is CompletionClient.Event.Text->if(event.done){lengths[i]=event.text.length;replyDone.countDown()};is CompletionClient.Event.Error->{failures.add("variant $i: ${event.message}");replyDone.countDown()}}
            }}
            image.fill(0)
            assertTrue("Reply provider timeout",replyDone.await(90,TimeUnit.SECONDS))
            assertTrue(failures.joinToString(),failures.isEmpty());assertTrue(lengths.all {it>0})
        }finally {clients.forEach {it.close()};staged.delete()}
    }
}
