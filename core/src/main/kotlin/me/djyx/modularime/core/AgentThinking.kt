package me.djyx.modularime.core

/** Compact assistant choices, backed only by real provider levels. */
object AgentThinking {
    fun options(available:List<String>):List<Pair<String,String>> {
        val ids=available.toSet()
        val result=mutableListOf<Pair<String,String>>()
        fun add(order:List<String>,label:String){order.firstOrNull {it in ids&&result.none {v->v.first==it}}?.let {result+=it to label}}
        add(listOf("disabled"),"不思考")
        add(listOf("low","minimal"),"轻思考")
        add(listOf("high","medium","enabled"),"深度思考")
        add(listOf("max","xhigh"),"最高思考")
        if(result.isEmpty())result+=(available.firstOrNull()?:"default") to "跟随模型"
        return result
    }
}
