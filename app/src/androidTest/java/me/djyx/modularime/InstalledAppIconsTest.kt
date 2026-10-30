package me.djyx.modularime

import android.graphics.BitmapFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.djyx.modularime.settings.InstalledAppIcons
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class InstalledAppIconsTest {
    @Test fun onlyListedLocalAppsHaveSmallIconsAndRefreshRevokesOldPaths(){
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val icons=InstalledAppIcons(context)
        try {
            assertNull(icons.read(context.packageName));assertNull(icons.read("../files/preferences.xml"))
            val old=icons.replace(mapOf(context.packageName to context.applicationInfo)).getValue(context.packageName).substringAfterLast('/')
            val png=icons.read(old)?:error("The installed test application must have its real icon")
            val image=BitmapFactory.decodeByteArray(png,0,png.size)
            assertEquals(72,image.width);assertEquals(72,image.height);image.recycle()
            assertArrayEquals(png,icons.read(old));assertNull(icons.read("0".repeat(64)+".png"))
            val next=icons.replace(mapOf(context.packageName to context.applicationInfo)).getValue(context.packageName).substringAfterLast('/')
            assertNotEquals(old,next);assertNull(icons.read(old));assertNotNull(icons.read(next))
            icons.clear();assertNull(icons.read(next))
        }finally {icons.clear()}
    }
}
