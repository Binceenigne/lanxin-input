package me.djyx.modularime.speech
import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.content.pm.PackageManager

class MicrophonePermissionActivity:Activity() {
    override fun onCreate(state:Bundle?){super.onCreate(state)
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED){finish();return}
        AlertDialog.Builder(this).setTitle("启用离线语音").setMessage("在语音面板中使用麦克风，由安装包内的 SenseVoice ONNX 模型在本机识别。不上传或保存录音。授权后返回键盘，再次点击语音即可开始。")
            .setPositiveButton("授权"){_,_->requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO),10)}.setNegativeButton("取消"){_,_->finish()}.setOnCancelListener {finish()}.show()
    }
    override fun onRequestPermissionsResult(code:Int,permissions:Array<out String>,grants:IntArray){super.onRequestPermissionsResult(code,permissions,grants);finish()}
}
