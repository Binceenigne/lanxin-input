package me.djyx.modularime.settings

import android.content.Context
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.LruCache
import java.io.ByteArrayOutputStream
import java.security.MessageDigest

/** Only launcher apps supplied by PackageManager are drawable. No package/path comes from JS. */
class InstalledAppIcons(private val context:Context) {
    @Volatile private var entries:Map<String,ApplicationInfo> = emptyMap()
    private var revision=0L
    private val cache=object:LruCache<String,ByteArray>(2*1024*1024){override fun sizeOf(key:String,value:ByteArray)=value.size}
    @Synchronized fun replace(apps:Map<String,ApplicationInfo>):Map<String,String> {
        revision++;cache.evictAll()
        val names=apps.keys.associateWith {pkg->
            MessageDigest.getInstance("SHA-256").digest("$revision:$pkg".toByteArray()).joinToString(""){"%02x".format(it)}+".png"
        }
        entries=apps.mapKeys {(pkg,_)->names.getValue(pkg)}
        return names.mapValues {"https://appassets.androidplatform.net/app-icons/${it.value}"}
    }
    fun read(name:String):ByteArray? {
        if(!name.matches(Regex("[0-9a-f]{64}\\.png")))return null
        val info=entries[name]?:return null
        cache.get(name)?.let {return it}
        return runCatching {
            val drawable=context.packageManager.getApplicationIcon(info)
            val bitmap=Bitmap.createBitmap(72,72,Bitmap.Config.ARGB_8888)
            val bytes=try {drawable.setBounds(0,0,72,72);drawable.draw(Canvas(bitmap));ByteArrayOutputStream().use {out->check(bitmap.compress(Bitmap.CompressFormat.PNG,100,out));out.toByteArray()}}finally {bitmap.recycle()}
            if(entries[name]===info)cache.put(name,bytes)
            bytes
        }.getOrNull()
    }
    fun clear(){entries=emptyMap();cache.evictAll()}
}
