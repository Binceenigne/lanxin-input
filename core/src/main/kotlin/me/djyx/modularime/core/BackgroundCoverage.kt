package me.djyx.modularime.core

/** One image viewport shared by selected native regions, including gaps between them. */
object BackgroundCoverage {
    val defaults=mapOf("backgroundKeyboard" to true,"backgroundToolbar" to false,"backgroundBottomBar" to false)
    data class Box(val left:Float,val top:Float,val right:Float,val bottom:Float) {
        val width get()=(right-left).coerceAtLeast(0f)
        val height get()=(bottom-top).coerceAtLeast(0f)
        val empty get()=width<=0f||height<=0f
    }
    fun any(flag:(String,Boolean)->Boolean)=defaults.any {(key,value)->flag(key,value)}
    fun viewport(keyboard:Box,toolbar:Box,bottom:Box,flag:(String,Boolean)->Boolean):Box {
        val regions=listOf("backgroundKeyboard" to keyboard,"backgroundToolbar" to toolbar,"backgroundBottomBar" to bottom)
            .filter {(key,box)->!box.empty&&flag(key,defaults.getValue(key))}.map {it.second}
        return if(regions.isEmpty())keyboard else Box(regions.minOf {it.left},regions.minOf {it.top},regions.maxOf {it.right},regions.maxOf {it.bottom})
    }
    fun stacked(keyboardWidth:Float,keyboardHeight:Float,toolbarWidth:Float,toolbarHeight:Float,bottomWidth:Float,bottomHeight:Float,flag:(String,Boolean)->Boolean)=
        viewport(Box(0f,toolbarHeight,keyboardWidth,toolbarHeight+keyboardHeight),Box(0f,0f,toolbarWidth,toolbarHeight),
            Box(0f,toolbarHeight+keyboardHeight,bottomWidth,toolbarHeight+keyboardHeight+bottomHeight),flag)
    fun fill(imageWidth:Int,imageHeight:Int,viewport:Box,zoomPercent:Int=100):Box {
        require(imageWidth>0&&imageHeight>0&&!viewport.empty)
        val scale=maxOf(viewport.width/imageWidth,viewport.height/imageHeight)*zoomPercent.coerceIn(100,200)/100f
        val width=imageWidth*scale;val height=imageHeight*scale
        val left=viewport.left-(width-viewport.width)/2;val top=viewport.top-(height-viewport.height)/2
        return Box(left,top,left+width,top+height)
    }
}
