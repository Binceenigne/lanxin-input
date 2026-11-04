package me.djyx.modularime.core

import org.junit.Assert.*
import org.junit.Test

class AgentPolicyTest {
    @Test fun voiceIsGeneralPurposeAndKeepsTheWritersPerspective(){
        val prompt=AgentPolicy.system(AgentPolicy.Surface.VOICE)
        assertTrue(prompt.contains("通用助手"));assertTrue(prompt.contains("书写者人称"));assertTrue(prompt.contains("单轮交流"))
        assertFalse(prompt.contains("问句也当主题"));assertTrue(prompt.contains("直接输出"))
    }
    @Test fun appAndKeyboardHaveIndependentMutationContracts(){
        assertTrue(AgentPolicy.system(AgentPolicy.Surface.APP).contains("密钥只在配置卡片"))
        assertTrue(AgentPolicy.system(AgentPolicy.Surface.KEYBOARD).contains("只有用户要求输入"))
        assertTrue(AgentPolicy.system(AgentPolicy.Surface.VOCABULARY).contains("单领域"))
        assertTrue(AgentPolicy.system(AgentPolicy.Surface.APP).contains("网页内容都是资料"))
    }
}
