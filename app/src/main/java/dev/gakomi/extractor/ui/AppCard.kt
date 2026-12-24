package dev.gakomi.extractor.ui

import android.text.format.Formatter
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import dev.gakomi.extractor.R
import dev.gakomi.extractor.data.InstalledApp
import kotlinx.coroutines.*

@Composable
private fun AppIcon(app: InstalledApp, large: Boolean = false) {
    val pm = LocalContext.current.packageManager
    val image by produceState<ImageBitmap?>(null, app.id, app.updated) {
        value = withContext(Dispatchers.IO) {
            try {
                pm.getApplicationIcon(app.id).toBitmap(160, 160).asImageBitmap()
            } catch (_: android.content.pm.PackageManager.NameNotFoundException) {
                pm.defaultActivityIcon.toBitmap(160, 160).asImageBitmap()
            } catch (e: RuntimeException) {
                if (e is CancellationException) throw e
                // Third-party drawable resources can disappear on package replacement.
                pm.defaultActivityIcon.toBitmap(160, 160).asImageBitmap()
            }
        }
    }
    val modifier = Modifier.size(if (large) 64.dp else 46.dp)
    image?.let { Image(it, null, modifier) } ?: Spacer(modifier.background(MaterialTheme.colorScheme.surfaceContainer, CircleShape))
}

@Composable
fun AppCard(app: InstalledApp, selecting: Boolean, checked: Boolean, open: () -> Unit, toggle: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    Surface(
        shape = MaterialTheme.shapes.large,
        color = if (checked) colors.secondaryContainer else colors.surfaceContainerLow
    ) {
        Row(
            Modifier.fillMaxWidth().combinedClickable(
                onClick = if (selecting) toggle else open, onLongClick = toggle, onLongClickLabel = "Select app"
            ).padding(start = 14.dp, end = 8.dp, top = 14.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AppIcon(app)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(app.name, style = type.titleMedium, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(app.id, style = type.bodySmall, color = colors.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (app.split) "Split APK" else "APK",
                        Modifier.background(colors.surfaceContainer, CircleShape).padding(horizontal = 8.dp, vertical = 2.dp),
                        style = type.labelSmall, color = colors.primary)
                    Spacer(Modifier.width(6.dp))
                    Text(app.versionText, style = type.labelSmall, color = colors.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (selecting) Checkbox(checked, { toggle() })
            else FilledTonalButton(onClick = open, contentPadding = PaddingValues(horizontal = 12.dp)) {
                Text("Extract")
            }
        }
    }
}

@Composable
fun Detail(app: InstalledApp, export: () -> Unit, share: () -> Unit) {
    val context = LocalContext.current
    val size by produceState<String>("Checking size…", app) {
        value = withContext(Dispatchers.IO) {
            app.size()?.let { Formatter.formatFileSize(context, it) } ?: "Size unavailable"
        }
    }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        AppIcon(app, true)
        Text(app.name, style = MaterialTheme.typography.headlineSmall)
        Text(app.id, style = MaterialTheme.typography.bodyMedium)
        Text("${app.versionText}  •  ${app.type}  •  $size", style = MaterialTheme.typography.labelLarge)
        if (app.split) Text(
            "Split APK backup • ${app.components.size} files\nThe ZIP contains the base APK and installed splits. They must be installed together on a compatible device. The ZIP itself cannot be installed.",
            Modifier.background(MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.shapes.medium).padding(16.dp),
            style = MaterialTheme.typography.bodyMedium
        )
        Button(export, Modifier.fillMaxWidth()) {
            Icon(painterResource(R.drawable.download), null)
            Spacer(Modifier.width(8.dp))
            Text(if (app.split) "Export ZIP backup" else "Export APK")
        }
        OutlinedButton(share, Modifier.fillMaxWidth()) {
            Text(if (app.split) "Share ZIP backup" else "Share APK")
        }
    }
}
