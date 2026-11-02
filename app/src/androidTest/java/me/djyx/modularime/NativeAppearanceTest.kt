package me.djyx.modularime

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Matrix
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.CursorAnchorInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.core.*
import me.djyx.modularime.data.*
import me.djyx.modularime.ui.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class NativeAppearanceTest {
    private fun isolated(block:(AppPrefs,KeyboardRoot)->Unit){
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val base=instrumentation.targetContext;val name="appearance-${UUID.randomUUID()}";val names=mutableSetOf<String>()
            val directory=File(base.cacheDir,name).apply {check(mkdirs())}
            val context=object:ContextWrapper(base){
                override fun getFilesDir()=directory
                override fun getSharedPreferences(key:String,mode:Int)=base.getSharedPreferences("$name-$key",mode).also {names+="$name-$key"}
            }
            val prefs=AppPrefs(context);prefs.put("animations",false)
            val feedback=Feedback(context,prefs);val root=KeyboardRoot(context,prefs,feedback){}
            try {block(prefs,root)}finally{root.dispose();feedback.close();names.forEach {base.deleteSharedPreferences(it)};check(directory.canonicalFile.parentFile==base.cacheDir.canonicalFile);directory.deleteRecursively()}
        }
    }
    private fun layout(root:KeyboardRoot,width:Int=1200){root.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(2400,View.MeasureSpec.AT_MOST));root.layout(0,0,root.measuredWidth,root.measuredHeight)}
    private fun keys(view:View):List<KeyView> = if(view is KeyView)listOf(view)else if(view is ViewGroup)(0 until view.childCount).flatMap {keys(view.getChildAt(it))}else emptyList()
    @Test fun independentCapGapsRefreshTheRealKeysWithoutMovingTheirTouchPitches()=isolated {prefs,root->
        prefs.put("texture","glass");root.keyboard(InputMode.ZH26);layout(root)
        val typing=keys(root.getChildAt(2));val q=typing.single {it.spec.action=="q"}
        val before=typing.map {listOf(it.left,it.top,it.width,it.height)};val cap=q.capBounds()
        val density=root.resources.displayMetrics.density
        assertEquals(cap.left+2*density,q.surfaceBounds().left,.01f)
        assertEquals(cap.top+2*density,q.surfaceBounds().top,.01f)
        prefs.put("keyGapHorizontalDp",8);prefs.put("keyGapVerticalDp",1);root.refreshTheme();layout(root)
        assertSame(q,keys(root.getChildAt(2)).single {it.spec.action=="q"})
        assertEquals(before,typing.map {listOf(it.left,it.top,it.width,it.height)})
        assertEquals(cap,q.capBounds())
        assertEquals(cap.left+8*density,q.surfaceBounds().left,.01f)
        assertEquals(cap.top+density,q.surfaceBounds().top,.01f)
        assertEquals(root.dp(42),root.getChildAt(1).height)
    }
    @Test fun anOldSharedGapStillSuppliesEitherUnsetAxis()=isolated {prefs,root->
        prefs.put("gapDp",6);root.keyboard(InputMode.ZH26);layout(root)
        val q=keys(root.getChildAt(2)).single {it.spec.action=="q"};val cap=q.capBounds()
        val density=root.resources.displayMetrics.density
        assertEquals(cap.left+6*density,q.surfaceBounds().left,.01f)
        assertEquals(cap.top+6*density,q.surfaceBounds().top,.01f)
        prefs.put("keyGapHorizontalDp",0);root.refreshTheme()
        assertEquals(cap.left,q.surfaceBounds().left,.01f)
        assertEquals(cap.top+6*density,q.surfaceBounds().top,.01f)
    }
    @Test fun splitPreservesEveryActionAndAnEmptyCentreTouchGap()=isolated {prefs,root->
        prefs.put("layout","split");prefs.put("splitGap",30);root.keyboard(InputMode.ZH26);layout(root)
        val typing=keys(root.getChildAt(2));assertEquals(2,typing.count {it.spec.action=="g"});assertEquals(2,typing.count {it.spec.action=="v"})
        val q=typing.single {it.spec.action=="q"};val p=typing.single {it.spec.action=="p"}
        assertTrue(q.left<p.left);assertTrue(q.width<root.width/10)
        val row=q.parent as ViewGroup
        for(i in 0 until row.childCount){val key=row.getChildAt(i);assertFalse(key.left<row.width/2&&key.right>row.width/2)}
        assertEquals(root.dp(42),root.getChildAt(1).height)
    }
    @Test fun oneHandAndFloatingLeaveTheirOutsideAreaUntouchable()=isolated {prefs,root->
        prefs.put("layout","one-handed");prefs.put("oneHandSide","left");prefs.put("oneHandWidth",60)
        root.keyboard(InputMode.EN26);layout(root)
        val body=root.getChildAt(2);assertEquals(720,body.width);assertEquals(0,body.left)
        assertFalse(root.touchRegion().contains(1100,body.top+body.height/2))
        prefs.put("layout","floating");prefs.put("floatWidth",60);prefs.put("floatX",50);prefs.put("floatY",50);root.setFloatingViewportHeight(2400)
        root.keyboard(InputMode.EN26);layout(root)
        val slot=root.getChildAt(1)
        val floatingWidth=minOf(1200,root.dp(560))*60/100
        assertEquals(2400,root.height);assertEquals(floatingWidth,slot.width);assertEquals((1200-floatingWidth)/2,slot.left);assertTrue(slot.top>0)
        assertFalse(root.touchRegion().contains(5,slot.top+slot.height/2));assertFalse(root.touchRegion().contains(600,5))
        assertTrue(root.touchRegion().contains(600,slot.top+slot.height/2));assertEquals(root.height,root.solidTop)
    }
    @Test fun hardwareCandidateLayerClampsToCaretAndDisappearsWhenCompositionEnds()=isolated {_,root->
        root.keyboard(InputMode.ZH26);root.hardwareMode=true;root.setFloatingViewportHeight(2400)
        root.hardwareAnchor(CursorAnchorInfo.Builder().setMatrix(Matrix()).setInsertionMarkerLocation(1180f,2290f,2300f,2320f,CursorAnchorInfo.FLAG_HAS_VISIBLE_REGION).build())
        root.frame(EngineFrame(raw="ni",preedit="ni",candidates=listOf(Candidate("你"))))
        layout(root);val slot=root.getChildAt(1)
        assertTrue(slot.right<=root.width);assertTrue(slot.bottom<=root.height);assertEquals(root.dp(40),slot.height)
        assertEquals(View.GONE,root.getChildAt(2).visibility);assertEquals(View.GONE,root.getChildAt(3).visibility)
        assertTrue(root.touchRegion().contains(slot.left+8,slot.top+8));assertFalse(root.touchRegion().contains(1,1))
        root.frame(EngineFrame());layout(root);assertTrue(root.touchRegion().isEmpty)
        root.setAiCandidate("建议"){};layout(root);assertFalse(root.touchRegion().isEmpty)
        root.clearAiCandidate();layout(root);assertTrue(root.touchRegion().isEmpty)
    }
    @Test fun tabletFloatingKeyboardUsesThe560DpBaseAndKeepsItsOutsideAreaTransparent()=isolated {prefs,root->
        prefs.put("layout","floating");prefs.put("floatWidth",70);prefs.put("floatX",50);prefs.put("floatY",50)
        root.setFloatingViewportHeight(2400);root.keyboard(InputMode.EN26);layout(root,2560)
        val body=root.getChildAt(2);val expected=minOf(2560,root.dp(560))*70/100
        assertEquals(expected,body.width);assertEquals((2560-expected)/2,body.left)
        assertTrue(body.width<=root.dp(392)+1)
        val y=body.top+body.height/2
        assertFalse(root.touchRegion().contains(1,y));assertFalse(root.touchRegion().contains(2559,y))
        assertTrue(root.touchRegion().contains(body.left+body.width/2,y))
        // Reuse the same real view tree across viewport changes; no extra measure pass.
        for(viewport in listOf(1200,2560)){
            layout(root,viewport)
            val rotatedWidth=minOf(viewport,root.dp(560))*70/100
            assertEquals(rotatedWidth,body.width);assertEquals((viewport-rotatedWidth)/2,body.left)
            val middle=body.top+body.height/2
            assertFalse(root.touchRegion().contains(body.left-1,middle));assertFalse(root.touchRegion().contains(body.right,middle))
            assertTrue(root.touchRegion().contains(body.left+body.width/2,middle))
            val row=keys(body).single {it.spec.action=="q"}.parent as ViewGroup
            assertEquals(rotatedWidth,row.width)
        }
    }
    @Test fun hardwareProfilesKeepIndependentGeometryAndFallbackToReportedEditorBounds()=isolated {prefs,root->
        prefs.put("hardwareCardRowHeight",48);prefs.put("hardwareCardMaxWidth",320)
        prefs.put("hardwareStripRowHeight",34);prefs.put("hardwareStripMaxWidth",460)
        prefs.put("hardwareLayout","card");root.keyboard(InputMode.ZH26);root.hardwareMode=true;root.setFloatingViewportHeight(2400)
        root.frame(EngineFrame(raw="ni",preedit="ni",candidates=listOf(Candidate("你")),candidateVersion=1))
        layout(root);val slot=root.getChildAt(1);assertEquals(root.dp(97),slot.height);assertTrue(slot.width in 1..root.dp(320))
        if(android.os.Build.VERSION.SDK_INT>=33){
            val bounds=android.view.inputmethod.EditorBoundsInfo.Builder().setEditorBounds(android.graphics.RectF(140f,500f,680f,640f)).build()
            root.hardwareAnchor(CursorAnchorInfo.Builder().setMatrix(Matrix()).setEditorBoundsInfo(bounds).build());layout(root)
            assertEquals(140,slot.left);assertEquals(640+root.dp(6),slot.top)
        }
        prefs.put("hardwareLayout","strip");root.frame(EngineFrame(raw="ni",preedit="ni",candidates=listOf(Candidate("你")),candidateVersion=2));layout(root)
        assertEquals(root.dp(34),slot.height);assertTrue(slot.width in 1..minOf(root.dp(460),1200-root.dp(16)))
        prefs.put("screenPreeditLocation","host");root.hardwareMode=false;root.frame(EngineFrame(raw="ni",preedit="ni"));layout(root)
        assertEquals(root.dp(42),slot.height);assertEquals("",root.preedit.text.toString())
    }
    @Test fun namedPalettesRoundTripWhileTemporaryPreviewAndConsentStayOutOfBackup()=isolated {prefs,root->
        val colors=JSONObject();ThemeTokens.colorSlots.forEach {colors.put(it,"#DDEEFF")};colors.put("label","#172235")
        val item=JSONObject().put("id","custom_ocean").put("name","海边").put("dark",false).put("colors",colors)
        val themes=AppearancePreferences.validateCustomThemes(JSONArray().put(item).toString())
        prefs.put("customThemes",themes);prefs.put("theme","custom_ocean");prefs.put("themeLight","custom_ocean");prefs.put("texture","glass")
        prefs.put("settingsAppearancePreview",true);prefs.put("settingsThemePreview",JSONObject(item.toString()).apply {remove("id")}.toString())
        val snapshot=PreferenceBundle.snapshot(prefs.context,setOf("settings"))
        val settings=snapshot.sections.getValue("settings");assertFalse(settings.has("settingsThemePreview"));assertFalse(settings.has("settingsAppearancePreview"))
        val out=ByteArrayOutputStream();PreferenceBundle.write(snapshot,out)
        prefs.put("theme","porcelain");prefs.put("customThemes","[]");prefs.put("aiConsent",true)
        PreferenceBundle.restore(prefs.context,PreferenceBundle.read(out.toByteArray().inputStream()),setOf("settings"))
        assertEquals("custom_ocean",prefs.text("theme"));assertEquals(themes,prefs.text("customThemes"));assertFalse(prefs.flag("aiConsent"))
        prefs.put("settingsAppearancePreview",false);root.refreshTheme();assertEquals("custom_ocean",root.theme.id)
        val duplicate=JSONArray().put(item).put(item)
        try {AppearancePreferences.validateCustomThemes(duplicate.toString());fail("duplicate palette accepted")}catch(expected:IllegalArgumentException){}
    }
    @Test fun triggerAndFlatSurviveSettingsBackupAndPreserveIndependentCapGeometry()=isolated {prefs,root->
        prefs.put("keyGapHorizontalDp",5);prefs.put("keyGapVerticalDp",3)
        for(texture in listOf("trigger","flat")){
            prefs.put("texture",texture);root.keyboard(InputMode.ZH26);layout(root)
            val typing=keys(root.keyboardContentView);val geometry=typing.map {listOf(it.left,it.top,it.width,it.height)}
            val out=ByteArrayOutputStream();PreferenceBundle.write(PreferenceBundle.snapshot(prefs.context,setOf("settings")),out)
            prefs.put("texture","jelly");prefs.put("keyGapHorizontalDp",0)
            PreferenceBundle.restore(prefs.context,PreferenceBundle.read(out.toByteArray().inputStream()),setOf("settings"))
            assertEquals(texture,prefs.texture().id);assertEquals(5,prefs.number("keyGapHorizontalDp",0))
            root.refreshTheme();layout(root);assertEquals(geometry,keys(root.keyboardContentView).map {listOf(it.left,it.top,it.width,it.height)})
        }
    }
}
