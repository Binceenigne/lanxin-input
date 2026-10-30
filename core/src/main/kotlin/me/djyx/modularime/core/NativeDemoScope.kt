package me.djyx.modularime.core

/** Native playback has no authority outside the application's explicitly marked practice editor. */
object NativeDemoScope {
    const val EDITOR_OPTIONS="lanxin.settings.demo"
    val features=setOf("completion","spell","inline","panel","reply","write","proofread","translate",
        "default_action","ai_stop","ai_input","text_keyword","voice_wake","gestures","space_voice",
        "space_select","bottom_select","edge_repeat","flick","delete_preedit","delete_all","handwriting","all")
    fun allows(ownPackage:String,editorPackage:String,privateOptions:String?,inputType:Int,imeOptions:Int):Boolean =
        ownPackage.isNotBlank()&&ownPackage==editorPackage&&privateOptions==EDITOR_OPTIONS&&
            (inputType and 0xf)==1&&!PrivacyPolicy.evaluate(inputType,imeOptions,false,false,false).sensitive
}
