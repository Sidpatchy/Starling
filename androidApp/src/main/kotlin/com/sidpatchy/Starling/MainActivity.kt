package com.sidpatchy.Starling

import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Bundle
import android.view.Display
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.view.WindowCompat

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val app = application as StarlingApplication
        val chat = app.chat
        val identityManager = ReticulumIdentityManager(
            store = app.node.identityStore,
            files = AndroidIdentityFiles(this),
            nodeController = app.controller,
            onIdentityChanged = { chat.updateManagedIdentity(it?.hash) },
        )
        setContent {
            StarlingApp(
                repository = chat,
                nodeController = app.controller,
                liveChatRepository = chat,
                identityManager = identityManager,
            )
        }
    }

    override fun onResume() {
        super.onResume()
        val highestSupportedRate = getSystemService(DisplayManager::class.java)
            .getDisplay(Display.DEFAULT_DISPLAY)
            ?.supportedModes
            ?.maxOfOrNull { it.refreshRate }
        if (highestSupportedRate != null && highestSupportedRate > 60f) {
            window.attributes = window.attributes.apply {
                preferredRefreshRate = highestSupportedRate
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                window.decorView.setRequestedFrameRate(highestSupportedRate)
            }
        }
    }
}
