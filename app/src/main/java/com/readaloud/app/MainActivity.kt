package com.readaloud.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.readaloud.app.ui.AppNavHost
import com.readaloud.app.ui.theme.ReadAloudTheme
import com.readaloud.app.util.UriUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    private val container: AppContainer get() = (application as ReadAloudApplication).container
    private val openedBookId = MutableStateFlow<String?>(null)
    /** 点击朗读通知时递增，让导航直接回到正在朗读的章节与段落。 */
    private val openPlaybackTick = MutableStateFlow(0)

    private val requestNotifications = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* 拒绝后仍可朗读，只是通知栏不显示前台服务 */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleOpenIntent(intent)
        handlePlaybackIntent(intent)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        setContent {
            ReadAloudTheme {
                AppNavHost(container, openedBookId, openPlaybackTick)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleOpenIntent(intent)
        handlePlaybackIntent(intent)
    }

    private fun handlePlaybackIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_OPEN_PLAYBACK, false) == true) {
            openPlaybackTick.value++
        }
    }

    private fun handleOpenIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_VIEW) return
        val uri = intent.data ?: return
        val context = this
        lifecycleScope.launch {
            val name = UriUtils.displayName(context, uri) ?: "book.txt"
            val bytes = withContext(Dispatchers.IO) { UriUtils.readBytes(context, uri) }
            if (bytes == null) {
                Toast.makeText(context, "读取文件失败", Toast.LENGTH_SHORT).show()
                return@launch
            }
            try {
                val bookId = withContext(Dispatchers.IO) {
                    container.libraryRepository.importBook(name, bytes)
                }
                openedBookId.value = bookId
            } catch (e: Exception) {
                Toast.makeText(
                    context,
                    "打开文件失败：${e.message ?: "未知错误"}",
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    companion object {
        const val EXTRA_OPEN_PLAYBACK = "open_playback"
    }
}
