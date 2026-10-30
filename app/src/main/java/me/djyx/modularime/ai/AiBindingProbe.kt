package me.djyx.modularime.ai

/** Fixed synthetic binding checks. Neither host input nor model response bodies
 * are exposed as configuration metadata. A wrong or empty answer is a failure. */
internal object AiBindingProbe {
    const val FIM_PROMPT="Fill only the single missing digit in this equation.\n1 + "
    const val FIM_SUFFIX=" = 2"
    const val FIM_EXPECTED="1"
    const val CHAT_EXPECTED="OK"
    const val CHAT_SYSTEM="This is a synthetic API connection test. Reply with exactly OK, with no punctuation, formatting or other text."
    const val CHAT_INPUT="Return exactly OK."
    const val PARTIAL_SYSTEM="This is a synthetic prefix-completion test. Return only the missing final digit, without repeating the assistant prefix."
    const val PARTIAL_INPUT="Continue the assistant prefix to complete the equation 1 + 1 = 2."
    const val PARTIAL_PREFIX="1 + 1 = "
    const val PARTIAL_EXPECTED="2"
    val fimWork=CompletionClient.Work("1 + ","",CompletionClient.Task.COMPLETE,"en",maxTokens=16,maxChars=16)
    val chatWork=CompletionClient.Work("",CHAT_INPUT,CompletionClient.Task.WRITE,"en",maxTokens=32,maxChars=16)
    val partialWork=CompletionClient.Work(PARTIAL_PREFIX,"",CompletionClient.Task.COMPLETE,"en",maxTokens=16,maxChars=16)
}
