package me.djyx.modularime.ime

import me.djyx.modularime.ui.InkCanvas

/** A recognized character owns one replaceable preview, never an invisible undo stack. */
class HandwritingSession(private val writer:CommitController,private val canvas:InkCanvas,private val cancelRecognition:()->Unit) {
    fun preview(text:String){if(text.isNotEmpty()){writer.compose(text);canvas.stageNext()}}
    fun finishCurrent(){cancelRecognition();writer.finish();canvas.completeCharacter()}
    fun choose(text:String,aiEdit:Boolean=false):CommitController.ObservedCommit {
        cancelRecognition()
        // Wake words consume their existing preview instead of inserting an empty commit.
        if(text.isEmpty()){
            writer.compose("");writer.finish();canvas.completeCharacter()
            return CommitController.ObservedCommit(true,false)
        }
        val accepted=writer.commitObserved(text,aiEdit=aiEdit)
        if(accepted.submitted)canvas.completeCharacter()
        return accepted
    }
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
