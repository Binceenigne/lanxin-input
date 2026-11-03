package me.djyx.modularime.engine

/** JNI ABI: never call on UI thread. Loaded only by the engine worker. */
object RimeNative {
    fun load() { System.loadLibrary("modular_rime") }
    external fun initialize(shared: String, user: String)
    external fun createSession(schema: String): Long
    external fun command(handle: Long, op: Int, value: Int): Array<String>
    /** null means the current schema/context requires normal per-key processing. */
    external fun appendSpelling(handle:Long,text:String):Array<String>?
    external fun destroySession(handle: Long)
    external fun setCorrectionWeights(handle:Long,serialized:String):Int
    external fun setPhysicalKeyboard(handle:Long,physical:Boolean)
    external fun correctionBoost(handle:Long,rule:String):Double
    external fun exportUserDictionary(privateTextFile: String): Int
    external fun importUserDictionary(privateTextFile: String): Int
    external fun shutdown()
}
