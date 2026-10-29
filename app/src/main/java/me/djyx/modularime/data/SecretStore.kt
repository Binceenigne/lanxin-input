package me.djyx.modularime.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import java.io.InputStream
import java.io.OutputStream
import java.io.DataInputStream
import java.io.FilterOutputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.nio.charset.CodingErrorAction
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream

/** No fallback to plaintext if the keystore is unavailable. Backup is disabled in the manifest. */
class SecretStore(context:Context) {
    private val prefs=context.getSharedPreferences("encrypted",Context.MODE_PRIVATE)
    private val alias="modular-ime-v1"
    private companion object { val keyLock=Any();val fileMagic=byteArrayOf(0x42,0x48,0x45,0x32) }
    private fun key():SecretKey = synchronized(keyLock) {
        val store=KeyStore.getInstance("AndroidKeyStore").apply {load(null)}
        (store.getKey(alias,null) as? SecretKey)?.let {return@synchronized it}
        KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    @Synchronized fun put(name:String, text:String) {
        if(text.isEmpty()){prefs.edit().remove(name).apply();return}
        val cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,key())
        val bytes=cipher.doFinal(text.toByteArray(Charsets.UTF_8))
        val encoded=Base64.encodeToString(cipher.iv,Base64.NO_WRAP)+":"+Base64.encodeToString(bytes,Base64.NO_WRAP)
        check(prefs.edit().putString(name,encoded).commit()){"Encrypted preferences could not be saved"}
    }
    @Synchronized fun get(name:String):String {
        val text=prefs.getString(name,null)?:return ""
        val parts=text.split(':',limit=2);check(parts.size==2)
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,Base64.decode(parts[0],Base64.NO_WRAP)))
        return cipher.doFinal(Base64.decode(parts[1],Base64.NO_WRAP)).toString(Charsets.UTF_8)
    }
    fun remove(name:String){prefs.edit().remove(name).apply()}
    /** File payloads use the same Keystore key, independent nonces and a purpose-bound tag. */
    internal fun writeFile(output:OutputStream,text:String,purpose:String){
        val cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,key());cipher.updateAAD(purpose.toByteArray(Charsets.UTF_8))
        check(cipher.iv.size==12);output.write(fileMagic);output.write(cipher.iv)
        // AtomicFile owns the underlying stream and must fsync it after the authentication tag.
        val retained=object:FilterOutputStream(output){
            override fun write(bytes:ByteArray,offset:Int,length:Int){output.write(bytes,offset,length)}
            override fun write(bytes:ByteArray){output.write(bytes)}
            override fun close(){flush()}
        }
        val encoder=Charsets.UTF_8.newEncoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
        OutputStreamWriter(CipherOutputStream(retained,cipher),encoder).use {it.write(text)}
    }
    internal fun readFile(input:InputStream,purpose:String):String {
        val data=DataInputStream(input);val magic=ByteArray(fileMagic.size);data.readFully(magic);require(magic.contentEquals(fileMagic)){"Invalid encrypted file"}
        val iv=ByteArray(12);data.readFully(iv)
        val cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,iv));cipher.updateAAD(purpose.toByteArray(Charsets.UTF_8))
        val decoder=Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
        return InputStreamReader(CipherInputStream(data,cipher),decoder).use {it.readText()}
    }
}
