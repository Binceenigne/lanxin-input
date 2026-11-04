package me.djyx.modularime.ui
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.util.LongSparseArray
import me.djyx.modularime.R
import kotlin.math.roundToInt

/** Official Lucide resources, rendered by Android VectorDrawable. No hand-drawn icons.
 * Original SVGs, source hashes and ISC/MIT notices are bundled for inspection. */
object LucideIcons {
    private val resources=mapOf(
        "menu" to R.drawable.lucide_layout_grid,
        "clipboard" to R.drawable.lucide_clipboard_list,
        "emoji" to R.drawable.lucide_smile,
        "edit" to R.drawable.lucide_text_cursor_input,
        "voice" to R.drawable.lucide_mic,
        "space" to R.drawable.lucide_space,
        "hide" to R.drawable.lucide_chevron_down,
        "backspace" to R.drawable.lucide_delete,
        "ime" to R.drawable.lucide_globe,
        "language" to R.drawable.lucide_languages,
        "layout" to R.drawable.lucide_keyboard,
        "left" to R.drawable.lucide_chevron_left,
        "right" to R.drawable.lucide_chevron_right,
        "up" to R.drawable.lucide_chevron_up,
        "down" to R.drawable.lucide_chevron_down,
        "enter" to R.drawable.lucide_corner_down_left,
        "settings" to R.drawable.lucide_settings,
        "ink" to R.drawable.lucide_pencil,
        "private" to R.drawable.lucide_shield,
        "agent" to R.drawable.lucide_bot_message_square,
        "quick_write" to R.drawable.lucide_pencil,
        "quick_translate" to R.drawable.lucide_languages,
        "ai" to R.drawable.lucide_sparkles,
        "theme" to R.drawable.lucide_palette,
        "phrases" to R.drawable.lucide_messages_square,
        "resize" to R.drawable.lucide_move,
        "haptics" to R.drawable.lucide_vibrate,
        "toolbar" to R.drawable.lucide_list_filter,
        "night" to R.drawable.lucide_moon,
        "return" to R.drawable.lucide_undo_2,
        "undo" to R.drawable.lucide_undo_2,
        "redo" to R.drawable.lucide_undo_2,
        "lock" to R.drawable.lucide_lock,
        "search" to R.drawable.lucide_search,
        "plus" to R.drawable.lucide_plus,
        "check" to R.drawable.lucide_check,
        "shift" to R.drawable.lucide_arrow_big_up,
        "copy" to R.drawable.lucide_copy,
        "paste" to R.drawable.lucide_clipboard_paste,
        "cut" to R.drawable.lucide_scissors,
        "select_all" to R.drawable.lucide_text_select,
        "clear" to R.drawable.lucide_x,
        "close_associations" to R.drawable.lucide_circle_x,
        "collapse_preedit" to R.drawable.lucide_circle_minus,
        "english_word" to R.drawable.lucide_book_a,
        "ai_mode" to R.drawable.lucide_wand_sparkles,
        "pencil" to R.drawable.lucide_pencil,
        "bottom_adjust" to R.drawable.lucide_list_filter,
        "reply" to R.drawable.lucide_messages_square,
        "write" to R.drawable.lucide_pencil,
        "proofread" to R.drawable.lucide_wand_sparkles,
        "translate" to R.drawable.lucide_languages,
        "stop" to R.drawable.lucide_circle_x,
        "demo_touch" to R.drawable.lucide_pointer
    )
    private val cache=LongSparseArray<Drawable>()
    fun drawable(context:Context,id:String,color:Int,size:Int):Drawable = context.getDrawable(resources[id]?:resources.getValue("settings"))!!.mutate().apply {setTint(color);setBounds(0,0,size,size);if(id=="redo"){isAutoMirrored=true;layoutDirection=android.view.View.LAYOUT_DIRECTION_RTL}}
    fun draw(context:Context,c:Canvas,p:Paint,id:String,x:Float,y:Float,size:Float) {
        val res=resources[id]?:resources.getValue("settings")
        val key=(res.toLong() shl 32) or (p.color.toLong() and 0xffffffffL)
        val icon=cache[key]?:context.getDrawable(res)!!.mutate().also {it.setTint(p.color);cache.put(key,it)}
        icon.setBounds((x-size/2).roundToInt(),(y-size/2).roundToInt(),(x+size/2).roundToInt(),(y+size/2).roundToInt())
        val save=c.save();if(id=="redo")c.scale(-1f,1f,x,y);icon.draw(c);c.restoreToCount(save)
    }
}
