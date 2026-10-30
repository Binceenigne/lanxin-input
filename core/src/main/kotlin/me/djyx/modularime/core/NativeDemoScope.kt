package me.djyx.modularime.core

/** Native playback has no authority outside the application's explicitly marked practice editor. */
object NativeDemoScope {
    const val EDITOR_OPTIONS="lanxin.settings.demo"
    val features=setOf("completion","spell","inline","panel","gestures","all")
    fun allows(ownPackage:String,editorPackage:String,privateOptions:String?,inputType:Int,imeOptions:Int):Boolean =
        ownPackage.isNotBlank()&&ownPackage==editorPackage&&privateOptions==EDITOR_OPTIONS&&
            (inputType and 0xf)==1&&!PrivacyPolicy.evaluate(inputType,imeOptions,false,false,false).sensitive
}
