package com.wxjxpp.neiro

import android.os.Bundle
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.wxjxpp.neiro.app.AppViewModel
import com.wxjxpp.neiro.app.MusicPlayerApp
import com.wxjxpp.neiro.app.MusicPlayerApplication
import com.wxjxpp.neiro.ui.theme.MusicPlayerTheme
import kotlinx.coroutines.launch
class MainActivity : ComponentActivity() {
    /** 通知权限：Android 13+ 动态请求（媒体通知与下载通知都需要）。 */
    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestNotificationPermissionIfNeeded()
        val container = (application as MusicPlayerApplication).container
        // 隐藏状态栏（全屏沉浸）：跟随设置实时生效，下滑可临时唤出
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                container.appSettings.observeHideStatusBar().collect { hide ->
                    val controller = WindowCompat.getInsetsController(window, window.decorView)
                    controller.systemBarsBehavior =
                        WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    if (hide) {
                        controller.hide(WindowInsetsCompat.Type.statusBars())
                    } else {
                        controller.show(WindowInsetsCompat.Type.statusBars())
                    }
                }
            }
        }
        setContent {
            // 全局字体设置：从 ViewModel 状态实时读取，切换立即生效
            val viewModel: AppViewModel = viewModel(factory = AppViewModel.factory(container))
            val uiState by viewModel.uiState.collectAsState()
            MusicPlayerTheme(
                fontScale = uiState.appFontScale,
                fontFamilyId = uiState.appFontFamily,
            ) {
                MusicPlayerApp(container = container)
            }
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}