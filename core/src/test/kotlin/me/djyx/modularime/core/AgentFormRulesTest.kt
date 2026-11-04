package me.djyx.modularime.core

import org.junit.Assert.*
import org.junit.Test

class AgentFormRulesTest {
    @Test fun formFieldsKeepProtectedTypesAndSemanticSecretsOut(){
        for(type in listOf(0,2,3,4,0x81,0x91,0xe1))assertNotNull("$type",FormFieldRules.rejection(type,false,"普通字段"))
        for(label in listOf("验证码","身份证号码","支付说明","Credit card number","OTP","API key","搜索或输入网址","url_bar","Omnibox"))assertNotNull(label,FormFieldRules.rejection(1,false,label))
        assertNotNull(FormFieldRules.rejection(1,true,"账户"))
        for(label in listOf("姓名","电子邮箱","收货地址","备注"))assertNull(label,FormFieldRules.rejection(1,false,label))
    }
    @Test fun assistantLevelsAreCompactWithoutInventingUnavailableOptions(){
        assertEquals(listOf("disabled" to "不思考","low" to "轻思考","high" to "深度思考","max" to "最高思考"),AgentThinking.options(listOf("disabled","minimal","low","medium","high","xhigh","max")))
        assertEquals(listOf("disabled" to "不思考","enabled" to "深度思考"),AgentThinking.options(listOf("disabled","enabled")))
        assertEquals(listOf("default" to "跟随模型"),AgentThinking.options(listOf("default")))
        assertEquals(listOf("high" to "深度思考","xhigh" to "最高思考"),AgentThinking.options(listOf("high","xhigh")))
    }
}
