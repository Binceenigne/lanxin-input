package me.djyx.modularime.speech
import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.content.pm.PackageManager

class MicrophonePermissionActivity:Activity() {
    override fun onCreate(state:Bundle?){super.onCreate(state)
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED){finish();return}
        AlertDialog.Builder(this).setTitle("启用语音输入").setMessage("仅在你点击语音工具时使用麦克风。系统识别是否联网取决于已选择的识别服务；本应用不保存录音。授权后返回键盘再次点击语音。")
            .setPositiveButton("授权"){_,_->requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO),10)}.setNegativeButton("取消"){_,_->finish()}.setOnCancelListener {finish()}.show()
    }
    override fun onRequestPermissionsResult(code:Int,permissions:Array<out String>,grants:IntArray){super.onRequestPermissionsResult(code,permissions,grants);finish()}
}
