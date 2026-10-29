package me.djyx.modularime.ui

import android.graphics.Color
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.inputmethod.CursorAnchorInfo
import android.widget.PopupWindow
import android.widget.TextView

/** IME-owned pixels only. This non-touchable child window never mutates the editor. */
class CompletionPreview(private val host:View) {
    private val label=TextView(host.context).apply {
        setTextColor(0xff8a8f98.toInt());setBackgroundColor(Color.TRANSPARENT)
        includeFontPadding=false;setPadding(0,0,0,0);maxLines=1;ellipsize=TextUtils.TruncateAt.END
        isClickable=false;isFocusable=false;importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    private val popup=PopupWindow(label,1,1,false).apply {
        isTouchable=false;isOutsideTouchable=false;isFocusable=false
        setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT));elevation=0f;animationStyle=0
        inputMethodMode=PopupWindow.INPUT_METHOD_NOT_NEEDED
        if(Build.VERSION.SDK_INT>=29){setIsLaidOutInScreen(true);setIsClippedToScreen(true);setTouchModal(false)}
    }
    val showing get()=popup.isShowing
    fun clear(){popup.dismiss();label.text=""}
    fun show(text:String,info:CursorAnchorInfo?):Boolean {
        clear()
        if(text.isEmpty()||info==null||!host.isAttachedToWindow||Build.VERSION.SDK_INT<29)return false
        if(info.insertionMarkerFlags and CursorAnchorInfo.FLAG_HAS_VISIBLE_REGION==0)return false
        val x=info.insertionMarkerHorizontal;val top=info.insertionMarkerTop;val bottom=info.insertionMarkerBottom
        if(!x.isFinite()||!top.isFinite()||!bottom.isFinite()||bottom<=top)return false
        val points=floatArrayOf(x,top,x,bottom);info.matrix.mapPoints(points)
        if(points.any {!it.isFinite()})return false
        val d=host.resources.displayMetrics.density
        val screen=host.resources.displayMetrics
        var right=(screen.widthPixels-8*d).toFloat()
        if(Build.VERSION.SDK_INT>=33)info.editorBoundsInfo?.editorBounds?.let {bounds->
            val mapped=RectF(bounds);info.matrix.mapRect(mapped);right=minOf(right,mapped.right-4*d)
            if(points[1]<mapped.top||points[3]>mapped.bottom+2*d)return false
        }
        val origin=IntArray(2);host.getLocationOnScreen(origin)
        val available=right-points[0]
        if(points[0]<0||points[1]<0||points[3]>origin[1]||available<32*d)return false
        label.text=text.replace('\n',' ')
        label.setTextSize(TypedValue.COMPLEX_UNIT_PX,((points[3]-points[1])*.8f).coerceIn(12*d,32*d))
        if(Build.VERSION.SDK_INT>=34)info.textAppearanceInfo?.textSize?.takeIf {it.isFinite()&&it>0}?.let {label.setTextSize(TypedValue.COMPLEX_UNIT_PX,it.coerceIn(12*d,32*d))}
        label.measure(View.MeasureSpec.makeMeasureSpec(available.toInt(),View.MeasureSpec.AT_MOST),View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED))
        popup.width=label.measuredWidth.coerceAtLeast(1);popup.height=label.measuredHeight.coerceAtLeast(1)
        val baseline=floatArrayOf(x,info.insertionMarkerBaseline);info.matrix.mapPoints(baseline)
        val y=if(baseline[1].isFinite())(baseline[1]-label.baseline).toInt()else points[1].toInt()
        return runCatching {popup.showAtLocation(host,Gravity.TOP or Gravity.LEFT,points[0].toInt(),y);popup.isShowing}.getOrDefault(false)
    }
}
