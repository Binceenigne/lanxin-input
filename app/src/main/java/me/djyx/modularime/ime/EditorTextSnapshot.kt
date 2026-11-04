package me.djyx.modularime.ime

import android.view.inputmethod.ExtractedText
import android.view.inputmethod.SurroundingText
import me.djyx.modularime.core.ExtractedTextRules

/** In-process origin metadata. A cursor window must not masquerade as a complete
 * document by assigning a meaning to Android's unused partialEndOffset field. */
internal class EditorTextSnapshot(val completeDocument:Boolean):ExtractedText()

internal object EditorTextProtocol {
    fun wholeDocument(value:ExtractedText)=ExtractedTextRules.wholeDocument(value.startOffset,value.partialStartOffset)&&
        (value as? EditorTextSnapshot)?.completeDocument!=false
    fun freeze(value:ExtractedText)=EditorTextSnapshot(wholeDocument(value)).apply {
        text=value.text?.toString();startOffset=value.startOffset;selectionStart=value.selectionStart;selectionEnd=value.selectionEnd
        partialStartOffset=value.partialStartOffset;partialEndOffset=value.partialEndOffset;flags=value.flags
    }
    @androidx.annotation.RequiresApi(31)
    fun surrounding(value:SurroundingText)=EditorTextSnapshot(false).apply {
        text=value.text.toString();startOffset=value.offset;selectionStart=value.selectionStart;selectionEnd=value.selectionEnd
        partialStartOffset=-1;partialEndOffset=-1
    }
}
