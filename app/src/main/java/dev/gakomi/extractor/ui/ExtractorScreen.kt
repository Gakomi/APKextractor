package dev.gakomi.extractor.ui

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.gakomi.extractor.*
import dev.gakomi.extractor.R
import dev.gakomi.extractor.export.explain
import dev.gakomi.extractor.export.filename

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExtractorScreen(vm: ExtractorViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val selecting = state.selection.isNotEmpty()
    val visible = remember(state.apps, state.system, state.query) {
        val query = state.query.trim()
        state.apps.filter { (state.system || !it.system) &&
            (it.name.contains(query, true) || it.id.contains(query, true)) }
    }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val uri = it.data?.data.takeIf { _ -> it.resultCode == Activity.RESULT_OK }
        if (it.resultCode == Activity.RESULT_OK && uri == null)
            vm.report("Invalid destination", "Choose another document provider.")
        vm.picked(uri, false)
    }
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) {
        vm.picked(it, true)
    }
    fun launchPicker(block: () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            vm.picked(null, false)
            vm.report("Cannot open file picker", e.explain())
        }
    }
    BackHandler(selecting && state.detail == null) { vm.clear() }
    LaunchedEffect(state.share) {
        state.share?.let {
            vm.dismiss()
            try {
                val send = Intent(Intent.ACTION_SEND).setType(it.mime)
                    .putExtra(Intent.EXTRA_STREAM, it.uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                context.startActivity(Intent.createChooser(send, "Share verified export"))
            } catch (e: Exception) {
                vm.report("Cannot share file", e.explain())
            }
        }
    }
    val grid = rememberLazyGridState()
    LaunchedEffect(state.query, state.system) { grid.scrollToItem(0) }
    Scaffold(
        modifier = Modifier.imePadding(),
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            TopAppBar(
                title = { Text("APK Extractor") },
                navigationIcon = {
                    Image(painterResource(R.drawable.ic_app), null,
                        Modifier.padding(start = 16.dp, end = 8.dp).size(32.dp))
                },
                actions = {
                    IconButton(onClick = vm::refresh, enabled = !state.loading) {
                        Icon(painterResource(R.drawable.refresh), "Refresh apps")
                    }
                }
            )
        },
        bottomBar = {
            AnimatedVisibility(selecting) {
                BottomAppBar {
                    TextButton(vm::clear) { Text("Clear") }
                    Spacer(Modifier.weight(1f))
                    Button(onClick = {
                        vm.prepare(null)
                        launchPicker { folder.launch(null) }
                    }) { Text("Export ${state.selection.size} to folder") }
                }
            }
        }
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().padding(horizontal = 16.dp)) {
            TextField(
                state.query, vm::search, Modifier.fillMaxWidth(), singleLine = true,
                placeholder = { Text("Search apps or packages") }, shape = CircleShape,
                leadingIcon = { Icon(painterResource(R.drawable.search), null) },
                trailingIcon = if (state.query.isEmpty()) null else {
                    { TextButton({ vm.search("") }) { Text("Clear") } }
                },
                colors = TextFieldDefaults.colors(
                    focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                    unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent
                )
            )
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("${visible.size} apps", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.weight(1f))
                Text("Show system", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.width(10.dp))
                Switch(state.system, { vm.toggleSystem() }, enabled = !selecting)
            }
            if (!state.loading && visible.isNotEmpty()) {
                Text(if (selecting) "${state.selection.size} selected • Split apps export as ZIP backups"
                    else "Hold an app to select multiple",
                    Modifier.padding(bottom = 12.dp), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                LazyVerticalGrid(GridCells.Adaptive(360.dp), state = grid,
                    contentPadding = PaddingValues(bottom = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(visible, key = { it.id }) { app ->
                        Box(Modifier.animateItem()) {
                            AppCard(app, selecting, app.id in state.selection,
                                { vm.detail(app) }, { vm.select(app.id) })
                        }
                    }
                }
            } else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (state.loading) CircularProgressIndicator()
                else Text(if (state.query.isNotBlank()) "No matches. Try another name or package."
                    else "No apps visible. Check profile restrictions or refresh.")
            }
        }
    }
    state.detail?.let { app ->
        ModalBottomSheet(onDismissRequest = { vm.detail(null) },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Detail(app, export = {
                vm.prepare(app)
                launchPicker {
                    create.launch(Intent(Intent.ACTION_CREATE_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE).setType(app.mime)
                        .putExtra(Intent.EXTRA_TITLE, app.filename()))
                }
            }, share = { vm.share(app) })
        }
    }
    state.task?.let { task ->
        AlertDialog(onDismissRequest = {}, title = { Text(task.name) }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("App ${task.item} of ${task.count} • ${task.progress.stage}")
                LinearProgressIndicator(progress = { task.progress.fraction }, modifier = Modifier.fillMaxWidth())
                Text("${(task.progress.fraction * 100).toInt()}%")
            }
        }, confirmButton = { TextButton(vm::cancel) { Text("Cancel") } })
    }
    state.notice?.let {
        AlertDialog(onDismissRequest = vm::dismiss, title = { Text(it.title) },
            text = { Text(it.body, Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = { TextButton(vm::dismiss) { Text("Done") } })
    }
}
