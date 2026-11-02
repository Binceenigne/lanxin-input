package me.djyx.modularime.core

import org.junit.Assert.*
import org.junit.Test

class KeyboardAppearanceTest {
    @Test fun triggerAndFlatAreNamedTexturesWithoutChangingTheExistingFallback(){
        assertEquals(listOf("jelly","material","glass","lan","trigger","flat"),KeyboardTexture.entries.map {it.id})
        KeyboardTexture.entries.forEach {assertEquals(it,KeyboardTexture.get(it.id))}
        assertEquals(KeyboardTexture.JELLY,KeyboardTexture.get("unknown"))
        assertTrue(KeyboardTexture.FLAT.radiusDp in 1f..5f)
    }
    @Test fun newSurfacesUseTheSavedPaletteAndKeepTextReadableInBothPressStates(){
        for(theme in ThemeTokens.allPresets)for(texture in listOf(KeyboardTexture.TRIGGER,KeyboardTexture.FLAT))for(function in listOf(false,true))for(selected in listOf(false,true)){
            val colors=TextureKeyColors.resolve(texture,theme,function,false,selected)
            assertTrue(ThemeContrast.ratio(colors.ink,colors.face)>=4.5)
            assertTrue(ThemeContrast.ratio(colors.pressedInk,colors.pressedFace)>=4.5)
            assertTrue(ThemeContrast.ratio(colors.hint,colors.face)>=3.0)
            assertTrue(ThemeContrast.ratio(colors.pressedHint,colors.pressedFace)>=3.0)
            if(texture==KeyboardTexture.FLAT)assertEquals(if(function)ThemeContrast.mix(theme.fill,theme.accent2,.15f)else theme.fill,colors.face)
            else assertEquals(colors.face,colors.pressedFace)
            val enter=TextureKeyColors.resolve(texture,theme,true,true,false)
            assertEquals(theme.accent,enter.face);assertTrue(ThemeContrast.ratio(enter.ink,enter.face)>=4.5)
        }
    }
    @Test fun everyPresetHasReadableInkLabelsAndActionLettering(){
        assertEquals(4,ThemeTokens.presets.count {it.dark});assertEquals(4,ThemeTokens.presets.count {!it.dark})
        ThemeTokens.presets.forEach {preset->
            val theme=preset.readable()
            assertTrue(preset.id,ThemeContrast.ratio(theme.label,theme.canvas)>=4.5)
            assertTrue(preset.id,ThemeContrast.ratio(theme.label,theme.candidate)>=4.5)
            assertTrue(preset.id,ThemeContrast.ratio(ThemeContrast.textOn(theme.accent),theme.accent)>=4.5)
            assertEquals(preset.canvas,theme.canvas)
        }
    }
    @Test fun unreadableCustomTextGetsAnAutomaticRenderingFallback(){
        val light=ThemeTokens.get("porcelain").copy(label=0xffeff1f5,muted=0xffeff1f5).readable()
        val dark=ThemeTokens.get("ink").copy(label=0xff282c34,muted=0xff282c34).readable()
        assertTrue(ThemeContrast.ratio(light.label,light.canvas)>=4.5)
        assertTrue(ThemeContrast.ratio(dark.label,dark.canvas)>=4.5)
        assertEquals(0xff000000L,ThemeContrast.textOn(0xffffffff));assertEquals(0xffffffffL,ThemeContrast.textOn(0xff000000))
    }
    @Test fun everyKeyboardModeRetainsAllActionsAndSplitsSpaceIntoBothHands(){
        InputMode.entries.forEach {mode->Layouts.rows(mode,false,"↵").forEachIndexed {index,original->
            val split=SplitKeyboard.row(mode,index,original)
            assertTrue(split.left.isNotEmpty());assertTrue(split.right.isNotEmpty())
            assertTrue(split.left.all {it.weight>0});assertTrue(split.right.all {it.weight>0})
            assertTrue(split.keys.map {it.action}.containsAll(original.map {it.action}))
            if(original.any {it.action=="space"}){
                assertTrue(split.left.any {it.action=="space"});assertTrue(split.right.any {it.action=="space"})
                assertEquals(original.filter {it.action=="space"}.sumOf {it.weight.toDouble()},split.keys.filter {it.action=="space"}.sumOf {it.weight.toDouble()},.001)
            }
        }}
        val rows=Layouts.rows(InputMode.ZH26,false,"↵")
        assertEquals(2,SplitKeyboard.row(InputMode.ZH26,1,rows[1]).keys.count {it.action=="g"})
        assertEquals(2,SplitKeyboard.row(InputMode.ZH26,2,rows[2]).keys.count {it.action=="v"})
    }
    @Test fun defaultCapsRetainTheirTouchPitchAndCustomCapsAllowFiftyToTwoHundredPercent(){
        for(pitch in listOf(20f,40f,90f))for(percent in listOf(80,100,110)){
            val inset=KeyCapGeometry.inset(pitch,pitch*.07f,percent)
            assertTrue(inset>0);assertTrue(pitch-2*inset>pitch*.5f);assertTrue(pitch-2*inset<pitch)
        }
        assertEquals(KeyboardTexture.JELLY,KeyboardTexture.get("unknown"));assertEquals(0f,KeyboardTexture.LAN.radiusDp,0f)
        val normal=100-2*KeyCapGeometry.inset(100f,7f,100)
        assertEquals(normal*.5f,100-2*KeyCapGeometry.inset(100f,7f,50),.001f)
        assertEquals(normal*2,100-2*KeyCapGeometry.inset(100f,7f,200),.001f)
        assertTrue(KeyCapGeometry.inset(100f,7f,200)<0)
    }
    @Test fun surfaceGapsPreserveDefaultInsetsAndAllowIndependentAxes(){
        val x=KeyCapGeometry.inset(86f,6f,100)
        val y=KeyCapGeometry.inset(62f,5.58f,100)
        assertEquals(x+2f,KeyCapGeometry.surfaceInset(86f,x,2f),.001f)
        assertEquals(y+2f,KeyCapGeometry.surfaceInset(62f,y,2f),.001f)
        assertEquals(x+8f,KeyCapGeometry.surfaceInset(86f,x,8f),.001f)
        assertEquals(y+1f,KeyCapGeometry.surfaceInset(62f,y,1f),.001f)
        assertEquals(x,KeyCapGeometry.surfaceInset(86f,x,0f),.001f)
    }
    @Test fun extremeGapsKeepNarrowCapsVisibleWithoutClampingEnlargedCapsToTheTouchCell(){
        for(pitch in listOf(1f,5f,10f,20f))for(percent in listOf(50,100,200)){
            val inset=KeyCapGeometry.surfaceInset(pitch,KeyCapGeometry.inset(pitch,pitch*.09f,percent),8f)
            assertTrue(pitch-2*inset>=1f)
        }
        val enlarged=KeyCapGeometry.inset(100f,7f,200)
        assertEquals(enlarged+8f,KeyCapGeometry.surfaceInset(100f,enlarged,8f),.001f)
        assertTrue(KeyCapGeometry.surfaceInset(100f,enlarged,8f)<0f)
    }
}
