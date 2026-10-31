package me.djyx.modularime.core

import org.junit.Assert.*
import org.junit.Test

class ClipboardPrivacyTest {
    @Test fun ordinaryDocumentationMayMentionCodesWithoutBeingASecret(){
        for(text in listOf("验证码页面复制失败的排查笔记","收不到验证码时检查网络，然后重试。","密码修改教程","verification code delivery guide","Bearer authentication guide")){
            assertFalse(text,TextSafety.looksClipboardSecret(text))
        }
        assertTrue(TextSafety.looksSecret("验证码页面复制失败的排查笔记")) // Existing AI gate remains stricter.
    }
    @Test fun actualCredentialsAndSensitiveCodeValuesStillStayOutOfHistory(){
        for(text in listOf("sk-fixture01234567890","sk-ws-A.fixture.01234567890","Bearer fixture-token-value","password: fixture","密码=示例凭据","您的验证码为：246810，请勿分享","verification code: QX24AB","one-time-password 246810","246810")){
            assertTrue(text,TextSafety.looksClipboardSecret(text))
        }
    }
}
