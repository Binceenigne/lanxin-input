package me.djyx.modularime.core

/** The experimental form tool handles ordinary text, never protected field classes. */
object FormFieldRules {
    private val navigation=Regex("(?i)(地址栏|搜索或输入网址|search or (type|enter)|omnibox|(?:url|location|address)[_ -]?bar)")
    private val protected=Regex("(?i)(密码|口令|验证码|身份证|银行卡|信用卡|安全码|支付|password|passcode|verification|one.?time|\\botp\\b|\\bcvv\\b|credit.?card|card.?number|social.?security|secret|api.?key)")
    fun rejection(inputType:Int,password:Boolean,label:String):String? = when {
        navigation.containsMatchIn(label) -> "浏览器导航栏"
        password -> "密码字段"
        (inputType and 15)!=1 -> "数字或非文本字段"
        (inputType and 0xff0) in setOf(0x80,0x90,0xe0) -> "密码字段"
        protected.containsMatchIn(label) -> "敏感字段"
        else -> null
    }
}
