package me.djyx.modularime.core

/** Fixed outer controls with up to five user-selected middle actions. */
object ToolbarConfig {
    const val MAX_MIDDLE=5
    val defaultMiddle=listOf("clipboard","emoji","edit","voice")
    val defaultItems=listOf("menu")+defaultMiddle+"hide"
    private val legacyDefault=listOf("menu")+defaultMiddle+"ai_mode"
    fun normalize(value:String?):List<String> {
        if(value==null)return defaultItems
        val items=value.split(',').map {it.trim()}.filter {it.isNotEmpty()}
        if(items==legacyDefault)return defaultItems
        return listOf("menu")+items.filter {it!="menu" && it!="hide" && it in Layouts.actions}.distinct().take(MAX_MIDDLE)+"hide"
    }
    fun validateCanonical(value:String):String {
        val items=value.split(',')
        require(items.size in 2..MAX_MIDDLE+2 && items.first()=="menu" && items.last()=="hide")
        require(items.distinct()==items && items.all {it in Layouts.actions})
        return value
    }
    /** Historical backups allowed any order and at most six total buttons. */
    fun normalizeForImport(value:String):String {
        val items=if(value.isEmpty())emptyList()else value.split(',')
        require(items.size<=MAX_MIDDLE+2 && items.distinct()==items && items.all {it in Layouts.actions})
        if(items.size==MAX_MIDDLE+2)validateCanonical(value)
        return normalize(value).joinToString(",")
    }
}
