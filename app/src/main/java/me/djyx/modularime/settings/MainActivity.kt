package me.djyx.modularime.settings

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import me.djyx.modularime.BuildConfig
import me.djyx.modularime.R
import me.djyx.modularime.ai.CompletionClient
import me.djyx.modularime.core.*
import me.djyx.modularime.data.*
import me.djyx.modularime.handwriting.InkProvider
import java.io.File
import java.util.concurrent.Executors

class MainActivity:ComponentActivity() {
    private lateinit var prefs:AppPrefs
    private lateinit var secrets:SecretStore
    private val ink=InkProvider()
    private val testClient=CompletionClient()
    private val io=Executors.newSingleThreadExecutor()
    private var notice by mutableStateOf("")
    private val imagePicker=registerForActivityResult(ActivityResultContracts.OpenDocument()){uri->if(uri!=null)importAsset(uri,true)}
    private val audioPicker=registerForActivityResult(ActivityResultContracts.OpenDocument()){uri->if(uri!=null)importAsset(uri,false)}
    override fun onCreate(state:Bundle?){super.onCreate(state);prefs=AppPrefs(this);secrets=SecretStore(this)
        setContent {MaterialTheme(colorScheme=if(isSystemInDarkTheme())darkColorScheme()else lightColorScheme()) {
            Surface(modifier=Modifier.fillMaxSize()) {SettingsScreen()}
        }}
    }
    override fun onDestroy(){testClient.close();ink.close();io.shutdown();super.onDestroy()}
    private fun importAsset(uri:Uri,isImage:Boolean){notice="正在验证导入文件…";io.execute {
        val temp=File(cacheDir,if(isImage)"image-import.tmp"else"sound-import.tmp")
        val result=runCatching {
            contentResolver.openInputStream(uri).use {input->requireNotNull(input);temp.outputStream().use {out->
                val buffer=ByteArray(8192);var total=0;while(true){val n=input.read(buffer);if(n<0)break;total+=n;require(total<=if(isImage)8*1024*1024 else 2*1024*1024){"文件过大"};out.write(buffer,0,n)}
            }}
            val target=File(filesDir,if(isImage)"keyboard-background"else"key-sound")
            val staged=File(filesDir,target.name+".new")
            if(isImage) {
                val options=BitmapFactory.Options().apply {inJustDecodeBounds=true};BitmapFactory.decodeFile(temp.path,options)
                require(options.outWidth in 1..30000 && options.outHeight in 1..30000){"无法解析图片尺寸"}
                options.inJustDecodeBounds=false;options.inSampleSize=1
                while(options.outWidth/options.inSampleSize>2048 || options.outHeight/options.inSampleSize>2048)options.inSampleSize*=2
                val bitmap=BitmapFactory.decodeFile(temp.path,options)?:error("图片格式不支持")
                staged.outputStream().use {check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))};bitmap.recycle()
            }else {
                val retriever=MediaMetadataRetriever()
                try {retriever.setDataSource(temp.path);val duration=retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?:0L;require(duration in 1..1000){"音效必须小于等于 1 秒"}}finally{retriever.release()}
                temp.copyTo(staged,true)
            }
            check(staged.renameTo(target)){"无法保存文件"}
        }
        temp.delete();runOnUiThread {notice=if(result.isSuccess)"导入完成；重新打开键盘生效"else"导入失败：请使用不超过 8 MB 的图片或不超过 1 秒 / 2 MB 的短音频"}
    }}
    @Composable private fun SettingsScreen(){
        var page by remember {mutableIntStateOf(0)}
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Text(stringResource(R.string.app_name),style=MaterialTheme.typography.headlineMedium,modifier=Modifier.padding(20.dp,16.dp,20.dp,2.dp))
            Text("${BuildConfig.VERSION_NAME} · 原生开发初版",style=MaterialTheme.typography.labelLarge,modifier=Modifier.padding(horizontal=20.dp))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(12.dp,8.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                listOf("开始","外观","工具","AI","手写 / 语音","隐私").forEachIndexed {i,label->FilterChip(selected=page==i,onClick={page=i},label={Text(label)})}
            }
            if(notice.isNotEmpty())Text(notice,modifier=Modifier.padding(horizontal=20.dp,vertical=6.dp),color=MaterialTheme.colorScheme.primary)
            key(page) {Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(20.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
                when(page){0->Welcome();1->Appearance();2->Tools();3->AI();4->Models();5->Privacy()}
                Spacer(Modifier.height(32.dp))
            }}
        }
    }
    @Composable private fun Heading(title:String,body:String="") {Text(title,style=MaterialTheme.typography.titleLarge);if(body.isNotBlank())Text(body,style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)}
    @Composable private fun Toggle(key:String,title:String,detail:String="",default:Boolean=false){
        var checked by remember(key){mutableStateOf(prefs.flag(key,default))}
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){Column(Modifier.weight(1f)){Text(title);if(detail.isNotEmpty())Text(detail,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)};Switch(checked=checked,onCheckedChange={checked=it;prefs.put(key,it)})}
    }
    @Composable private fun Field(key:String,label:String,default:String="",multiline:Boolean=false){
        var text by remember(key){mutableStateOf(prefs.text(key,default))}
        OutlinedTextField(value=text,onValueChange={value->if(value.length<=8192){text=value;prefs.put(key,value)}},label={Text(label)},modifier=Modifier.fillMaxWidth(),singleLine=!multiline,minLines=if(multiline)3 else 1)
    }
    @Composable private fun Range(key:String,title:String,low:Int,high:Int,default:Int){
        var value by remember(key){mutableFloatStateOf(prefs.number(key,default).coerceIn(low,high).toFloat())}
        Text("$title：${value.toInt()}");Slider(value=value,onValueChange={value=it;prefs.put(key,it.toInt())},valueRange=low.toFloat()..high.toFloat(),steps=if(high-low<30)high-low-1 else 0)
    }
    @Composable private fun Choice(key:String,title:String,values:List<Pair<String,String>>,default:String){
        var selected by remember(key){mutableStateOf(prefs.text(key,default))}
        Text(title,style=MaterialTheme.typography.titleSmall)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)){values.forEach {(id,label)->FilterChip(selected=selected==id,onClick={selected=id;prefs.put(key,id)},label={Text(label)})}}
    }
    @Composable private fun Welcome(){
        Heading("先启用，再选择","这不是网页键盘。系统会显示输入法的标准隐私警告，请按自己的意愿启用。云端 AI 默认关闭。")
        Button(onClick={startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))},modifier=Modifier.fillMaxWidth()){Text("1 · 打开系统输入法设置")}
        OutlinedButton(onClick={getSystemService(InputMethodManager::class.java).showInputMethodPicker()},modifier=Modifier.fillMaxWidth()){Text(stringResource(R.string.select_ime))}
        Text("3 · 在这里测试真实输入",style=MaterialTheme.typography.titleMedium)
        AndroidView(factory={context->EditText(context).apply {hint="输入 nihao，试试中文候选与上滑数字";minLines=3;setTextColor(android.graphics.Color.DKGRAY);setBackgroundColor(0xffeef2f8.toInt());setPadding(24,20,24,20)}},modifier=Modifier.fillMaxWidth().height(140.dp))
        Choice("mode","默认输入模式",listOf("ZH26" to "中文26","ZH9" to "中文9（实验）","EN26" to "英文26"),"ZH26")
        Text("中文由 Rime + 白霜精简词库解码。首次进入会在本机部署词库，期间可切换英文。九键初版使用数字拼音棱镜，尚无独立读音锁定条；须经真机验收后再作主力输入法。")
        Heading("初版范围","设置保存后，重新打开键盘生效。当前不包含 ONNX 权重、Sherpa 离线语音包、整句英语词库或全屏手写；这些入口没有伪装成已完成的能力。")
        Text("源码版本 ${BuildConfig.VERSION_NAME} · GPL-3.0-or-later\n第三方组件保留各自许可证；词库来源和构建方式见交付包 docs/ 与 third_party/。")
    }
    @Composable private fun Appearance(){
        Heading("外观与触感","保持 v0.3：裸键、左侧拼音浮块、右侧 AI 浮块、独立候选栏。主题不改变控件层次。")
        Choice("colorMode","亮暗策略",listOf("custom" to "所选主题","system" to "跟随系统","dark" to "固定深色"),"custom")
        var theme by remember {mutableStateOf(prefs.text("theme","blue"))}
        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)){ThemeTokens.presets.forEach {t->FilterChip(theme==t.id,{theme=t.id;prefs.put("theme",t.id)},label={Text(t.title)})}}
        Choice("keyStyle","按键外观",listOf("bare" to "无键帽","outline" to "描边","filled" to "填充"),"bare")
        Range("keyHeight","每行按键高度 dp",42,78,60);Range("radiusDp","圆角 dp",0,24,8);Range("borderDp","边框 dp",0,3,0);Range("gapDp","视觉间距 dp",0,8,2)
        Text("自定义 HEX 色值（#RRGGBB 或 #AARRGGBB）；无效值回退到预设。透明度过低可能影响可读性。")
        val base=ThemeTokens.get(theme)
        val colors=listOf("canvas" to ("键盘底色" to base.canvas),"candidate" to ("候选栏" to base.candidate),"label" to ("文字" to base.label),"muted" to ("副字符" to base.muted),"accent" to ("强调色 1" to base.accent),"accent2" to ("强调色 2" to base.accent2),"fill" to ("键帽填充" to base.fill),"border" to ("描边颜色" to base.border))
        key(theme){colors.forEach {(id,pair)->Field("color.$theme.$id",pair.first,"#%08X".format(pair.second))}}
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){OutlinedButton(onClick={imagePicker.launch(arrayOf("image/*"))}){Text("导入背景图片")};TextButton(onClick={File(filesDir,"keyboard-background").delete();notice="已移除背景图片"}){Text("移除")}}
        Range("imageOpacity","背景图不透明度 %",0,100,60)
        Toggle("animations","按键与面板动画","遵守系统动画关闭设置",true)
        Toggle("haptic","按键震动","遵守系统触觉、静音与勿扰设置",true)
        Range("vibrationMs","自定义震动 ms（0 为系统触觉）",0,40,0);Range("amplitude","震动幅度（仅支持的设备）",1,255,80)
        Toggle("sound","按键音效","默认关闭；导入资源最多 1 秒，静音/勿扰中不播放")
        Range("volume","音效音量 %",0,100,25)
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){OutlinedButton(onClick={audioPicker.launch(arrayOf("audio/*"))}){Text("导入短音效")};TextButton(onClick={File(filesDir,"key-sound").delete();notice="已恢复系统按键音效"}){Text("移除")}}
    }
    @Composable private fun Tools(){
        Heading("工具栏与下栏","工具栏最多显示 6 项。输入拼音时同一行切换成本地候选，不额外占用高度。")
        ActionOrder("toolbar","顶部工具栏",Layouts.defaultToolbar,6)
        Choice("bottomMode","底部栏",listOf("system" to "系统原生","accessory" to "自定义扩展栏"),"system")
        Text("自定义栏位于系统导航区域上方，不改写 Android 的手势条或厂商导航按钮。")
        ActionOrder("bottomActions","扩展下栏",listOf("ime","hide"),6)
        TextButton(onClick={prefs.resetToolbar();notice="已恢复工具栏；切换设置页后显示新配置"}){Text("恢复工具栏默认值")}
        Toggle("flick","上滑输入副字符","向上滑动越过阈值后抬手，仅提交数字/符号",true)
        Toggle("longPressHints","长按输入副字符","不移动时长按约 420 ms，松手输入",true)
        Range("flickDp","上滑阈值 dp",12,32,16)
        Field("flickMap","自定义上滑映射（每行 q=1）","",true)
        Field("phrases","常用语（每行一条）","你好\n谢谢\n稍后回复你",true)
        Text("剪贴板仅在主动打开面板时读取；不会后台持续收集。Emoji 初版提供常用 Unicode 网格；搜索、最近使用和肤色面板尚未加入。")
    }
    @Composable private fun ActionOrder(key:String,title:String,defaults:List<String>,max:Int){
        var items by remember(key){mutableStateOf(prefs.actionList(key,defaults,max))}
        fun save(value:List<String>){items=value;prefs.put(key,value.joinToString(","))}
        Text(title,style=MaterialTheme.typography.titleMedium)
        items.forEachIndexed {i,id->Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){Text(Layouts.actions[id].orEmpty(),Modifier.weight(1f));TextButton(enabled=i>0,onClick={val list=items.toMutableList();list[i]=list[i-1];list[i-1]=id;save(list)}){Text("上移")};TextButton(enabled=items.size>1,onClick={save(items.filterIndexed {index,_->index!=i})}){Text("移除")}}}
        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)){Layouts.actions.filterKeys {it !in items}.forEach {(id,label)->OutlinedButton(enabled=items.size<max,onClick={save(items+id)}){Text("+ $label")}}}
    }
    @Composable private fun AI(){
        Heading("AI 流式补全","只写入右上独立浮块，普通候选不参与 AI 排序。生成完毕后点击采用；长按浮块关闭。本版实现 Chat Completions SSE，不兼容的协议会明确报错。")
        Toggle("aiConsent","允许云端 AI 输入增强","启用后，白名单应用中最多 80 个光标前字符及当前待提交短语会发给下方配置的服务商。服务商可能留存请求；你需自行确认其政策。默认不上传。")
        Field("apiBase","HTTPS Base URL，例如 https://example.com/v1")
        Field("model","模型名称")
        var key by remember {mutableStateOf(runCatching {secrets.get("apiKey")}.getOrDefault(""))}
        var visible by remember {mutableStateOf(false)}
        OutlinedTextField(value=key,onValueChange={if(it.length<=8192)key=it},label={Text("API Key（Android Keystore 加密保存）")},singleLine=true,modifier=Modifier.fillMaxWidth(),visualTransformation=if(visible)VisualTransformation.None else PasswordVisualTransformation(),trailingIcon={TextButton(onClick={visible=!visible}){Text(if(visible)"隐藏"else"显示")}})
        Button(onClick={runCatching {secrets.put("apiKey",key)}.onSuccess {notice="密钥已加密保存"}.onFailure {notice="密钥保存失败；没有退回明文存储"}}){Text("保存密钥")}
        Field("aiApps","允许发送上下文的应用包名（每行一个；无通配符）","",true)
        val current=intent.getStringExtra("editorPackage").orEmpty()
        if(current.isNotEmpty())OutlinedButton(onClick={val lines=prefs.text("aiApps").lines().filter {it.isNotBlank()}.toMutableSet();lines.add(current);prefs.put("aiApps",lines.joinToString("\n"));notice="已加入 $current；切换设置页后刷新白名单"}){Text("允许当前来源应用：$current")}
        Text("本应用测试框包名：me.djyx.modularime。密码、数字、电话、禁止个性化学习字段和私密模式始终禁用云端补全。")
        Range("aiDelay","停顿后请求 ms",200,1500,350)
        var result by remember {mutableStateOf("")}
        OutlinedButton(onClick={result="连接中…";val stored=runCatching {secrets.get("apiKey")}.getOrDefault("");testClient.request(CompletionClient.Config(prefs.text("apiBase"),stored,prefs.text("model")),CompletionClient.Query(SessionStamp(0,0),"你好，今天", "", "zh")){event->result=when(event){is CompletionClient.Event.Text->event.text+if(event.done)" · 完成"else"▏";is CompletionClient.Event.Error->event.message}}}){Text("测试流式连接（仅发送固定测试句）")}
        if(result.isNotBlank())Text(result)
        TextButton(onClick={testClient.cancel();result="已取消"}){Text("停止测试")}
        Text("兼容端点必须支持 stream=true 与 choices[0].delta.content。HTTPS 重定向不会自动携带密钥跳转；不支持 HTTP 明文端点、Responses 或 WebSocket。")
    }
    @Composable private fun Models(){
        Heading("手写识别","初版接入 ML Kit Digital Ink：下载相应语言模型后离线识别。语言与当前中/英键盘一致。支持键盘高度 / 加高半屏画板；全屏和 ONNX 权重未交付，不显示虚假识别结果。")
        for((lang,label) in listOf("zh-Hans" to "简体中文","en-US" to "英文")){
            var state by remember(lang){mutableStateOf("检查模型…")}
            LaunchedEffect(lang){ink.ready(lang){state=if(it)"已下载，可离线使用"else"尚未下载"}}
            Text("$label：$state")
            OutlinedButton(onClick={state="正在等待 Wi-Fi / 下载…";ink.download(lang){state=if(it)"模型下载完成"else"下载失败：请检查网络和服务可达性"}}){Text("经 Wi-Fi 下载 $label 模型")}
        }
        Text("模型下载由 Google SDK 执行；无 Google 服务的 ROM 或受限网络需要单独验证。此下载是主动操作，不会把键盘输入文本发送到模型接口。")
        HorizontalDivider()
        Heading("系统语音识别","只在你点击语音工具后使用麦克风；识别结果先预览，点击插入后上屏。不是 TTS。")
        Toggle("speechOffline","仅使用系统端侧识别","需要 Android 12+ 且系统提供端侧识别服务；不可用时不会偷偷改走云端。",true)
        Toggle("speechNetworkConsent","允许系统识别服务可能联网","只有关闭上项并明确开启此项，才会调用默认系统语音服务；语音可能由系统服务发送给其提供商。")
        Text("Sherpa-ONNX、自定义 STT 上传以及实时 WebSocket 语音是后续 Provider；本版没有接通这些后端。")
    }
    @Composable private fun Privacy(){
        Heading("隐私与学习","本应用不包含广告、分析 SDK、远程崩溃上报、全局悬浮窗、无障碍监听或后台剪贴板采集。")
        Toggle("private","私密输入","关闭 AI / 学习 / 剪贴板与语音、手写工具；下次会话切到不写 userdb 的 Rime 方案。")
        Toggle("learning","本地词频学习","仅本地 Rime 用户词库及英文词条计数；不训练云端模型。",true)
        Toggle("clipboardHistory","保存主动打开面板时的剪贴板历史","默认关闭。启用后最多 100 条，加密保存；敏感标记/疑似密钥不会自动收录。")
        Field("excludedApps","排除应用包名（每行一个）","",true)
        val local=remember {LocalStore(this@MainActivity)}
        OutlinedButton(onClick={local.clearClips();notice="已清空剪贴板历史"}){Text("清空剪贴板历史")}
        var confirm by remember {mutableStateOf(false)}
        OutlinedButton(onClick={confirm=true}){Text("重置个人词频与学习数据")}
        if(confirm)AlertDialog(onDismissRequest={confirm=false},title={Text("重置个人学习？")},text={Text("删除英文计数；Rime 用户词库在下次进入中文输入时安全重建。此操作不可撤销，不影响原始词库。")},confirmButton={TextButton(onClick={local.clearEnglish();prefs.put("resetLearning",prefs.number("resetLearning",0)+1);confirm=false;notice="重置请求已保存，下次中文会话生效"}){Text("确认重置")}},dismissButton={TextButton(onClick={confirm=false}){Text("取消")}})
        Text("API Key 与剪贴板用 Keystore AES-GCM 加密；Rime 用户词库保存在应用私有目录且系统备份关闭。Rime userdb 并非应用层逐条加密。清除应用数据将删除所有本地设置、学习和密钥。")
        Text("无障碍：每个键有独立按钮语义与上滑提示。TalkBack 实机交互、不同 ROM Insets、120 Hz 流畅度尚待验收。")
    }
}
