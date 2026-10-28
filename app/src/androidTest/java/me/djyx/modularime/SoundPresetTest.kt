package me.djyx.modularime

import android.media.MediaPlayer
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.data.AppPrefs
import me.djyx.modularime.ui.Feedback
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.MessageDigest

@RunWith(AndroidJUnit4::class)
class SoundPresetTest {
    @Test fun synthesizedPresetsAreDistinctPlayableShortWavFiles(){
        val i=InstrumentationRegistry.getInstrumentation();val context=i.targetContext
        val prefs=AppPrefs(context);val saved=prefs.text("soundPreset","system");val enabled=prefs.flag("sound")
        val feedback=Feedback(context,prefs);val hashes=mutableSetOf<String>()
        try {
            for(name in listOf("soft","crisp","wood","glass")){
                i.runOnMainSync {prefs.put("soundPreset",name);prefs.put("sound",true);feedback.reload()}
                val file=File(context.cacheDir,"key-preset-v1-$name.wav")
                val player=MediaPlayer()
                try {player.setDataSource(file.path);player.prepare();assertTrue(player.duration in 50..120)}finally{player.release()}
                hashes.add(MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString(""){"%02x".format(it)})
            }
            assertEquals(4,hashes.size)
        }finally{i.runOnMainSync {feedback.close();prefs.put("soundPreset",saved);prefs.put("sound",enabled)}}
    }
}
