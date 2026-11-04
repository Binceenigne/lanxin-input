package me.djyx.modularime.core

/** Exact user-requested ranges; ambiguous matches and broken surrogate boundaries fail closed. */
object AgentEditRules {
    fun occurrence(text:String,needle:String,number:Int?=null):IntRange {
        require(needle.isNotEmpty()){"请指定要查找的文字"}
        val positions=mutableListOf<Int>();var offset=0
        while(offset<=text.length-needle.length){val at=text.indexOf(needle,offset);if(at<0)break;positions.add(at);offset=at+needle.length}
        require(positions.isNotEmpty()){"输入框内没有找到指定文字"}
        require(number!=null||positions.size==1){"指定文字出现多次，请说明第几处"}
        val index=(number?:1)-1;require(index in positions.indices){"指定的出现次数不存在"}
        val first=positions[index];val end=first+needle.length
        require(boundary(text,first)&&boundary(text,end)){"不能截断一个字符"}
        return first until end
    }
    fun cursor(text:String,anchor:String,side:String,number:Int?=null):Int=when(side){
        "start"->0;"end"->text.length
        "before","after"->occurrence(text,anchor,number).let {if(side=="before")it.first else it.last+1}
        else->error("光标位置应为 before、after、start 或 end")
    }
    fun boundary(text:String,position:Int)=position in 0..text.length&&
        !(position>0&&position<text.length&&Character.isHighSurrogate(text[position-1])&&Character.isLowSurrogate(text[position]))
}
