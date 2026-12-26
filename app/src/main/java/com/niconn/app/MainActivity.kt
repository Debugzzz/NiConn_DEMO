package com.niconn.app

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.niconn.discovery.NsdCameraDiscovery
import com.niconn.protocol.PtpIpSession
import java.util.Locale
import com.niconn.service.AppSettingsStore
import com.niconn.service.CameraService
import com.niconn.service.ClientIdentityStore
import com.niconn.service.SavedCameraStore
import com.niconn.service.ThemeMode

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 语言切换（AppCompatDelegate）会重建 Activity；同步镜像给非组合层文案
        AppLanguage.refresh(Locale.getDefault().language)
        val cameraService = CameraService(
            discovery = NsdCameraDiscovery(this),
            sessionFactory = { PtpIpSession() },
            identity = ClientIdentityStore(this).getOrCreate(),
        )
        val settings = AppSettingsStore(this)
        val savedCameraStore = SavedCameraStore(this)
        setContent {
            val themeMode by settings.themeMode.collectAsState()
            val darkTheme = when (themeMode) {
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
            }
            GraphiteTheme(dark = darkTheme) {
                MainScreen(
                    viewModel = ConnectionViewModel(cameraService, savedCameraStore),
                    settings = settings,
                )
            }
        }
    }
}
