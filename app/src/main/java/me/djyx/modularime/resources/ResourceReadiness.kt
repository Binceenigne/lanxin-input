package me.djyx.modularime.resources

/** File-transfer bytes and runtime/model readiness are different measurements. */
data class ResourceReadiness(
    val localChecked:Boolean,
    val checking:Boolean,
    val running:Boolean,
    val rime:Boolean,
    val grammar:Boolean,
    val speech:Boolean,
    val ink:Map<String,Boolean>,
    val downloaded:Long,
    val total:Long,
) {
    val allRequired:Boolean get()=localChecked&&!checking&&!running&&rime&&grammar&&speech&&
        REQUIRED_INK.all {ink[it]==true}
    val downloadPercent:Int get()=if(total<=0)-1 else
        ((downloaded.coerceIn(0,total).toDouble()/total)*100).toInt().coerceIn(0,100)
    val progressStage:String get()=when {
        checking->"checking"
        allRequired->"ready"
        downloadPercent==100->"preparing"
        downloadPercent>=0->"download"
        else->"unknown"
    }
    val percent:Int get()=when(progressStage){"ready"->100;"download"->downloadPercent;else->-1}
    val indeterminate:Boolean get()=percent<0
    companion object {val REQUIRED_INK=setOf("zh-Hans","en-US")}
}
