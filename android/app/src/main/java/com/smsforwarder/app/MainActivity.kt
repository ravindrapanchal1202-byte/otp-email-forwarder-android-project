package com.smsforwarder.app

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.smsforwarder.app.permissions.PermissionManager
import com.smsforwarder.app.ui.MainScreen
import com.smsforwarder.app.ui.MainViewModel
import com.smsforwarder.app.ui.theme.SmsForwarderTheme

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    private val multiplePermissionsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        viewModel.onPermissionsResult(this, results)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        // Prevent screenshots, screen recording, and Android Recents thumbnail capture
        window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE
        )

        viewModel.refreshPermissions(this)

        setContent {
            SmsForwarderTheme {
                MainScreen(
                    viewModel = viewModel,
                    onRequestPermissions = { permissions ->
                        requestRuntimePermissions(permissions)
                    },
                    onOpenAppSettings = {
                        PermissionManager.openAppSettings(this)
                    }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Re-evaluate all permissions whenever the user returns from Android App Settings
        viewModel.refreshPermissions(this)
        viewModel.refreshStatus()
    }

    private fun requestRuntimePermissions(permissions: Array<String>) {
        if (permissions.isEmpty()) {
            viewModel.refreshPermissions(this)
            return
        }
        viewModel.recordPermissionsRequested(permissions.toList())
        multiplePermissionsLauncher.launch(permissions)
    }
}
