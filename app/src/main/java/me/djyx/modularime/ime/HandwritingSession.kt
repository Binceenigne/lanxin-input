package me.djyx.modularime.ime

import me.djyx.modularime.ui.InkCanvas

/** A recognized character owns one replaceable preview, never an invisible undo stack. */
class HandwritingSession(private val writer:CommitController,private val canvas:InkCanvas,private val cancelRecognition:()->Unit) {
    fun preview(text:String){if(text.isNotEmpty()){writer.compose(text);canvas.stageNext()}}
    fun finishCurrent(){cancelRecognition();writer.finish();canvas.completeCharacter()}
    fun choose(text:String){cancelRecognition();writer.compose(text);writer.finish();canvas.completeCharacter()}
    fun backspace(){
        cancelRecognition()
        when {
            canvas.hasPreview->{
                // Delete the whole recognized character, including its geometry and candidates.
                if(writer.composing.isNotEmpty())writer.compose("")else writer.delete()
                canvas.clearSilently()
            }
            canvas.snapshot().isNotEmpty()->canvas.undo() // Only an unfinished drawing can undo a stroke.
            else->writer.delete()
        }
    }
}
