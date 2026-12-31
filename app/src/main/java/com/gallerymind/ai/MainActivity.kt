package com.gallerymind.ai

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gallerymind.ai.core.notifications.NotificationHelper
import com.gallerymind.ai.ui.GalleryMindViewModel
import com.gallerymind.ai.ui.navigation.GalleryMindAppRoot
import com.gallerymind.ai.ui.theme.GalleryMindTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private val viewModel: GalleryMindViewModel by viewModels()
    private var deepLinkRoute by mutableStateOf<String?>(null)
    private var deepLinkTargetId by mutableLongStateOf(-1L)

    private var locked by mutableStateOf(true)
    private var pendingIntent: Intent? = null
    private val unlock = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == RESULT_OK) {
            locked = false
            handleIntent(pendingIntent)
            pendingIntent = null
        }
    }

    override fun onStop() {
        if (!isChangingConfigurations && options(this).getBoolean("lock", false)) locked = true
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        locked = options(this).getBoolean("lock", false)
        if (locked) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        if (savedInstanceState == null) {
            if (locked) pendingIntent = intent else handleIntent(intent)
        } else if (locked) pendingIntent = intent

        setContent {
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            GalleryMindTheme(themeMode = settings.themeMode) {
                val ready by viewModel.ready.collectAsStateWithLifecycle()
                val holder = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
                if (locked) {
                    LockScreen { unlock.launch(it) }
                } else if (ready) holder.SaveableStateProvider("gallery") {
                GalleryMindAppRoot(
                    viewModel = viewModel,
                    initialDeepLinkRoute = deepLinkRoute,
                    initialDeepLinkId = deepLinkTargetId,
                    onDeepLinkHandled = {
                        deepLinkRoute = null
                        deepLinkTargetId = -1L
                    }
                )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (locked) pendingIntent = intent else handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        // Handle Android Sharesheet image -> AI Scan
        if (intent.action == Intent.ACTION_SEND && intent.type?.startsWith("image/") == true) {
            val uri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(Intent.EXTRA_STREAM)
            }
            if (uri != null) {
                viewModel.handleIncomingShareIntent(uri)
            }
        }
        // Handle Notification deep links
        val route = intent.getStringExtra(NotificationHelper.EXTRA_NAV_ROUTE)
        if (!route.isNullOrBlank()) {
            deepLinkRoute = route
            deepLinkTargetId = intent.getLongExtra(NotificationHelper.EXTRA_TARGET_ID, -1L)
        }
    }
}
