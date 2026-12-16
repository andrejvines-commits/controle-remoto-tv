package br.com.controleremototv

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import android.view.KeyCharacterMap
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.core.content.FileProvider
import br.com.controleremototv.remote.RemoteCommand
import br.com.controleremototv.remote.RemoteCommandType
import br.com.controleremototv.remote.RemoteReceiver
import br.com.controleremototv.remote.RemoteViewModel
import br.com.controleremototv.update.UpdateManager

class MainActivity : ComponentActivity() {
    private val viewModel: RemoteViewModel by viewModels()
    private lateinit var updateManager: UpdateManager
    private var receiver: RemoteReceiver? = null
    private var waitingForInstallPermission = false
    private var tvModeState = mutableStateOf(false)
    private val bluetoothPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}

    private val downloadReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val prefs = getSharedPreferences("updates", MODE_PRIVATE)
            val downloadId = prefs.getLong("pending_download", -1L)
            val receivedId = intent?.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L)
            if (downloadId != receivedId) return
            val manager = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
            manager.query(DownloadManager.Query().setFilterById(downloadId)).use { cursor ->
                if (!cursor.moveToFirst()) return
                val status = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                if (status == DownloadManager.STATUS_SUCCESSFUL) {
                    val path = prefs.getString("pending_apk", "") ?: ""
                    startDownloadedApkInstaller(path)
                } else {
                    Toast.makeText(this@MainActivity, "Falha ao baixar a atualização.", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        updateManager = UpdateManager(this)

        val isTv = packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK) ||
            android.os.Build.MANUFACTURER.contains("tcl", ignoreCase = true) ||
            android.os.Build.MODEL.contains("P7I", ignoreCase = true)
        tvModeState.value = isTv
        if (isTv) {
            receiver = RemoteReceiver(this, ::executeRemoteCommand)
            receiver?.start()
        } else {
            viewModel.reconnect()
        }

        registerReceiver(downloadReceiver, IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE))
        setContent {
            RemoteTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    if (tvModeState.value) TvReceiverScreen(receiver!!)
                    else ControllerScreen(viewModel, updateManager, {
                        if (android.os.Build.VERSION.SDK_INT >= 31) {
                            bluetoothPermissionLauncher.launch(
                                arrayOf(
                                    android.Manifest.permission.BLUETOOTH_CONNECT,
                                    android.Manifest.permission.BLUETOOTH_SCAN,
                                ),
                            )
                        }
                    }, ::activateTvMode)
                }
            }
        }
    }

    override fun onDestroy() {
        receiver?.stop()
        runCatching { unregisterReceiver(downloadReceiver) }
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        updateManager.pendingUpdate()?.let { update ->
            if (packageManager.canRequestPackageInstalls()) {
                updateManager.clearPendingUpdate()
                updateManager.downloadAndInstall(update)
            }
        }
        if (waitingForInstallPermission && packageManager.canRequestPackageInstalls()) {
            waitingForInstallPermission = false
            val prefs = getSharedPreferences("updates", MODE_PRIVATE)
            val path = prefs.getString("pending_apk", "") ?: ""
            if (path.isNotBlank()) startDownloadedApkInstaller(path)
        }
    }

    private fun startDownloadedApkInstaller(path: String) {
        val apk = java.io.File(path)
        if (!apk.exists()) {
            Toast.makeText(this, "O arquivo da atualização não foi encontrado.", Toast.LENGTH_LONG).show()
            return
        }
        if (!packageManager.canRequestPackageInstalls()) {
            waitingForInstallPermission = true
            Toast.makeText(this, "Autorize a instalação desta aplicação.", Toast.LENGTH_LONG).show()
            startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                    data = android.net.Uri.parse("package:$packageName")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                },
            )
            return
        }
        val uri = FileProvider.getUriForFile(this, "$packageName.files", apk)
        startActivity(
            Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            },
        )
    }

    private fun activateTvMode() {
        if (receiver == null) {
            receiver = RemoteReceiver(this, ::executeRemoteCommand)
        }
        receiver?.start()
        tvModeState.value = true
    }

    private fun executeRemoteCommand(command: RemoteCommand) {
        runOnUiThread {
            val code = when (command.type) {
                RemoteCommandType.UP -> KeyEvent.KEYCODE_DPAD_UP
                RemoteCommandType.DOWN -> KeyEvent.KEYCODE_DPAD_DOWN
                RemoteCommandType.LEFT -> KeyEvent.KEYCODE_DPAD_LEFT
                RemoteCommandType.RIGHT -> KeyEvent.KEYCODE_DPAD_RIGHT
                RemoteCommandType.CENTER -> KeyEvent.KEYCODE_DPAD_CENTER
                RemoteCommandType.BACK -> KeyEvent.KEYCODE_BACK
                RemoteCommandType.HOME -> KeyEvent.KEYCODE_HOME
                RemoteCommandType.MENU -> KeyEvent.KEYCODE_MENU
                RemoteCommandType.KEY_BACKSPACE -> KeyEvent.KEYCODE_DEL
                RemoteCommandType.KEY_ENTER -> KeyEvent.KEYCODE_ENTER
                else -> null
            }
            code?.let {
                window.decorView.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, it))
                window.decorView.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, it))
            }
            when (command.type) {
                RemoteCommandType.PLAY_PAUSE -> sendMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
                RemoteCommandType.REWIND -> sendMediaKey(KeyEvent.KEYCODE_MEDIA_REWIND)
                RemoteCommandType.FAST_FORWARD -> sendMediaKey(KeyEvent.KEYCODE_MEDIA_FAST_FORWARD)
                RemoteCommandType.NEXT -> sendMediaKey(KeyEvent.KEYCODE_MEDIA_NEXT)
                RemoteCommandType.PREVIOUS -> sendMediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
                RemoteCommandType.VOLUME_UP -> adjustVolume(AudioManager.ADJUST_RAISE)
                RemoteCommandType.VOLUME_DOWN -> adjustVolume(AudioManager.ADJUST_LOWER)
                RemoteCommandType.MUTE -> adjustVolume(AudioManager.ADJUST_TOGGLE_MUTE)
                RemoteCommandType.TEXT -> command.text?.let(::dispatchText)
                else -> Unit
            }
        }
    }

    private fun sendMediaKey(keyCode: Int) {
        val intent = Intent(Intent.ACTION_MEDIA_BUTTON).apply {
            putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        }
        sendBroadcast(intent)
    }

    private fun dispatchText(text: String) {
        val events = KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD).getEvents(text.toCharArray()) ?: return
        events.forEach { window.decorView.dispatchKeyEvent(it) }
    }

    private fun adjustVolume(direction: Int) {
        val audio = getSystemService(AUDIO_SERVICE) as AudioManager
        audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, 0)
    }
}
