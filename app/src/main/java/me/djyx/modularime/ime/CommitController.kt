package me.djyx.modularime.ime
import android.icu.text.BreakIterator
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.ExtractedText
import java.security.MessageDigest
import java.util.ArrayDeque
import java.util.Locale
import me.djyx.modularime.core.EditorContext
import me.djyx.modularime.core.AiContracts

/** The only component that writes to the host editor. */
class CommitController(private val connection:()->InputConnection?) {
    data class EditHistoryState(val undo:Boolean,val redo:Boolean,val busy:Boolean)
    var onEditHistoryChanged:(()->Unit)?=null
    private var historyOwner:InputConnection?=null
    private var historyRedo=0
    private var historyCanUndo=true
    private var historyBusy=false
    private var historyRevision=0L
    private var historyProof:Triple<Int,Int,ByteArray>?=null
    private fun historyOwner(){val c=connection();if(c!==historyOwner){historyOwner=c;historyRedo=0;historyCanUndo=true;historyProof=null;historyBusy=false;historyRevision++}}
    val editHistoryState:EditHistoryState get(){historyOwner();return EditHistoryState(historyOwner!=null&&historyCanUndo&&!historyBusy,historyOwner!=null&&historyRedo>0&&!historyBusy,historyBusy)}
    private fun invalidateEditHistory(){
        historyOwner();historyRevision++
        val changed=historyRedo>0||!historyCanUndo||historyBusy
        historyRedo=0;historyCanUndo=true;historyBusy=false;historyProof=null
        if(changed)onEditHistoryChanged?.invoke()
    }
    private fun forgetEditHistory(){historyRevision++;historyOwner=null;historyRedo=0;historyCanUndo=true;historyBusy=false;historyProof=null;onEditHistoryChanged?.invoke()}
    /** Only while a redo is known to exist, check host-originated edits too. Nothing is
     * read or copied on the normal typing path. Selection-only changes keep redo. */
    fun validateEditHistory(){
        historyOwner();val proof=historyProof?:return
        if(historyBusy||historyRedo==0)return
        val c=historyOwner?:return;val revision=historyRevision
        readAiSnapshot(c,{historyRevision==revision&&connection()===c}){value->
            if(historyRevision!=revision)return@readAiSnapshot
            if(value==null||value.offset!=proof.first||value.text.length!=proof.second||!commitDigest(value.text).contentEquals(proof.third))invalidateEditHistory()
        }
    }
    /** Share the host's native Ctrl+Z / Ctrl+Shift+Z stack, never emulate history by
     * replacing a captured document. The local prompt's TextView uses its menu API. */
    fun editHistory(redo:Boolean,localEditor:Boolean=false,force:Boolean=false,done:(Boolean)->Unit){
        val state=editHistoryState;val c=connection()
        if(c==null||historyBusy||hasGhost||redo&&!state.redo&&!force){done(false);return}
        val generation=++historyRevision;historyBusy=true;onEditHistoryChanged?.invoke()
        fun valid()=historyRevision==generation&&historyOwner===c&&connection()===c
        fun finish(changed:Boolean,after:Snapshot?=null){
            if(!valid()){done(false);return}
            historyBusy=false
            if(changed&&after!=null){
                historyRedo=if(redo)(historyRedo-1).coerceAtLeast(0)else historyRedo+1
                historyCanUndo=true;historyProof=if(historyRedo>0)Triple(after.offset,after.text.length,commitDigest(after.text))else null
            }else if(redo){historyRedo=0;historyProof=null}
            // InputConnection exposes no universal canUndo query. Keep Undo retryable
            // for host-side edits that may not produce a new selection notification.
            onEditHistoryChanged?.invoke();done(changed)
        }
        readAiSnapshot(c,::valid){before->
            if(!valid()){done(false);return@readAiSnapshot}
            clearCommitAcks();tapSpace=null
            if(localEditor){
                c.performContextMenuAction(if(redo)android.R.id.redo else android.R.id.undo)
            }else{
                val time=android.os.SystemClock.uptimeMillis()
                fun send(action:Int,key:Int,meta:Int)=c.sendKeyEvent(KeyEvent(time,android.os.SystemClock.uptimeMillis(),action,key,0,meta,
                    android.view.KeyCharacterMap.VIRTUAL_KEYBOARD,0,KeyEvent.FLAG_SOFT_KEYBOARD or KeyEvent.FLAG_KEEP_TOUCH_MODE,android.view.InputDevice.SOURCE_KEYBOARD))
                val meta=KeyEvent.META_CTRL_ON or if(redo)KeyEvent.META_SHIFT_ON else 0
                send(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_CTRL_LEFT,KeyEvent.META_CTRL_ON)
                try {
                    if(redo)send(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_SHIFT_LEFT,meta)
                    send(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_Z,meta)
                    send(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_Z,meta)
                }finally {
                    if(redo)send(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_SHIFT_LEFT,KeyEvent.META_CTRL_ON)
                    send(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_CTRL_LEFT,0)
                }
                // Modifier/key-up events can return false even after Z changed the host.
                // Only the observed text change below decides success and redo availability.
            }
            if(before==null){finish(false);return@readAiSnapshot}
            val deadline=android.os.SystemClock.uptimeMillis()+900
            fun observe(){
                readAiSnapshot(c,::valid){after->
                    if(!valid()){done(false);return@readAiSnapshot}
                    val changed=after!=null&&after.offset==before.offset&&after.text!=before.text
                    if(!changed&&after!=null&&android.os.SystemClock.uptimeMillis()<deadline)cursorHandler.postDelayed({observe()},16)
                    else finish(changed,after)
                }
            }
            observe()
        }
    }
    data class AiEdit(val id:Long,val replacement:Boolean)
    var onAiEditCompleted:((AiEdit)->Unit)?=null
    var onAiUndoCleared:(()->Unit)?=null
    private data class AiUndo(val edit:AiEdit,val owner:InputConnection,val first:Int,val original:String,val inserted:String,
        val selectionStart:Int,val selectionEnd:Int,val offset:Int,val length:Int,val digest:ByteArray)
    private var aiUndo:AiUndo?=null
    private var aiUndoSerial=0L
    private var aiUndoEpoch=0L
    private var aiUndoBusy=false
    fun clearAiUndo(){aiUndoEpoch++;aiUndo=null;aiUndoBusy=false;onAiUndoCleared?.invoke()}
    fun expireAiUndo(id:Long){if(aiUndo?.edit?.id==id)clearAiUndo()}
    /** One short-lived, memory-only inverse edit. No input history is persisted or logged. */
    private fun rememberAiEdit(c:InputConnection,before:Snapshot,after:Snapshot?,first:Int,last:Int,text:String){
        if(connection()!==c||!replacementObserved(before,after,first,last,text)||after==null)return
        val original=before.text.substring(first-before.offset,last-before.offset)
        val edit=AiEdit(++aiUndoSerial,first!=last)
        aiUndo=AiUndo(edit,c,first,original,text,before.absoluteStart,before.absoluteEnd,after.offset,after.text.length,commitDigest(after.text))
        onAiEditCompleted?.invoke(edit)
    }
    private fun sameSnapshot(a:Snapshot?,b:Snapshot?)=a!=null&&b!=null&&a.offset==b.offset&&a.text==b.text&&a.start==b.start&&a.end==b.end
    private fun readAiSnapshot(c:InputConnection,valid:()->Boolean,waiting:Snapshot?=null,done:(Snapshot?)->Unit){
        if(c !is AsyncEditorSnapshot){done(if(valid())snapshot(c)else null);return}
        val deadline=android.os.SystemClock.uptimeMillis()+1200
        fun poll(){
            if(!valid()){done(null);return}
            c.readEditorSnapshot {value->
                if(!valid()){done(null);return@readEditorSnapshot}
                val current=value?.let {snapshot(it)}
                if(waiting!=null&&sameSnapshot(current,waiting)&&android.os.SystemClock.uptimeMillis()<deadline)cursorHandler.postDelayed({poll()},16)
                else done(current)
            }
        }
        poll()
    }
    private fun observeAiEdit(c:InputConnection,before:Snapshot,first:Int,last:Int,text:String){
        val epoch=aiUndoEpoch
        readAiSnapshot(c,{aiUndoEpoch==epoch&&connection()===c},before){after->
            if(aiUndoEpoch==epoch)rememberAiEdit(c,before,after,first,last,text)
        }
    }
    /** Revalidate the same editor, exact document window and caret before selecting
     * our range. An unrelated edit or an inconsistent/unavailable read never licenses deletion. */
    fun undoAiEdit(id:Long,done:(Boolean)->Unit){
        val record=aiUndo
        if(record==null||record.edit.id!=id||aiUndoBusy||hasGhost||composing.isNotEmpty()||connection()!==record.owner){done(false);return}
        val c=record.owner;val epoch=aiUndoEpoch;aiUndoBusy=true
        var delivered=false
        fun valid()=aiUndoEpoch==epoch&&aiUndo===record&&connection()===c
        fun finish(success:Boolean){if(delivered)return;delivered=true;if(aiUndoEpoch==epoch)aiUndoBusy=false;if(success&&aiUndo===record)clearAiUndo();done(success)}
        fun matches(value:Snapshot?)=value!=null&&value.offset==record.offset&&value.text.length==record.length&&commitDigest(value.text).contentEquals(record.digest)
        val first=record.first;val last=first+record.inserted.length
        readAiSnapshot(c,::valid){current->
            if(!valid()||!matches(current)||current!!.absoluteStart!=last||current.absoluteEnd!=last){finish(false);return@readAiSnapshot}
            clearCommitAcks();tapSpace=null
            if(!c.setSelection(first,last)){finish(false);return@readAiSnapshot}
            fun restoreCaret(){if(valid())readAiSnapshot(c,::valid){selected->if(matches(selected)&&selected!!.absoluteStart==first&&selected.absoluteEnd==last)c.setSelection(current.absoluteStart,current.absoluteEnd)}}
            readAiSnapshot(c,::valid,current){selected->
                if(!valid()||!matches(selected)||selected!!.absoluteStart!=first||selected.absoluteEnd!=last){restoreCaret();finish(false);return@readAiSnapshot}
                // Empty originals need an actual empty replacement, not commitChecked's no-op.
                invalidateEditHistory()
                val submitted=if(record.original.isEmpty())c.commitText("",1)else commitChecked(record.original)
                if(!submitted){restoreCaret();finish(false);return@readAiSnapshot}
                readAiSnapshot(c,::valid,selected){after->
                    val success=valid()&&replacementObserved(selected,after,first,last,record.original)
                    if(success){composing="";ownedComposition=null;c.setSelection(record.selectionStart,record.selectionEnd)}
                    else restoreCaret()
                    finish(success)
                }
            }
        }
    }
    private var selectionAnchor:Int?=null
    private var selectionHead:Int?=null
    private val ownSelections=mutableSetOf<Pair<Int,Int>>()
    private var cursorOwner:InputConnection?=null
    private var cursorGeneration=0L
    private val cursorHandler=android.os.Handler(android.os.Looper.getMainLooper())
    // Ephemeral, bounded ownership proof: positions/length, 128-unit context windows and
    // an insertion digest. No persistent history or key events. A baseline is read once;
    // later verification only runs for a potentially matching native acknowledgement.
    private var trackCommitAcks=true
    private var commitOwner:InputConnection?=null
    private var commitCursor:Pair<Int,Int>?=null
    private data class CommitAnchor(val length:Int,val start:Int,val end:Int,val before:String,val after:String)
    private data class CommitAck(val position:Pair<Int,Int>,val anchor:CommitAnchor,val first:Int,val count:Int,
                                 val before:String,val after:String,val digest:ByteArray)
    private val commitAcks=ArrayDeque<CommitAck>()
    private var commitAnchor:CommitAnchor?=null
    private var commitSnapshotUnavailable=false
    private fun clearCommitAcks(){commitOwner=null;commitCursor=null;commitAnchor=null;commitSnapshotUnavailable=false;commitAcks.clear()}
    fun forgetCommitAcknowledgements(){clearCommitAcks()}
    fun trackCommitAcknowledgements(enabled:Boolean){if(trackCommitAcks!=enabled){clearCommitAcks();trackCommitAcks=enabled}}
    private fun cursor(start:Int,end:Int)=if(start>=0&&end>=0)start to end else null
    private fun anchor(value:Snapshot):CommitAnchor {
        val first=minOf(value.start,value.end);val last=maxOf(value.start,value.end)
        return CommitAnchor(value.text.length,value.absoluteStart,value.absoluteEnd,
            value.text.substring(maxOf(0,first-128),first),value.text.substring(last,minOf(value.text.length,last+128)))
    }
    private fun commitDigest(text:String):ByteArray {
        val bytes=ByteArray(text.length*2)
        text.forEachIndexed {index,char->bytes[index*2]=(char.code ushr 8).toByte();bytes[index*2+1]=char.code.toByte()}
        return try {MessageDigest.getInstance("SHA-256").digest(bytes)}finally {bytes.fill(0)}
    }
    private fun prepareCommitAnchor(c:InputConnection,observed:Snapshot?=null){
        if(!trackCommitAcks||composing.isNotEmpty())return
        if(commitOwner!==c){clearCommitAcks();commitOwner=c}
        if(observed!=null){commitAnchor=anchor(observed);commitCursor=observed.absoluteStart to observed.absoluteEnd;commitSnapshotUnavailable=false;return}
        if(commitAnchor!=null||commitSnapshotUnavailable)return
        val value=snapshot(c,true)
        if(value==null){commitSnapshotUnavailable=true;return}
        commitAnchor=anchor(value);commitCursor=value.absoluteStart to value.absoluteEnd
    }
    private fun committed(c:InputConnection,text:String){
        if(!trackCommitAcks)return
        val before=commitAnchor
        if(composing.isNotEmpty()||commitOwner!==c){clearCommitAcks();return}
        if(before==null)return // Incomplete/unavailable readback never prevents a normal host write.
        val first=minOf(before.start,before.end)
        val next=first.toLong()+text.length
        val length=before.length.toLong()-kotlin.math.abs(before.start-before.end)+text.length
        if(next>Int.MAX_VALUE||commitAcks.size>=64){clearCommitAcks();return}
        if(length !in 0..Int.MAX_VALUE.toLong()){clearCommitAcks();return}
        val position=next.toInt() to next.toInt()
        val following=CommitAnchor(length.toInt(),position.first,position.second,(before.before+text).takeLast(128),before.after)
        commitAcks.addLast(CommitAck(position,following,first,text.length,before.before,before.after,commitDigest(text)))
        commitAnchor=following;commitCursor=position
    }
    private fun matchesCommit(value:Snapshot,expected:CommitAck):Boolean {
        val first=expected.first;val last=first+expected.count
        return value.absoluteStart==expected.position.first&&value.absoluteEnd==expected.position.second&&
            value.text.length==expected.anchor.length&&first>=expected.before.length&&last<=value.text.length&&
            value.text.regionMatches(first-expected.before.length,expected.before,0,expected.before.length)&&
            last+expected.after.length<=value.text.length&&value.text.regionMatches(last,expected.after,0,expected.after.length)&&
            commitDigest(value.text.substring(first,last)).contentEquals(expected.digest)
    }
    /** A dispatched write alone is not ownership. Native ACKs require a complete current
     * readback matching an actual prior anchor, exact inserted bytes, length and caret.
     * English-only notifications can advance metadata without an unnecessary host read. */
    fun consumeCommitAck(start:Int,end:Int,verify:Boolean=true):Boolean {
        val c=connection();val position=cursor(start,end)
        val matching=if(c!=null&&c===commitOwner&&position!=null)commitAcks.indexOfFirst {it.position==position}else -1
        if(matching>=0){
            // Later dispatched commits may already be visible while this older ACK is delivered.
            val actual=if(verify)snapshot(c!!,true)else null
            val owned=ownedComposition
            val priorToPreedit=if(actual!=null&&owned!=null&&owned.owner===c&&owned.text==composing&&replacementObserved(owned.anchor,actual,owned.first,owned.last,owned.text))owned.anchor else actual
            val proven=!verify||(priorToPreedit!=null&&connection()===c&&commitAcks.drop(matching).any {matchesCommit(priorToPreedit,it)})
            if(proven){
                var consumed:CommitAck
                do{consumed=commitAcks.removeFirst()}while(consumed.position!=position)
                commitAnchor=commitAcks.peekLast()?.anchor?:priorToPreedit?.let(::anchor)?:consumed.anchor
                commitCursor=commitAcks.peekLast()?.position?:position
                return verify
            }
        }
        val unavailable=commitSnapshotUnavailable&&c===commitOwner
        clearCommitAcks();commitOwner=c;commitCursor=position;commitSnapshotUnavailable=unavailable
        return false
    }
    fun selectionMode(enabled:Boolean,gesture:Boolean=false){
        cursorGeneration++;cursorHandler.removeCallbacksAndMessages(null);cursorOwner=null
        selectionAnchor=null;selectionHead=null;ownSelections.clear()
        val c=connection()
        if(enabled||gesture){c?.let {snapshot(it)}?.let {selectionAnchor=it.absoluteStart;selectionHead=it.absoluteEnd}}
        if(gesture)cursorOwner=c
    }
    /** A double-space selection starts at the verified pre-space caret. Some hosts
     * accept deletion before exposing it in readback; do not anchor on that old space. */
    fun beginCursorGesture(select:Boolean,spaceToken:Long?,ready:(Boolean)->Unit){
        selectionMode(false,gesture=true)
        val c=cursorOwner?:run {ready(false);return}
        val generation=cursorGeneration
        val owned=tapSpace?.takeIf {spaceToken==it.token&&c===it.owner&&composing.isEmpty()&&!hasGhost&&snapshot(c,true)==it.after}
        if(spaceToken!=null)consumeTapSpace(spaceToken)
        if(owned==null){selectionMode(select,gesture=true);ready(connection()===c);return}
        val start=android.os.SystemClock.uptimeMillis()
        val poll=object:Runnable {override fun run(){
            if(cursorGeneration!=generation||cursorOwner!==c||connection()!==c){ready(false);return}
            val current=snapshot(c,true)
            if(current==owned.before){selectionMode(select,gesture=true);ready(true);return}
            if(current!=owned.after||android.os.SystemClock.uptimeMillis()-start>=240){ready(false);return}
            cursorHandler.postDelayed(this,16)
        }}
        poll.run()
    }
    fun selectionChanged(start:Int,end:Int){
        val c=connection()
        if(c!==commitOwner){clearCommitAcks();commitOwner=c}
        if(commitAcks.isEmpty()){
            if(commitAnchor?.let {it.start!=start||it.end!=end}==true)commitAnchor=null
            commitCursor=cursor(start,end)
        }
        // A drag owns its origin until release. Notifications may be delayed, repeated,
        // coalesced or describe the space we have just removed. None can re-anchor it.
        // Vertical movement reconciles its endpoint from the current host, not this ACK.
        if(cursorOwner!=null&&cursorOwner===c)return
        if(ownSelections.remove(start to end))return
        if(selectionAnchor!=null && (start!=selectionAnchor || end!=selectionHead)){selectionAnchor=start;selectionHead=end}
    }
    fun move(code:Int,select:Boolean=false){
        clearCommitAcks()
        tapSpace=null
        val c=connection()?:return
        // Only the host knows visual line breaks, proportional glyph widths and the
        // remembered horizontal column. DPAD delegates wrapped-line movement to it.
        if(code==KeyEvent.KEYCODE_DPAD_UP||code==KeyEvent.KEYCODE_DPAD_DOWN){key(code,select);return}
        val value=c.getExtractedText(ExtractedTextRequest(),0)
        if(value==null || value.text==null){key(code,select);return}
        val text=value.text.toString();val offset=value.startOffset
        val start=value.selectionStart.coerceIn(0,text.length);val end=value.selectionEnd.coerceIn(0,text.length)
        if(select && selectionAnchor==null){selectionAnchor=offset+start;selectionHead=offset+end}
        val position=if(select||cursorOwner===c)((selectionHead?:offset+end)-offset).coerceIn(0,text.length)else end
        val collapse=if(cursorOwner===c)selectionAnchor?.let {a->selectionHead?.let {b->if(a!=b)a to b else null}}else if(start!=end)(offset+start) to (offset+end)else null
        val breaks=BreakIterator.getCharacterInstance(Locale.ROOT).apply {setText(text)}
        val next=when(code){
            KeyEvent.KEYCODE_DPAD_LEFT->if(!select&&collapse!=null)minOf(collapse.first,collapse.second)-offset else breaks.preceding(position).let {if(it<0)0 else it}
            KeyEvent.KEYCODE_DPAD_RIGHT->if(!select&&collapse!=null)maxOf(collapse.first,collapse.second)-offset else breaks.following(position).let {if(it<0)text.length else it}
            else->position
        }
        val head=offset+next;val anchor=if(select)selectionAnchor?:head else head
        if(cursorOwner!==c){if(ownSelections.size>=32)ownSelections.clear();ownSelections.add(anchor to head)}
        val priorHead=selectionHead;val priorAnchor=selectionAnchor;selectionHead=head;if(!select)selectionAnchor=head
        if(!c.setSelection(anchor,head)){selectionHead=priorHead;selectionAnchor=priorAnchor;key(code,select)}
    }
    /** Serialize host-dependent vertical arrows with later drag steps. Horizontal moves
     * keep an optimistic endpoint, so delayed selection notifications cannot rewind it.
     * The host remains responsible for visual line wrapping and its remembered column. */
    fun moveCursor(code:Int,select:Boolean,complete:(Boolean)->Unit){
        val c=connection()
        if(c==null||cursorOwner!==c){complete(false);return}
        if(code!=KeyEvent.KEYCODE_DPAD_UP&&code!=KeyEvent.KEYCODE_DPAD_DOWN){move(code,select);complete(connection()===c);return}
        val generation=cursorGeneration
        val anchor=selectionAnchor;val head=selectionHead
        val expected=if(head!=null)(if(select)anchor?:head else head) to head else null
        var sent=false;var baseline:Pair<Int,Int>?=null
        var started=android.os.SystemClock.uptimeMillis()
        fun valid()=cursorGeneration==generation&&cursorOwner===c&&connection()===c
        val poll=object:Runnable {override fun run(){
            if(!valid()){complete(false);return}
            val current=snapshot(c)?.let {it.absoluteStart to it.absoluteEnd}
            if(!valid()){complete(false);return}
            val elapsed=android.os.SystemClock.uptimeMillis()-started
            if(!sent){
                if(current==null){key(code,select);complete(true);return}
                // Readback can still describe a preceding horizontal request.
                if(expected!=null&&current!=expected&&current!=(expected.second to expected.first)){
                    if(elapsed>=240){complete(false);return}
                    cursorHandler.postDelayed(this,16);return
                }
                baseline=current;sent=true;started=android.os.SystemClock.uptimeMillis();key(code,select)
                if(valid())run()else complete(false)
                return
            }
            if(current!=null&&current!=baseline){
                val endpoint=if(select&&anchor!=null&&current.second==anchor)current.first else current.second
                selectionHead=endpoint;if(!select)selectionAnchor=endpoint
                if(select&&anchor!=null&&current!=(anchor to endpoint))c.setSelection(anchor,endpoint)
                complete(true);return
            }
            // An arrow at the first/last visual line can legitimately leave the caret unchanged.
            if(elapsed>=160){complete(current!=null);return}
            cursorHandler.postDelayed(this,16)
        }}
        poll.run()
    }
    private data class OwnedComposition(val owner:InputConnection,val anchor:Snapshot,val first:Int,val last:Int,val text:String)
    private var ownedComposition:OwnedComposition?=null
    private data class NativeSpan(val owner:InputConnection,val first:Int,val last:Int)
    private data class NativeAck(val owner:InputConnection,val position:Int,val from:Int,val to:Int)
    private var nativeSpan:NativeSpan?=null
    private val nativeAcks=ArrayDeque<NativeAck>()
    private fun nativeAck(owner:InputConnection,position:Int,from:Int=-1,to:Int=-1){
        if(nativeAcks.size>=64)nativeAcks.removeFirst()
        nativeAcks.addLast(NativeAck(owner,position,from,to))
    }
    /** Native handwriting may acknowledge its composing range even when a host exposes
     * only partial extraction. This metadata NEVER proves AI/replacement ownership. */
    fun consumeNativeCompositionAck(start:Int,end:Int,from:Int,to:Int):Boolean {
        if(start!=end)return false
        val c=connection()?:return false
        val match=nativeAcks.indexOfFirst {it.owner===c&&it.position==end&&it.from==from&&it.to==to}
        if(match<0)return false
        repeat(match+1){nativeAcks.removeFirst()};return true
    }
    private val compositionAcks=ArrayDeque<Triple<InputConnection,Int,Int>>()
    /** Range metadata only identifies a possible delayed ACK. The current host must still
     * contain exactly our latest composition, even when this ACK describes an older span. */
    fun consumeCompositionAck(start:Int,end:Int,from:Int,to:Int):Boolean {
        val c=connection()?:return false
        if(start!=end||end!=to||from<0)return false
        val match=compositionAcks.indexOfFirst {it.first===c&&it.second==from&&it.third==to}
        if(match<0)return false
        val owned=ownedComposition?.takeIf {it.owner===c&&it.text==composing}
        val current=if(owned!=null)snapshot(c,true)else null
        if(owned==null||connection()!==c||ownedComposition!==owned||
            !replacementObserved(owned.anchor,current,owned.first,owned.last,owned.text)){
            compositionAcks.clear();ownedComposition=null;return false
        }
        repeat(match+1){compositionAcks.removeFirst()};return true
    }
    private data class TapSpace(val owner:InputConnection,val token:Long,val before:Snapshot,val after:Snapshot)
    private var tapSpace:TapSpace?=null
    var composing="";private set
    fun compose(text:String){val c=connection()?:return;if(text==composing)return
        invalidateEditHistory()
        tapSpace=null
        // One anchor per composition, never two whole-editor readbacks on every typed letter.
        val observed=if(text.isNotEmpty() && composing.isEmpty())snapshot(c)else null
        val before=observed?.takeIf {it.full}
        val previous=ownedComposition
        val prior=composing
        val nativeBefore=nativeSpan?.takeIf {it.owner===c&&prior.isNotEmpty()}
        val first=nativeBefore?.first?:observed?.let {minOf(it.absoluteStart,it.absoluteEnd)}?:commitCursor?.let {minOf(it.first,it.second)}
        val commitBase=if(prior.isEmpty())before else previous?.takeIf {it.owner===c&&it.text==prior}?.anchor
        val keepsCommits=commitOwner===c&&commitBase!=null&&commitAcks.any {matchesCommit(commitBase,it)}
        if(!keepsCommits)clearCommitAcks()
        val accepted=if(text.isEmpty()){if(composing.isNotEmpty())c.setComposingText("",1);c.finishComposingText()}else c.setComposingText(text,1)
        composing=text;ownedComposition=null
        if(accepted&&connection()===c&&first!=null){
            if(text.isNotEmpty()){
                nativeSpan=NativeSpan(c,first,first+text.length);nativeAck(c,first+text.length,first,first+text.length)
            }else {nativeSpan=null;nativeAck(c,first)}
        }
        if(text.isNotEmpty() && accepted && connection()===c){
            ownedComposition=if(prior.isNotEmpty())previous?.takeIf {it.owner===c && it.text==prior}?.copy(text=text)
                else before?.let {OwnedComposition(c,it,minOf(it.absoluteStart,it.absoluteEnd),maxOf(it.absoluteStart,it.absoluteEnd),text)}
            ownedComposition?.let {if(compositionAcks.size>=64)compositionAcks.removeFirst();compositionAcks.addLast(Triple(c,it.first,it.first+text.length))}
        }
    }
    fun commit(text:String){commitChecked(text)}
    private fun prepareComposingCommit(c:InputConnection,observed:Snapshot?=null):Boolean {
        val owned=ownedComposition?:return false
        if(!trackCommitAcks||owned.owner!==c||owned.text!=composing)return false
        val current=observed?:snapshot(c,true)?:return false
        if(!replacementObserved(owned.anchor,current,owned.first,owned.last,owned.text))return false
        if(commitOwner!==c||commitAcks.none {matchesCommit(owned.anchor,it)})clearCommitAcks()
        commitOwner=c;commitAnchor=anchor(owned.anchor);commitCursor=owned.anchor.absoluteStart to owned.anchor.absoluteEnd
        return true
    }
    /** Keep large clipboard entries intact without a single oversized Binder transaction. */
    fun commitChecked(text:String):Boolean = commitChecked(text,null)
    private fun commitChecked(text:String,observed:Snapshot?):Boolean {
        if(text.isEmpty())return true
        invalidateEditHistory()
        tapSpace=null
        val c=connection()?:return false
        c.beginBatchEdit()
        try {
            var from=0
            val nativeBefore=nativeSpan?.takeIf {it.owner===c&&composing.isNotEmpty()}
            val composingCommit=if(composing.isNotEmpty())prepareComposingCommit(c,observed)else false
            if(!composingCommit)prepareCommitAnchor(c)
            while(from<text.length){
                if(connection()!==c)return false
                var end=minOf(from+8192,text.length)
                if(end<text.length&&Character.isHighSurrogate(text[end-1]))end--
                val chunk=text.substring(from,end)
                if(!c.commitText(chunk,1)){clearCommitAcks();return false}
                if(nativeBefore!=null){nativeAck(c,nativeBefore.first+end);nativeSpan=null}
                if(from==0&&composingCommit)composing=""
                committed(c,chunk)
                composing="";ownedComposition=null;from=end
            }
            return true
        }finally {c.endBatchEdit()}
    }
    data class ObservedCommit(val submitted:Boolean,val verified:Boolean)
    /** Only a connection identity and insertion endpoint; no stored editor context. */
    class WordTail internal constructor(internal val owner:InputConnection,internal val end:Int)
    /** Called after verified commits, before the next native preedit is composed into the host. */
    fun confirmedWordTail(text:String,previous:WordTail?=null,addedLength:Int=text.length):WordTail? {
        if(text.isEmpty()||text.length>128||addedLength !in 1..text.length||hasGhost||composing.isNotEmpty())return null
        val c=connection()?:return null
        if(previous!=null&&previous.owner!==c)return null
        val current=snapshot(c,true)?:return null
        if(connection()!==c||current.start!=current.end||
            previous!=null&&current.absoluteEnd.toLong()!=previous.end.toLong()+addedLength||
            !current.rangeMatches(current.absoluteEnd-text.length,current.absoluteEnd,text))return null
        return WordTail(c,current.absoluteEnd)
    }
    /** Record only an observed insertion, so a later space gesture cannot delete foreign text. */
    fun commitTapSpace(token:Long):Boolean {
        val c=connection()?:return false
        val before=if(composing.isEmpty()&&!hasGhost)snapshot(c,true)?.takeIf {it.start==it.end}else null
        if(before!=null)prepareCommitAnchor(c,before)
        val submitted=commitChecked(" ")
        val after=if(submitted&&before!=null&&connection()===c)snapshot(c,true)else null
        if(before!=null&&after!=null&&replacementObserved(before,after,before.absoluteEnd,before.absoluteEnd," "))
            tapSpace=TapSpace(c,token,before,after)
        return submitted
    }
    /** Consume once, at the exact unchanged caret/context owned by that particular first tap. */
    fun consumeTapSpace(token:Long):Boolean {
        val owned=tapSpace?:return false;tapSpace=null
        val c=connection()
        if(owned.token!=token||c!==owned.owner||composing.isNotEmpty()||hasGhost||snapshot(c,true)!=owned.after)return false
        clearCommitAcks()
        c.beginBatchEdit()
        return try {
            if(connection()!==c||snapshot(c,true)!=owned.after)false
            else c.deleteSurroundingText(1,0)&&connection()===c&&snapshot(c,true)==owned.before
        }finally {c.endBatchEdit()}
    }
    /** Host compatibility uses the normal commit path; only a complete exact readback permits learning. */
    fun commitObserved(text:String,expectedContext:EditorContext?=null,aiEdit:Boolean=false):ObservedCommit {
        if(text.isEmpty() || hasGhost)return ObservedCommit(false,false)
        val c=connection()?:return ObservedCommit(false,false)
        val before=snapshot(c,!aiEdit)
        if(expectedContext!=null&&(before==null||!matchesContext(expectedContext,before)))return ObservedCommit(false,false)
        if(before!=null)prepareCommitAnchor(c,before)
        val owned=ownedComposition
        val range=if(before==null)null else if(composing.isEmpty())
            minOf(before.absoluteStart,before.absoluteEnd) to maxOf(before.absoluteStart,before.absoluteEnd)
        else owned?.takeIf {it.owner===c && it.text==composing && replacementObserved(it.anchor,before,it.first,it.last,it.text)}
            ?.let {it.first to it.first+it.text.length}
        if(connection()!==c)return ObservedCommit(false,false)
        val undoRange=range?:if(aiEdit)nativeSpan?.takeIf {it.owner===c&&before?.rangeMatches(it.first,it.last,composing)==true}?.let {it.first to it.last}else null
        val submitted=commitChecked(text,before)
        val verified=submitted && range!=null && before!=null && connection()===c &&
            replacementObserved(before,snapshot(c,true),range.first,range.second,text)
        if(aiEdit&&submitted&&before!=null&&undoRange!=null)observeAiEdit(c,before,undoRange.first,undoRange.second,text)
        return ObservedCommit(submitted,verified)
    }
    /** Explicit phrase adoption in own-app editors uses their actual input thread.
     * The caller's original consent/revision and both context sides must still match
     * immediately before dispatch; a later readback alone cannot authorize a write. */
    fun commitContextual(text:String,expectedContext:EditorContext,valid:()->Boolean,done:(ObservedCommit)->Unit){
        val c=connection()
        if(c !is AsyncEditorSnapshot){done(if(valid())commitObserved(text,expectedContext,aiEdit=true)else ObservedCommit(false,false));return}
        if(text.isEmpty()||hasGhost||composing.isNotEmpty()||!valid()){done(ObservedCommit(false,false));return}
        var submitted=false
        val state=PendingCompletion(c,c,text,valid,{verified->done(ObservedCommit(submitted,verified))},accepting=true)
        pendingCompletion=state
        readCompletion(state){before->
            if(before==null||before.start!=before.end||!valid()||!matchesContext(expectedContext,before)){
                completePending(state,false,true);return@readCompletion
            }
            state.anchor=before;prepareCommitAnchor(c,before);state.written=true
            submitted=commitChecked(text,before)
            if(!submitted){completePending(state,false);return@readCompletion}
            readCompletion(state,before){after->
                val verified=replacementObserved(before,after,before.absoluteEnd,before.absoluteEnd,text)
                if(verified)rememberAiEdit(c,before,after,before.absoluteEnd,before.absoluteEnd,text)
                completePending(state,verified,verified)
            }
        }
    }
    /** A finalized dictation tail may receive model-selected expressions only while
     * its exact original bytes and the caller's revision still belong to this editor. */
    fun replaceTailContextual(expected:String,replacement:String,expectedContext:EditorContext,valid:()->Boolean,done:(Boolean)->Unit){
        val c=connection()
        if(c !is AsyncEditorSnapshot){
            val before=c?.let {snapshot(it)}
            done(before!=null&&valid()&&matchesContext(expectedContext,before)&&replaceTail(expected,replacement,expectedContext,aiEdit=true));return
        }
        if(expected.isEmpty()||hasGhost||composing.isNotEmpty()||!valid()){done(false);return}
        val state=PendingCompletion(c,c,replacement,valid,done,accepting=true);pendingCompletion=state
        readCompletion(state){before->
            val last=before?.absoluteEnd?:0;val first=last-expected.length
            if(before==null||before.start!=before.end||!valid()||!matchesContext(expectedContext,before)||!before.rangeMatches(first,last,expected)){
                completePending(state,false,true);return@readCompletion
            }
            state.anchor=before
            recordCompletionCancellation(c,first,last,first+replacement.length)
            if(!c.setSelection(first,last)){completePending(state,false);return@readCompletion}
            readCompletion(state,before){selected->
                val owned=selected!=null&&selected.offset==before.offset&&selected.text==before.text&&selected.absoluteStart==first&&selected.absoluteEnd==last
                if(!owned||!valid()){
                    restoreTailSelection(c,before,first,last)
                    completePending(state,false,true);return@readCompletion
                }
                state.written=true
                invalidateEditHistory()
                if(!c.commitText(replacement,1)){restoreTailSelection(c,before,first,last);completePending(state,false);return@readCompletion}
                readCompletion(state,selected){after->
                    val accepted=replacementObserved(selected!!,after,first,last,replacement)
                    if(accepted)rememberAiEdit(c,before,after,first,last,replacement)
                    completePending(state,accepted)
                }
            }
        }
    }
    fun finish(){if(hasGhost){discardGhost();return};val c=connection();if(c?.finishComposingText()==true)nativeSpan?.takeIf {it.owner===c}?.let {nativeAck(c,it.last)};nativeSpan=null;composing="";ownedComposition=null}
    fun forget(preserveAiUndo:Boolean=false){forgetEditHistory();if(!preserveAiUndo)clearAiUndo();clearCompletionCancellationAcknowledgements();streamTarget=null;pendingCompletion?.let {completePending(it,false)};clearCommitAcks();compositionAcks.clear();nativeAcks.clear();nativeSpan=null;composing="";ownedComposition=null;tapSpace=null;ghostState=null;hostGhostState=null;streamAcks.clear();selectionMode(false)}
    fun delete(){val c=connection()?:return
        clearCommitAcks()
        tapSpace=null
        val selected=c.getSelectedText(0)
        if(!selected.isNullOrEmpty()){invalidateEditHistory();c.commitText("",1);return}
        val before=c.getTextBeforeCursor(128,0)?.toString().orEmpty()
        if(before.isNotEmpty()) {
            invalidateEditHistory()
            val iterator=BreakIterator.getCharacterInstance(Locale.ROOT);iterator.setText(before)
            val start=iterator.preceding(before.length)
            val count=if(start>=0)before.length-start else Character.charCount(before.codePointBefore(before.length))
            c.deleteSurroundingText(count,0)
        }else {c.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_DEL));c.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_DEL))}
    }
    fun key(code:Int,select:Boolean=false){
        clearCommitAcks()
        val c=connection()?:return;val time=android.os.SystemClock.uptimeMillis()
        fun event(action:Int,key:Int,meta:Int)=KeyEvent(time,android.os.SystemClock.uptimeMillis(),action,key,0,meta,
            android.view.KeyCharacterMap.VIRTUAL_KEYBOARD,0,KeyEvent.FLAG_SOFT_KEYBOARD or KeyEvent.FLAG_KEEP_TOUCH_MODE,android.view.InputDevice.SOURCE_KEYBOARD)
        val meta=if(select)KeyEvent.META_SHIFT_ON else 0
        // TextView movement also tracks Shift in its editable meta state. Pair it
        // explicitly, and always release it so a selection never leaves Shift stuck.
        if(select)c.sendKeyEvent(event(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_SHIFT_LEFT,meta))
        try{c.sendKeyEvent(event(KeyEvent.ACTION_DOWN,code,meta));c.sendKeyEvent(event(KeyEvent.ACTION_UP,code,meta))}
        finally{if(select)c.sendKeyEvent(event(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_SHIFT_LEFT,0))}
    }
    fun menu(id:Int):Boolean {clearCommitAcks();if(id in setOf(android.R.id.cut,android.R.id.paste))invalidateEditHistory();return connection()?.performContextMenuAction(id)?:false}
    fun cursorRange():Pair<Int,Int>? = connection()?.let {snapshot(it)?.let {value->value.absoluteStart to value.absoluteEnd}}
    /** Explicit opt-in gesture only. Refuse partial extracted text rather than clearing an unknown range. */
    fun clearEditor():Boolean {
        clearCommitAcks()
        val c=connection()?:return false
        val value=snapshot(c,true)?:return false
        if(connection()!==c || value.offset!=0)return false
        invalidateEditHistory()
        c.beginBatchEdit()
        try {
            if(!c.setSelection(0,value.text.length)||connection()!==c)return false
            if(!c.commitText("",1))return false
            c.finishComposingText();composing="";ownedComposition=null;selectionMode(false)
            return true
        }finally {c.endBatchEdit()}
    }
    fun pair(open:String,close:String){val c=connection()?:return;c.beginBatchEdit();try {commit(open+close);key(KeyEvent.KEYCODE_DPAD_LEFT)}finally{c.endBatchEdit()}}
    fun enter(info:EditorInfo?) {
        invalidateEditHistory()
        val c=connection()?:return
        val action=info?.imeOptions?.and(EditorInfo.IME_MASK_ACTION)?:EditorInfo.IME_ACTION_NONE
        if(info!=null && (info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION)==0 && action!=EditorInfo.IME_ACTION_NONE && action!=EditorInfo.IME_ACTION_UNSPECIFIED) {
            if(!c.performEditorAction(if(info.actionId!=0)info.actionId else action))c.commitText("\n",1)
        }else c.commitText("\n",1)
    }
    private data class Ghost(val owner:InputConnection,val anchor:Snapshot,val text:String)
    internal data class Snapshot(val text:String,val offset:Int,val start:Int,val end:Int,val full:Boolean=true) {
        val absoluteStart get()=offset+start
        val absoluteEnd get()=offset+end
        fun rangeMatches(first:Int,last:Int,expected:String):Boolean {
            val relative=first-offset
            return relative>=0 && last>=first && last-offset<=text.length &&
                text.substring(relative,last-offset)==expected
        }
    }
    private data class HostGhost(val owner:InputConnection,val start:Int,val text:String,val live:Boolean,val anchor:Snapshot,val originalLast:Int=start)
    private val streamAcks=linkedSetOf<Pair<Int,Int>>()
    private var hostGhostState:HostGhost?=null
    class TextTarget internal constructor(internal val owner:InputConnection,internal val anchor:Snapshot,internal val first:Int,internal val last:Int,val text:String)
    private var streamTarget:TextTarget?=null
    /** Complete selected range, otherwise the entire editor; never a truncated cursor tail. */
    fun textTarget():TextTarget? {
        if(hasGhost||composing.isNotEmpty())return null
        val c=connection()?:return null;val value=snapshot(c,true)?:return null
        val selected=value.start!=value.end
        val first=if(selected)minOf(value.absoluteStart,value.absoluteEnd)else value.offset
        val last=if(selected)maxOf(value.absoluteStart,value.absoluteEnd)else value.offset+value.text.length
        val text=value.text.substring(first-value.offset,last-value.offset)
        return if(text.isBlank()||connection()!==c)null else TextTarget(c,value,first,last,text)
    }
    fun targetCurrent(target:TextTarget)=connection()===target.owner&&snapshot(target.owner,true)==target.anchor
    fun prepareStreamReplacement(target:TextTarget):Boolean {
        if(hasGhost||!targetCurrent(target))return false
        streamTarget=target;return true
    }
    fun cancelStreamReplacement(){streamTarget=null}
    val hasStream get()=hostGhostState?.live==true
    fun ownsStream():Boolean {
        val state=hostGhostState?.takeIf {it.live}?:return false
        return connection()===state.owner&&replacementObserved(state.anchor,snapshot(state.owner),state.start,state.originalLast,state.text)
    }
    fun replaceTarget(target:TextTarget,text:String):Boolean {
        if(text.isEmpty()||hasGhost||!targetCurrent(target))return false
        val c=target.owner;c.beginBatchEdit()
        return try {
            if(!c.setSelection(target.first,target.last))false
            else {val selected=snapshot(c,true);if(selected==null||selected.absoluteStart!=target.first||selected.absoluteEnd!=target.last||!selected.rangeMatches(target.first,target.last,target.text))false else {
                val result=commitObserved(text).verified
                if(result)rememberAiEdit(c,target.anchor,snapshot(c,true),target.first,target.last,text)
                result
            }}
        }finally {c.endBatchEdit()}
    }
    enum class HostGhostCheck { NONE, EMPTY_OR_COMPOSING, NO_CONNECTION, OWNER_CHANGED, NO_SNAPSHOT, SELECTED,
        STALE_RANGE, TOO_LONG, DISPATCH_REFUSED, AFTER_UNAVAILABLE, AFTER_UNCHANGED, AFTER_CHANGED, VERIFIED }
    var hostGhostCheck=HostGhostCheck.NONE;private set
    val hasHostGhost get()=hostGhostState!=null
    private class PendingCompletion(val owner:InputConnection,val reader:AsyncEditorSnapshot,val text:String,
        val valid:()->Boolean,val ready:(Boolean)->Unit,var anchor:Snapshot?=null,var written:Boolean=false,var cancelled:Boolean=false,var accepting:Boolean=false){
        val cancelledCallbacks=mutableListOf<(Boolean)->Unit>()
    }
    private var pendingCompletion:PendingCompletion?=null
    private data class CompletionCancellationAck(val owner:InputConnection,val generation:Long,val positions:MutableSet<Pair<Int,Int>>)
    private var completionCancellationSerial=0L
    private var completionCancellationGeneration:Long?=null
    private var completionCancellationAck:CompletionCancellationAck?=null
    /** Only a pending explicit phrase adoption may preserve these two temporary
     * selection ACKs. It still revalidates the original context after removal. */
    fun beginCompletionCancellationAcknowledgements():Long {
        val generation=++completionCancellationSerial
        completionCancellationGeneration=generation;completionCancellationAck=null
        return generation
    }
    fun clearCompletionCancellationAcknowledgements(){completionCancellationSerial++;completionCancellationGeneration=null;completionCancellationAck=null}
    fun consumeCompletionCancellationAck(generation:Long,start:Int,end:Int):Boolean {
        val ack=completionCancellationAck?:return false
        return completionCancellationGeneration==generation&&ack.generation==generation&&connection()===ack.owner&&ack.positions.remove(start to end)
    }
    private fun recordCompletionCancellation(c:InputConnection,start:Int,last:Int,resultEnd:Int=start){
        val generation=completionCancellationGeneration?:return
        val positions=mutableSetOf(start to last,resultEnd to resultEnd)
        if(resultEnd!=start)positions.add(last to last)
        completionCancellationAck=CompletionCancellationAck(c,generation,positions)
    }
    val hasPendingCompletion get()=pendingCompletion!=null
    private var ghostState:Ghost?=null
    val hasGhost get()=ghostState!=null||hasHostGhost||hasPendingCompletion
    private fun snapshot(c:InputConnection,complete:Boolean=false):Snapshot? {
        val value=c.getExtractedText(ExtractedTextRequest(),0)?:return null
        return snapshot(value,complete)
    }
    private fun snapshot(value:ExtractedText,complete:Boolean=false):Snapshot? {
        val full=value.startOffset==0&&value.partialStartOffset<0&&value.partialEndOffset<0
        if(complete&&!full)return null
        val text=value.text?.toString()?:return null
        if(value.startOffset<0 || value.startOffset.toLong()+text.length>Int.MAX_VALUE ||
            value.selectionStart !in 0..text.length || value.selectionEnd !in 0..text.length)return null
        return Snapshot(text,value.startOffset,value.selectionStart,value.selectionEnd,full)
    }
    private fun completionCurrent(state:PendingCompletion)=pendingCompletion===state&&connection()===state.owner
    private fun completePending(state:PendingCompletion,shown:Boolean,safelyCancelled:Boolean=false){
        if(pendingCompletion!==state)return
        pendingCompletion=null
        if(!shown)hostGhostState?.takeIf {!it.live&&it.owner===state.owner&&it.text==state.text}?.let(::clearHostGhost)
        state.ready(shown)
        state.cancelledCallbacks.forEach {it(safelyCancelled)}
    }
    private fun readCompletion(state:PendingCompletion,waiting:Snapshot?=null,done:(Snapshot?)->Unit){
        val deadline=android.os.SystemClock.uptimeMillis()+1200
        fun poll(){state.reader.readEditorSnapshot {value->
            if(pendingCompletion!==state)return@readEditorSnapshot
            if(!completionCurrent(state)){completePending(state,false);return@readEditorSnapshot}
            val current=value?.let {snapshot(it)}
            if(waiting!=null&&current==waiting&&android.os.SystemClock.uptimeMillis()<deadline){
                cursorHandler.postDelayed({poll()},16)
            }else done(current)
        }}
        poll()
    }
    /** Own-app WebViews expose an unknown cached offset on the main thread. Prepare and
     * verify on their actual input thread; dispatch=true alone never becomes a shown ghost. */
    fun previewCompletion(text:String,hostComposition:Boolean,valid:()->Boolean,expectedContext:EditorContext?=null,done:(Boolean)->Unit){
        val c=connection()
        if(c !is AsyncEditorSnapshot){done(valid()&&ghost(text,hostComposition,expectedContext));return}
        if(text.isEmpty()||composing.isNotEmpty()||hasGhost){done(false);return}
        val state=PendingCompletion(c,c,text,valid,done);pendingCompletion=state
        readCompletion(state){before->
            if(before==null){hostGhostCheck=HostGhostCheck.NO_SNAPSHOT;completePending(state,false,true);return@readCompletion}
            if(before.start!=before.end||!valid()||(expectedContext!=null&&!matchesContext(expectedContext,before))){completePending(state,false,true);return@readCompletion}
            state.anchor=before
            if(!hostComposition){ghostState=Ghost(c,before,text);completePending(state,true);return@readCompletion}
            val start=before.absoluteEnd
            if(start.toLong()+text.length>Int.MAX_VALUE){completePending(state,false,true);return@readCompletion}
            val styled=android.text.SpannableString(text).apply {setSpan(android.text.style.ForegroundColorSpan(0xff8a8f98.toInt()),0,length,android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)}
            state.written=true
            invalidateEditHistory()
            if(!c.setComposingText(styled,1)){completePending(state,false,true);return@readCompletion}
            readCompletion(state,before){after->
                if(state.cancelled||!valid()){removePendingCompletion(state,after);return@readCompletion}
                if(!replacementObserved(before,after,start,start,text)){
                    hostGhostCheck=if(after==null)HostGhostCheck.AFTER_UNAVAILABLE else if(after==before)HostGhostCheck.AFTER_UNCHANGED else HostGhostCheck.AFTER_CHANGED
                    completePending(state,false);return@readCompletion
                }
                hostGhostState=HostGhost(c,start,text,false,before);composing=text;hostGhostCheck=HostGhostCheck.VERIFIED
                completePending(state,true)
            }
        }
    }
    /** An expected insertion ACK is deferred until the in-flight exact snapshot check.
     * A failed check rejects the result and invalidates the service's strict AI revision. */
    fun defersCompletionAck(start:Int,end:Int):Boolean {
        val state=pendingCompletion?:return false
        val anchor=state.anchor?:return false
        return !state.cancelled&&state.written&&completionCurrent(state)&&start==end&&end==anchor.absoluteEnd+state.text.length
    }
    fun verifyHostGhostAck(start:Int,end:Int,done:(Boolean)->Unit):Boolean {
        val ghost=hostGhostState?.takeIf {!it.live}?:return false
        val c=connection()
        if(c !is AsyncEditorSnapshot||c!==ghost.owner||start!=end||end!=ghost.start+ghost.text.length)return false
        c.readEditorSnapshot {value->
            if(hostGhostState!==ghost||pendingCompletion!=null||connection()!==c)return@readEditorSnapshot
            done(value?.let {snapshot(it)}?.let {replacementObserved(ghost.anchor,it,ghost.start,ghost.start,ghost.text)}==true)
        }
        return true
    }
    fun cancelCompletionPreview(done:(Boolean)->Unit){
        pendingCompletion?.let {state->
            state.cancelledCallbacks+=done
            if(state.accepting)return
            state.cancelled=true
            if(!state.written)completePending(state,false,true)
            return
        }
        val ghost=hostGhostState
        val c=connection()
        if(ghost==null||ghost.live||c !is AsyncEditorSnapshot){done(discardGhost());return}
        if(c!==ghost.owner){clearHostGhost(ghost);done(false);return}
        val state=PendingCompletion(c,c,ghost.text,{false},{},ghost.anchor,true,true)
        state.cancelledCallbacks+=done;pendingCompletion=state
        readCompletion(state){removePendingCompletion(state,it)}
    }
    fun acceptCompletionPreview(done:(Boolean)->Unit){
        val ghost=hostGhostState;val c=connection();val visual=ghostState
        if(visual!=null&&c is AsyncEditorSnapshot&&c===visual.owner){
            if(pendingCompletion!=null){done(false);return}
            val state=PendingCompletion(c,c,visual.text,{true},done,visual.anchor,accepting=true);pendingCompletion=state
            readCompletion(state){before->
                if(before!=visual.anchor||!c.finishComposingText()){
                    ghostState=null;completePending(state,false);return@readCompletion
                }
                invalidateEditHistory()
                if(!c.commitText(visual.text,1)){ghostState=null;completePending(state,false);return@readCompletion}
                state.written=true
                readCompletion(state){after->
                    val accepted=replacementObserved(visual.anchor,after,visual.anchor.absoluteEnd,visual.anchor.absoluteEnd,visual.text)
                    if(accepted)rememberAiEdit(c,visual.anchor,after,visual.anchor.absoluteEnd,visual.anchor.absoluteEnd,visual.text)
                    ghostState=null;completePending(state,accepted,accepted)
                }
            }
            return
        }
        if(ghost==null||ghost.live||c !is AsyncEditorSnapshot){done(acceptGhost());return}
        if(pendingCompletion!=null||c!==ghost.owner){done(false);return}
        val state=PendingCompletion(c,c,ghost.text,{true},done,ghost.anchor,true,accepting=true)
        pendingCompletion=state
        readCompletion(state){before->
            if(!replacementObserved(ghost.anchor,before,ghost.start,ghost.start,ghost.text)||!c.finishComposingText()){
                completePending(state,false);return@readCompletion
            }
            readCompletion(state){after->
                val accepted=replacementObserved(ghost.anchor,after,ghost.start,ghost.start,ghost.text)
                if(accepted)rememberAiEdit(c,ghost.anchor,after,ghost.start,ghost.start,ghost.text)
                if(accepted)clearHostGhost(ghost)
                completePending(state,accepted,accepted)
            }
        }
    }
    private fun removePendingCompletion(state:PendingCompletion,current:Snapshot?){
        val before=state.anchor
        if(before==null||current==null){completePending(state,false);return}
        val start=before.absoluteEnd;val last=start+state.text.length
        val expected=before.text.replaceRange(start-before.offset,start-before.offset,state.text)
        // A missing/foreign range is never deleted, including an equal-length replacement.
        if(current.offset!=before.offset||current.text!=expected){completePending(state,false,current==before);return}
        val c=state.owner
        recordCompletionCancellation(c,start,last)
        if(!c.finishComposingText()||!c.setSelection(start,last)){completePending(state,false);return}
        readCompletion(state,current){selected->
            if(selected==null||selected.offset!=current.offset||selected.text!=current.text||
                selected.absoluteStart!=start||selected.absoluteEnd!=last){completePending(state,false);return@readCompletion}
            if(!c.commitText("",1)){completePending(state,false);return@readCompletion}
            readCompletion(state,selected){after->
                val removed=replacementObserved(selected,after,start,last,"")
                if(removed){
                    fun adjusted(position:Int)=if(position<=start)position else if(position>=last)position-state.text.length else start
                    val first=adjusted(current.absoluteStart);val end=adjusted(current.absoluteEnd)
                    if(first!=start||end!=start)c.setSelection(first,end)
                }
                completePending(state,false,removed)
            }
        }
    }
    private fun replacementObserved(before:Snapshot,after:Snapshot?,first:Int,last:Int,replacement:String):Boolean =
        after!=null && after.offset==before.offset &&
            after.text==before.text.replaceRange(first-before.offset,last-before.offset,replacement) &&
            after.absoluteStart==first+replacement.length && after.absoluteEnd==first+replacement.length
    val ghostStart:Int? get()=ghostState?.anchor?.absoluteEnd
    /** Candidate-span metadata is optional in real editors. Only exact observed ownership
     * may acknowledge an ordinary AI preview; foreign edits/caret movement never qualify. */
    fun ownsHostGhostAck(start:Int,end:Int):Boolean {
        val state=hostGhostState?.takeIf {!it.live}?:return false
        if(start!=end || end!=state.start+state.text.length || composing!=state.text)return false
        val c=connection()?:return false
        if(c!==state.owner)return false
        val current=snapshot(c)?:return false
        return connection()===c && hostGhostState===state &&
            replacementObserved(state.anchor,current,state.start,state.start,state.text)
    }
    /** Pending suggestions are memory only: composing text is already host-owned text. */
    fun ghost(text:String,hostComposition:Boolean=false,expectedContext:EditorContext?=null):Boolean {
        if(hasPendingCompletion)return false
        if(hostComposition)return if(ghostState==null)hostGhost(text,expectedContext=expectedContext)else false
        if(hasHostGhost)return false
        if(text.isEmpty()||composing.isNotEmpty())return false
        val c=connection()?:return false
        val value=snapshot(c)?:return false
        if(expectedContext!=null&&(connection()!==c||!matchesContext(expectedContext,value)))return false
        if(value.start!=value.end)return false
        val previous=ghostState
        if(previous!=null&&(previous.owner!==c||previous.anchor!=value))return false
        ghostState=Ghost(c,value,text)
        return true
    }
    fun acceptGhost():Boolean {
        if(hasHostGhost)return acceptHostGhost()
        val state=ghostState?:return false
        val c=connection()
        if(c!==state.owner||snapshot(c)!=state.anchor){ghostState=null;return false}
        // Revalidate after any editor-side composition cleanup; only acceptance writes.
        if(!c.finishComposingText())return false
        if(connection()!==c||snapshot(c)!=state.anchor){ghostState=null;return false}
        invalidateEditHistory()
        val committed=c.commitText(state.text,1)
        val after=snapshot(c)
        val accepted=committed&&replacementObserved(state.anchor,after,state.anchor.absoluteEnd,state.anchor.absoluteEnd,state.text)
        if(accepted)rememberAiEdit(c,state.anchor,after,state.anchor.absoluteEnd,state.anchor.absoluteEnd,state.text)
        if(accepted||after!=state.anchor)ghostState=null
        return accepted
    }
    fun discardGhost():Boolean {ghostState=null;return if(hasHostGhost)discardHostGhost()else true}
    /** An explicitly requested assistant write is host text; ordinary AI completion stays visual. */
    fun stream(text:String):Boolean=if(text.codePointCount(0,text.length)<=AiContracts.MAX_WRITE_CHARS&&!hasPendingCompletion&&ghostState==null&&(hostGhostState==null||hostGhostState?.live==true))hostGhost(text,null)else false
    fun finishStream(completed:Boolean=true):Boolean {
        streamTarget=null
        val state=hostGhostState?.takeIf {it.live}?:return false
        if(!ownsStream()){
            if(connection()===state.owner&&snapshot(state.owner)?.let {matchesHostGhost(it,state,false)}==true)state.owner.finishComposingText()
            clearHostGhost(state);return false
        }
        val accepted=acceptHostGhost(notify=completed)
        if(!accepted){
            // Cursor movement must not leave our old composing span active for the next key.
            // Only end a still-owned range in the same editor; never delete/reselect user edits.
            val c=connection()
            if(c===state.owner&&snapshot(c)?.let {matchesHostGhost(it,state,false)}==true)c.finishComposingText()
            clearHostGhost(state)
        }
        return accepted
    }
    fun consumeStreamAck(start:Int,end:Int):Boolean {
        val state=hostGhostState?.takeIf {it.live}?:return false
        if(start to end !in streamAcks && (start!=state.start+state.text.length||end!=start))return false
        val c=connection();if(c!==state.owner)return false
        val current=snapshot(c)?:return false
        if(!matchesHostGhost(current,state,true))return false
        streamAcks.remove(start to end);return true
    }
    private fun streamAck(start:Int,end:Int){if(streamAcks.size>=24)streamAcks.remove(streamAcks.first());streamAcks.add(start to end)}
    private fun matchesHostGhost(value:Snapshot,state:HostGhost,requireCaret:Boolean)=
        value.rangeMatches(state.start,state.start+state.text.length,state.text) &&
            (!requireCaret || value.absoluteStart==state.start+state.text.length && value.absoluteEnd==state.start+state.text.length)
    private fun clearHostGhost(state:HostGhost){
        if(hostGhostState===state)hostGhostState=null
        if(state.live)streamAcks.clear()
        if(composing==state.text)composing=""
    }
    /** A reversible host preview; the model never owns any text outside this exact range. */
    private fun hostGhost(text:String,color:Int?=0xff8a8f98.toInt(),expectedContext:EditorContext?=null):Boolean {
        fun reject(reason:HostGhostCheck):Boolean {if(color!=null)hostGhostCheck=reason;return false}
        if(text.isEmpty() || (composing.isNotEmpty()&&!hasGhost))return reject(HostGhostCheck.EMPTY_OR_COMPOSING)
        val c=connection()?:return reject(HostGhostCheck.NO_CONNECTION)
        val previous=hostGhostState
        if(previous!=null && previous.owner!==c)return reject(HostGhostCheck.OWNER_CHANGED)
        val value=snapshot(c)?:return reject(HostGhostCheck.NO_SNAPSHOT)
        if(expectedContext!=null&&(connection()!==c||!matchesContext(expectedContext,value)))return reject(HostGhostCheck.STALE_RANGE)
        val target=if(color==null&&previous==null)streamTarget else null
        if(target!=null&&(target.owner!==c||value!=target.anchor))return reject(HostGhostCheck.STALE_RANGE)
        if(value.start!=value.end&&target==null)return reject(HostGhostCheck.SELECTED)
        if(previous!=null && !matchesHostGhost(value,previous,true))return reject(HostGhostCheck.STALE_RANGE)
        if(color==null&&previous!=null&&!replacementObserved(previous.anchor,value,previous.start,previous.originalLast,previous.text))return reject(HostGhostCheck.STALE_RANGE)
        val start=previous?.start?:target?.first?:value.absoluteEnd
        if(start.toLong()+text.length>Int.MAX_VALUE)return reject(HostGhostCheck.TOO_LONG)
        val live=color==null
        val styled:CharSequence=if(color==null)text else android.text.SpannableString(text).apply {setSpan(android.text.style.ForegroundColorSpan(color),0,length,android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)}
        val last=start+(previous?.text?.length?:target?.text?.length?:0)
        c.beginBatchEdit()
        try {
            if(target!=null){
                streamAck(target.first,target.last)
                if(connection()!==c||snapshot(c,true)!=target.anchor||!c.finishComposingText()||!c.setSelection(target.first,target.last))return false
                val selected=snapshot(c,true)?:return false
                if(selected.absoluteStart!=target.first||selected.absoluteEnd!=target.last||!selected.rangeMatches(target.first,target.last,target.text))return false
            }
            // Remote InputConnection booleans acknowledge dispatch, not the host's result.
            // Select and read back the old range even if the host already ended composition.
            if(previous!=null){
                if(live){streamAck(previous.start+previous.text.length,previous.start+previous.text.length);streamAck(start,last)}
                if(!c.finishComposingText() || !c.setSelection(start,last))return false
                val selected=snapshot(c)?:return false
                if(selected.absoluteStart!=start || selected.absoluteEnd!=last || !matchesHostGhost(selected,previous,false))return false
            }
            if(live)streamAck(start+text.length,start+text.length)
            invalidateEditHistory()
            if(!c.setComposingText(styled,1))return reject(HostGhostCheck.DISPATCH_REFUSED)
            val next=HostGhost(c,start,text,live,previous?.anchor?:target?.anchor?:value,previous?.originalLast?:target?.last?:start)
            streamTarget=null
            hostGhostState=next;composing=text
            val after=snapshot(c)
            if(!replacementObserved(value,after,start,last,text)){
                if(after!=null && !matchesHostGhost(after,next,false)){
                    hostGhostState=previous;composing=previous?.text.orEmpty()
                }
                return reject(when {after==null->HostGhostCheck.AFTER_UNAVAILABLE;after==value->HostGhostCheck.AFTER_UNCHANGED;else->HostGhostCheck.AFTER_CHANGED})
            }
            if(color!=null)hostGhostCheck=HostGhostCheck.VERIFIED
            return true
        }finally{c.endBatchEdit()}
    }
    private fun acceptHostGhost(notify:Boolean=true):Boolean {
        val state=hostGhostState?:return false
        val c=connection()
        if(c!==state.owner){clearHostGhost(state);return false}
        val value=snapshot(c)?:return false
        if(!matchesHostGhost(value,state,true))return false
        if(!c.finishComposingText())return false
        val after=snapshot(c)?:return false
        if(!matchesHostGhost(after,state,true))return false
        if(notify)rememberAiEdit(c,state.anchor,after,state.start,state.originalLast,state.text)
        clearHostGhost(state);return true
    }
    private fun discardHostGhost():Boolean {
        val state=hostGhostState?:return true
        val c=connection()
        // onStartInput can already expose the new editor before an old cancellation arrives.
        if(c!==state.owner){clearHostGhost(state);return false}
        val value=snapshot(c)?:return false
        if(!matchesHostGhost(value,state,false)){clearHostGhost(state);return false}
        val last=state.start+state.text.length
        fun adjusted(position:Int)=if(position<=state.start)position else if(position>=last)position-state.text.length else state.start
        c.beginBatchEdit()
        try {
            recordCompletionCancellation(c,state.start,last)
            if(!c.finishComposingText())return false
            if(!c.setSelection(state.start,last))return false
            val selected=snapshot(c)?:return false
            if(selected.absoluteStart!=state.start || selected.absoluteEnd!=last ||
                !matchesHostGhost(selected,state,false) || c.getSelectedText(0)?.toString()!=state.text)return false
            if(!c.commitText("",1)) {
                c.setSelection(value.absoluteStart,value.absoluteEnd)
                return false
            }
            if(!replacementObserved(selected,snapshot(c),state.start,last,"")){
                c.setSelection(value.absoluteStart,value.absoluteEnd)
                return false
            }
            clearHostGhost(state)
            c.setSelection(adjusted(value.absoluteStart),adjusted(value.absoluteEnd))
            return true
        }finally{c.endBatchEdit()}
    }
    fun replaceTail(expected:String,replacement:String,expectedContext:EditorContext?=null,aiEdit:Boolean=false):Boolean {
        val c=connection()?:return false
        if(expected.isEmpty() || hasGhost)return false
        val value=snapshot(c)?:return false
        if(expectedContext!=null&&!matchesContext(expectedContext,value))return false
        val last=value.absoluteEnd;val first=last-expected.length
        if(value.start!=value.end || !value.rangeMatches(first,last,expected))return false
        var restoreSelection=false
        c.beginBatchEdit()
        try {
            if(!c.finishComposingText())return false
            composing=""
            val current=snapshot(c)?:return false
            if(expectedContext!=null&&(current.text!=value.text||current.offset!=value.offset))return false
            if(current.absoluteStart!=last || current.absoluteEnd!=last || !current.rangeMatches(first,last,expected))return false
            restoreSelection=expectedContext!=null
            if(!c.setSelection(first,last))return false
            val selected=snapshot(c)?:return false
            if(expectedContext!=null&&(selected.text!=current.text||selected.offset!=current.offset))return false
            if(selected.absoluteStart!=first || selected.absoluteEnd!=last ||
                !selected.rangeMatches(first,last,expected) || c.getSelectedText(0)?.toString()!=expected)return false
            // One replacement operation keeps the original intact when the host refuses it.
            invalidateEditHistory()
            val committed=c.commitText(replacement,1)
            val observed=committed && replacementObserved(selected,snapshot(c),first,last,replacement)
            if(observed&&aiEdit)rememberAiEdit(c,value,snapshot(c),first,last,replacement)
            if(observed)restoreSelection=false else if(expectedContext==null)c.setSelection(last,last)
            return observed
        }finally{if(restoreSelection)restoreTailSelection(c,value,first,last);c.endBatchEdit()}
    }
    /** Reposition only an actually observed selection still containing our original
     * range and unchanged visible text. A refused read never licenses guessed offsets. */
    private fun restoreTailSelection(c:InputConnection,before:Snapshot,first:Int,last:Int){
        if(connection()!==c)return
        val current=runCatching {snapshot(c)}.getOrNull()?:if(android.os.Build.VERSION.SDK_INT>=31)runCatching {
            c.getSurroundingText(128,128,0)?.let {value->
                val text=value.text.toString()
                if(value.offset<0||value.selectionStart !in 0..text.length||value.selectionEnd !in 0..text.length)null
                else Snapshot(text,value.offset,value.selectionStart,value.selectionEnd,false)
            }
        }.getOrNull()else null
        if(current==null||current.absoluteStart!=first||current.absoluteEnd!=last)return
        val relative=current.offset-before.offset
        if(relative<0||relative+current.text.length>before.text.length||!before.text.regionMatches(relative,current.text,0,current.text.length))return
        if(connection()===c)c.setSelection(before.absoluteStart,before.absoluteEnd)
    }
    fun selected():String=connection()?.getSelectedText(0)?.toString().orEmpty()
    fun replaceSelected(expected:String,replacement:String):Boolean {
        val c=connection()?:return false
        if(expected.isEmpty() || hasGhost || c.getSelectedText(0)?.toString()!=expected)return false
        val value=snapshot(c)?:return false
        val first=minOf(value.absoluteStart,value.absoluteEnd);val last=maxOf(value.absoluteStart,value.absoluteEnd)
        if(!value.rangeMatches(first,last,expected))return false
        c.beginBatchEdit()
        try {
            if(!c.finishComposingText())return false
            composing=""
            val current=snapshot(c)?:return false
            if(current.absoluteStart!=value.absoluteStart || current.absoluteEnd!=value.absoluteEnd ||
                !current.rangeMatches(first,last,expected) || c.getSelectedText(0)?.toString()!=expected)return false
            invalidateEditHistory()
            return c.commitText(replacement,1) && replacementObserved(current,snapshot(c),first,last,replacement)
        }finally{c.endBatchEdit()}
    }
    fun context(limit:Int):String {
        val text=connection()?.getTextBeforeCursor(limit+composing.length,0)?.toString().orEmpty()
        return if(composing.isNotEmpty() && text.endsWith(composing))text.dropLast(composing.length)else text
    }
    private fun matchesContext(expected:EditorContext,value:Snapshot):Boolean =
        EditorContext.capture(value.text,value.offset,value.start,value.end,value.full,composing)?.let(expected::matches)==true
}
