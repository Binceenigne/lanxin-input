package me.djyx.modularime.settings

import me.djyx.modularime.core.*
import org.json.JSONArray
import org.json.JSONObject

/** Read-only thumbnail metadata. Uses the IME's rows/weights and colour rules, never an editor or engine. */
internal object PaletteKeyboardPreview {
    private fun hex(value:Long)="#%06X".format(value and 0xffffff)
    fun layout(mode:InputMode,hints:Map<Char,String>,toolbar:List<String>,signature:String):JSONObject =
        JSONObject().put("signature",signature).put("mode",mode.name).put("toolbar",JSONArray(toolbar))
            .put("rows",JSONArray(Layouts.rows(mode,false,"↵",hints).map {row->JSONArray(row.map {key->
                JSONObject().put("label",key.label).put("action",key.action).put("hint",key.hint).put("weight",key.weight.toDouble()).put("icon",key.icon)
            })}))
    fun faces(source:ThemeTokens,texture:KeyboardTexture):JSONObject {
        val theme=source.readable()
        return JSONObject().apply {
            for((name,fn,accept) in listOf(Triple("letter",false,false),Triple("function",true,false),Triple("enter",true,true))){
                val block=if(texture in setOf(KeyboardTexture.TRIGGER,KeyboardTexture.FLAT))TextureKeyColors.resolve(texture,theme,fn,accept,false)else null
                val base=block?.face?:TextureKeyColors.baseFace(theme,fn,accept)
                val surface=block?.face?:when {
                    texture==KeyboardTexture.JELLY->theme.canvas
                    texture==KeyboardTexture.GLASS&&!accept->ThemeContrast.mix(theme.canvas,base,if(theme.dark).44f else .58f)
                    else->base
                }
                val ink=block?.ink?:if(accept&&texture!=KeyboardTexture.JELLY)ThemeContrast.textOn(surface)else if(accept)theme.accent else theme.label
                val glyph=if(block!=null||texture==KeyboardTexture.JELLY)ink else ThemeContrast.readable(ink,listOf(surface),4.5)
                val hint=block?.hint?:ThemeContrast.readable(theme.muted,listOf(surface),3.0)
                put(name,JSONObject().put("face",hex(base)).put("glyph",hex(glyph)).put("hint",hex(hint)))
            }
            put("shadow",hex(ThemeContrast.mix(theme.border,theme.accent,.14f)))
        }
    }
}
