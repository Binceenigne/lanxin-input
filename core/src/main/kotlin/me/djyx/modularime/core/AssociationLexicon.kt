package me.djyx.modularime.core

/** Prefix continuations from real bundled phrases. Never synthesizes results for missing entries. */
class AssociationLexicon(lines:Sequence<String>) {
    private val entries=lines.map {it.split('\t')}.filter {it.size>1}.associate {it.first() to it.drop(1)}
    fun suggest(context:String,limit:Int=12):List<String> = (minOf(4,context.length) downTo 1)
        .flatMap {entries[context.takeLast(it)].orEmpty()}.distinct().take(limit)
}
