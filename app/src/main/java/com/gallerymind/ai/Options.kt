package com.gallerymind.ai

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import coil.imageLoader
import coil.request.ImageRequest
import com.gallerymind.ai.data.entity.MediaItemEntity
import com.gallerymind.ai.ui.components.GalleryMindLogo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal fun options(context: Context) = context.getSharedPreferences("local_options", Context.MODE_PRIVATE)

internal fun thumbnail(context: Context, uri: String) = ImageRequest.Builder(context)
    .data(Uri.parse(uri)).size(360).scale(coil.size.Scale.FILL).crossfade(false).build()

@Composable
internal fun WarmThumbnails(media: List<MediaItemEntity>) {
    val context = LocalContext.current.applicationContext
    val recent = remember(media) { media.take(16).map { it.contentUri } }
    LaunchedEffect(recent) {
        if (options(context).getBoolean("warm", true)) {
            withContext(Dispatchers.IO) {
                for (uri in recent) {
                    if (!options(context).getBoolean("warm", true)) break
                    context.imageLoader.execute(thumbnail(context, uri))
                }
            }
        }
    }
}

@Composable
internal fun Panel(content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(Modifier.safeDrawingPadding().imePadding(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 680.dp).fillMaxSize().padding(horizontal = 18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
        }
    }
}

@Composable
internal fun Heading(name: String, back: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = back) { Text("Back") }
        Text(name, style = MaterialTheme.typography.titleLarge)
    }
}

@Composable
@Suppress("DEPRECATION")
internal fun LockScreen(launch: (Intent) -> Unit) {
    val context = LocalContext.current
    Panel {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally) {
            GalleryMindLogo()
            Text("GalleryMind is locked", style = MaterialTheme.typography.headlineSmall)
            var error by remember { mutableStateOf(false) }
            Button(onClick = {
                val intent = context.getSystemService(KeyguardManager::class.java)
                    ?.createConfirmDeviceCredentialIntent("GalleryMind AI", "Unlock your gallery")
                if (intent == null) error = true else launch(intent)
            }) { Text("Unlock with screen lock") }
            if (error) {
                Text("Set a PIN, password or pattern in Android settings, then try again.")
                TextButton(onClick = { context.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS)) }) {
                    Text("Security settings")
                }
            }
        }
    }
}

@Composable
private fun Option(title: String, detail: String, enabled: Boolean, change: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(detail, style = MaterialTheme.typography.bodyMedium)
        }
        Switch(checked = enabled, onCheckedChange = change)
    }
}

@Composable
internal fun OptionsScreen(back: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { options(context) }
    var lock by remember { mutableStateOf(prefs.getBoolean("lock", false)) }
    var warm by remember { mutableStateOf(prefs.getBoolean("warm", true)) }
    var alerts by remember { mutableStateOf(prefs.getBoolean("scanAlerts", false)) }
    var message by remember { mutableStateOf("") }
    fun setAlerts(value: Boolean) {
        alerts = value
        prefs.edit().putBoolean("scanAlerts", value).apply()
        message = if (value) "" else "Scan notifications are off."
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { setAlerts(it) }
    Panel {
        Heading("App preferences", back)
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Option("Lock GalleryMind", "Require your Android screen lock after leaving the app.", lock) {
                if (it && context.getSystemService(KeyguardManager::class.java)?.isDeviceSecure != true) {
                    message = "First set a screen lock in Android settings."
                } else {
                    lock = it
                    prefs.edit().putBoolean("lock", it).apply()
                    (context as? android.app.Activity)?.window?.let { window ->
                        val flag = android.view.WindowManager.LayoutParams.FLAG_SECURE
                        if (lock) window.addFlags(flag) else window.clearFlags(flag)
                    }
                    message = ""
                }
            }
            Option("Preload recent photos", "Keep up to 16 recent thumbnails ready in memory at startup.", warm) {
                warm = it
                prefs.edit().putBoolean("warm", it).apply()
            }
            Option("Scan notifications", "Get a private alert after individual scans. Batch scans stay quiet.", alerts) {
                when {
                    !it -> setAlerts(false)
                    NotificationManagerCompat.from(context).areNotificationsEnabled() -> setAlerts(true)
                    Build.VERSION.SDK_INT >= 33 -> permission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                    else -> message = "Allow notifications in Android settings first."
                }
            }
            OutlinedButton(onClick = {
                context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
            }) { Text("Android notification settings") }
            OutlinedButton(onClick = {
                context.imageLoader.memoryCache?.clear()
                message = "Thumbnail memory cleared. Your photos and scans are unchanged."
            }) { Text("Clear thumbnail memory") }
            Text(message)
        }
    }
}
