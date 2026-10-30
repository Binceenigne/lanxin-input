package me.djyx.modularime.ui

import android.content.Context
import android.view.inputmethod.EditorInfo
import androidx.appcompat.widget.AppCompatEditText
import me.djyx.modularime.ime.OwnEditorReadbacks

/** Native settings/teaching editors retain their normal Android input protocol. */
open class OwnEditorEditText(context:Context):AppCompatEditText(context){
    override fun onCreateInputConnection(info:EditorInfo)=OwnEditorReadbacks.capture(this,info,super.onCreateInputConnection(info))
    override fun onDetachedFromWindow(){OwnEditorReadbacks.release(this);super.onDetachedFromWindow()}
}
