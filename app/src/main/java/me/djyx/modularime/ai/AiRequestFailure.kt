package me.djyx.modularime.ai

import org.json.JSONObject
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Extract only transport metadata. Provider response/error bodies never become logs or UI. */
internal object AiRequestFailure {
    fun retryAfter(value: String?, now: Long): Long? {
        if(value==null || value.length>128)return null
        val seconds=value.trim().toLongOrNull()?.takeIf {it>=0}
        if(seconds!=null)return seconds.coerceAtMost(86_400)*1000
        return runCatching {(ZonedDateTime.parse(value,DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()-now)
            .coerceIn(0,86_400_000)}.getOrNull()
    }
    fun response(status: Int, retryAfter: String?, body: String, now: Long=System.currentTimeMillis()): CompletionClient.Event.Error {
        val obj=runCatching {JSONObject(body.take(16_384))}.getOrNull()
        val error=obj?.optJSONObject("error")?:obj
        val embeddedStatus=error?.optString("code")?.toIntOrNull()?.takeIf {it in 400..599}
        val effectiveStatus=if(status==200)embeddedStatus?:status else status
        val evidence=listOf(error?.optString("code"),error?.optString("type"),error?.optString("message"))
            .joinToString(" ").take(4096).lowercase(Locale.ROOT)
        val quota=listOf("insufficient_quota","billing_hard_limit","arrearage","account_overdue","quota_exhausted") .any {it in evidence}
        val limited=!quota && (effectiveStatus==429 || listOf("rate_limit","rate limit","ratelimit","throttl","limitrequests","limittokens","too many requests","rpm limit","tpm limit").any {it in evidence})
        val retry=!quota && (limited || effectiveStatus in setOf(408,425,500,502,503,504))
        val message=when {
            quota->"模型账户额度不足，请检查服务账户后继续"
            limited->"服务触发TPM/RPM限流"
            status in setOf(401,403)->"模型访问被拒绝，请检查密钥和权限"
            status==404->"模型接口不存在，请检查地址和模型名称"
            status in 300..399->"已拒绝模型接口重定向"
            retry->"模型服务暂时不可用"
            else->"模型请求失败，请检查配置或服务状态"
        }
        val code=if(limited)429 else effectiveStatus
        return CompletionClient.Event.Error("模型接口 HTTP $code；$message",code,AiRequestFailure.retryAfter(retryAfter,now),retry,limited)
    }
}
