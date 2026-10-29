package me.djyx.modularime.data

import android.content.Context
import androidx.core.content.edit
import me.djyx.modularime.core.CorrectionHabits

/** Personal aggregate mistake classes, covered by the same clear-learning boundary as words. */
class CorrectionMemory(context:Context,private val now:()->Long=System::currentTimeMillis) {
    private val prefs=context.getSharedPreferences("personal",Context.MODE_PRIVATE)
    private var saved:String?=null
    private var habits=CorrectionHabits(now=now)
    private fun current():CorrectionHabits {
        val value=prefs.getString(PREF_KEY,"").orEmpty()
        if(value!=saved){habits=CorrectionHabits(value,now);saved=value}
        return habits
    }
    @Synchronized fun record(rules:List<String>,allowed:Boolean):Boolean=current().record(rules,allowed).also {changed->
        if(changed){saved=habits.serialize();prefs.edit {putString(PREF_KEY,saved)}}
    }
    @Synchronized fun nativeWeights(allowed:Boolean)=if(allowed)current().nativeWeights(true)else ""
    @Synchronized fun snapshot()=current().serialize()
    companion object {
        const val PREF_KEY="correctionMemory"
        fun validate(value:String){require(value.length<=100000&&CorrectionHabits(value).serialize()==value)}
    }
}
