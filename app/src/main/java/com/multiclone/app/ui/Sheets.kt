package com.multiclone.app.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.nestedscroll.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.stringResource as tr
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.multiclone.app.R
import com.multiclone.app.data.Volume
import com.multiclone.app.domain.Clone
import kotlin.math.*

@Composable
fun BoxScope.Sheets(s: Screen, vm: MultiViewModel, actions: CloneActions) {
    var displayed by remember { mutableStateOf(s.panel) }
    val panel = s.panel
    if (panel != null) SideEffect { displayed = panel }
    val density = LocalDensity.current
    val exit = with(density) { 94.dp.toPx() }
    val shown = panel != null
    AnimatedVisibility(shown, enter = fadeIn(MotionPhysics.enter()), exit = fadeOut(MotionPhysics.enter())) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(.48f))
            .pointerInput(Unit) { detectTapGestures { vm.show(null) } })
    }
    AnimatedVisibility(shown, Modifier.align(Alignment.BottomCenter),
        enter = slideInVertically(MotionPhysics.enter()) { it },
        exit = slideOutVertically(MotionPhysics.enter()) { it }) {
        val content = panel ?: displayed ?: return@AnimatedVisibility
        key(content) {
            var displacement by remember { mutableFloatStateOf(0f) }
            val offset by animateFloatAsState(displacement, if (displacement == 0f) MotionPhysics.snap()
                else spring(.91f, 2600f), label = "sheetOffset")
            fun pull(delta: Float) {
                val d = displacement + delta
                displacement = when {
                    d < 0 -> MotionPhysics.rubber(d, exit * .28f)
                    d > exit * 1.4f -> exit * 1.4f + MotionPhysics.rubber(d - exit * 1.4f, exit)
                    else -> d
                }
            }
            fun finish(velocity: Float) {
                if (displacement > exit || (velocity > exit * 7 && displacement > 0)) vm.show(null)
                else displacement = 0f
            }
            val connection = remember(exit) {
                object : NestedScrollConnection {
                    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                        if (displacement <= 0f || available.y >= 0f) return Offset.Zero
                        val consumed = available.y.coerceAtLeast(-displacement)
                        pull(consumed)
                        return Offset(0f, consumed)
                    }
                    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                        if (source != NestedScrollSource.UserInput || available.y <= 0f) return Offset.Zero
                        pull(available.y)
                        return Offset(0f, available.y)
                    }
                    override suspend fun onPreFling(available: Velocity): Velocity {
                        if (displacement == 0f) return Velocity.Zero
                        finish(available.y)
                        return available
                    }
                }
            }
            Column(Modifier.widthIn(max = 600.dp).fillMaxWidth().statusBarsPadding().navigationBarsPadding()
                .imePadding().padding(start = 9.dp, end = 9.dp, top = 36.dp, bottom = 9.dp)
                .graphicsLayer { translationY = offset }.panel(28, Slate).testTag("sheet")
                .semantics { dismiss { vm.show(null); true } }) {
                Box(Modifier.fillMaxWidth().height(34.dp).draggable(rememberDraggableState { pull(it) },
                    Orientation.Vertical, onDragStopped = { finish(it) }), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(44.dp, 4.dp).background(Muted.copy(.54f), CircleShape))
                }
                Column(Modifier.nestedScroll(connection).verticalScroll(rememberScrollState())
                    .padding(start = 18.dp, end = 18.dp, bottom = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SheetContents(content, s, vm, actions)
                    Action(tr(R.string.cancel), Glyph.Close, primary = false) { vm.show(null) }
                }
            }
        }
    }
}

@Composable
private fun volume(item: Clone, vm: MultiViewModel): Volume? {
    var generation by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { generation++ }
    var result by remember(item) { mutableStateOf<Volume?>(null) }
    LaunchedEffect(item, generation) {
        result = if (item.installed) vm.volume(item) else Volume(null, null, false)
    }
    return result
}

@Composable
private fun Usage(stats: Volume?, actions: CloneActions) {
    if (stats == null) { Note(tr(R.string.calculating)); return }
    Column(Modifier.fillMaxWidth().panel(16).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        listOf(R.string.cache to stats.cache, R.string.data to stats.data).forEach { (key, bytes) ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Note(tr(key), Modifier.weight(1f))
                Tech(if (bytes == null) tr(R.string.unknown) else sizeText(bytes), Cyan, 12, lines = 2)
            }
        }
    }
    if (!stats.supported) Note(tr(R.string.no_access), color = Amber)
    if (stats.cache == null) {
        Note(tr(R.string.usage_help))
        Action(tr(R.string.usage), Glyph.Info, primary = false, onClick = actions.usage)
    }
}

@Composable
fun SheetContents(panel: Panel, s: Screen, vm: MultiViewModel, actions: CloneActions,
                  loadVolume: @Composable (Clone) -> Volume? = { volume(it, vm) }) {
    when (panel) {
        is Panel.Safety -> SafetySheet(panel.item,s,vm)
        is Panel.History -> VersionHistory(panel.item,vm)
        is Panel.Revert -> {
            Title(tr(R.string.restore_version),size = 22)
            Tech(tr(R.string.version,panel.point.version),Cyan,14)
            Note(tr(R.string.restore_warning))
            Action(tr(R.string.restore),Glyph.Refresh) {
                vm.request(Task.Upgrade(listOf(panel.item),com.multiclone.app.domain.UpdateOptions(restore = panel.point.id)))
            }
        }
        is Panel.ErasePoint -> {
            Title(tr(R.string.delete_snapshot),size = 22)
            Note(tr(R.string.delete_snapshot_info))
            Action(tr(R.string.remove),Glyph.Trash,primary = false,tint = Coral) { vm.request(Task.Drop(panel.point)) }
        }
        Panel.Batch -> {
            val todo = s.clones.filter { it.pkg in s.updates && it.installed }
            Title(tr(R.string.updates_count,todo.size),size = 22)
            Note(tr(R.string.batch_description))
            Note(tr(R.string.safety_details))
            todo.forEach { c ->
                Note(c.title,color = Frost)
                s.updates[c.pkg]?.let { Versions(it) }
            }
            Action(tr(R.string.run_all),Glyph.Refresh,enabled = todo.isNotEmpty()) {
                vm.request(Task.Upgrade(todo,com.multiclone.app.domain.UpdateOptions(expected = s.updates[todo.first().pkg])))
            }
        }
        Panel.NeedLock -> {
            Title(tr(R.string.lock_title), size = 23)
            Note(tr(R.string.lock_help))
            Action(tr(R.string.open_security), Glyph.Key) { vm.show(null); actions.security() }
        }
        is Panel.Manage -> {
            val item = panel.item
            Title(item.title, size = 23)
            Tech(item.pkg, Cyan, 12, lines = 4)
            Note(tr(R.string.info, item.parts, sizeText(item.bytes), item.number))
            Action(tr(if (item.pkg in s.updates) R.string.update_clone else R.string.edit_clone),Glyph.Image) {
                vm.safety(item)
            }
            Action(tr(R.string.history),Glyph.Archive,primary = false) { vm.show(Panel.History(item)) }
            if (item.parts > 1) Note(tr(R.string.split_hint))
            Action(tr(if (item.installed) R.string.reinstall else R.string.install), Glyph.Download) {
                vm.show(null)
                actions.install(item)
            }
            Action(tr(R.string.export, item.extension.uppercase()), Glyph.Export, primary = false) {
                vm.show(null)
                actions.export(item)
            }
            if (item.installed) {
                val stats = loadVolume(item)
                if (stats?.supported == true) {
                    Action(tr(R.string.backup), Glyph.Archive, primary = false) { vm.request(Task.Save(item)) }
                    Action(tr(R.string.clear_cache), Glyph.Refresh, primary = false) { vm.show(Panel.Clear(item)) }
                } else if (stats != null) {
                    Note(tr(R.string.no_access))
                    Action(tr(R.string.app_details), Glyph.Settings, primary = false) { vm.request(Task.Clear(item, false)) }
                }
            }
            Action(tr(if (item.installed) R.string.uninstall else R.string.delete_files),
                Glyph.Trash, primary = false, tint = Coral) { vm.show(Panel.Remove(item)) }
        }
        is Panel.Remove -> {
            val c = panel.item
            val stats = loadVolume(c)
            var save by rememberSaveable { mutableStateOf(s.prefs.autoBackup) }
            var erase by rememberSaveable { mutableStateOf(false) }
            Title(tr(R.string.delete_title), size = 23)
            Tech(c.title, Cyan, 14, lines = 3)
            if (c.installed) {
                Usage(stats, actions)
                if (stats?.supported == true) {
                    Toggle(tr(R.string.save_before), save, tr(R.string.auto_info)) { save = it }
                    if (save && (android.os.Build.VERSION.SDK_INT < 29 || s.prefs.folder != null)) {
                        Action(tr(R.string.choose_folder), Glyph.Export, primary = false, onClick = actions.folder)
                        s.prefs.folder?.let { Tech(com.multiclone.app.data.CacheStore.folderName(it), lines = 4) }
                    }
                }
                Toggle(tr(R.string.remove_local), erase, if (erase) tr(R.string.forget_msg, c.title)
                    else tr(R.string.keep_install)) { erase = it }
                Note(tr(R.string.erase_notice), color = Amber)
            } else Note(tr(R.string.forget_msg, c.title))
            Action(tr(R.string.remove), Glyph.Trash, primary = false, enabled = !c.installed || stats != null, tint = Coral) {
                vm.request(Task.Remove(c, c.installed && save && stats?.supported == true, erase))
            }
        }
        is Panel.Clear -> {
            Title(tr(R.string.clear_title), size = 23)
            Tech(panel.item.title, Cyan, 13)
            Note(tr(R.string.clear_help))
            Action(tr(R.string.clear), Glyph.Trash, primary = false, tint = Coral) { vm.request(Task.Clear(panel.item, true)) }
        }
        is Panel.DeleteBackup -> {
            Title(tr(R.string.delete_backup), size = 23)
            Note(tr(R.string.remove_backup_d, panel.backup.path.wrappablePath()))
            Action(tr(R.string.remove), Glyph.Trash, primary = false, tint = Coral) { vm.request(Task.DeleteBackup(panel.backup)) }
        }
        is Panel.Restore -> {
            val backup = panel.backup
            Title(tr(R.string.offer), size = 23)
            Tech(backup.path.wrappablePath(), Cyan, 12, lines = 8)
            Note(tr(R.string.restore_help))
            val choices = s.clones.filter { backup.matches(it) && (panel.target == null || panel.target.pkg == it.pkg) }
            if (choices.isEmpty()) Note(tr(R.string.no_target), color = Amber)
            choices.forEach { c ->
                Action(tr(R.string.restore_to, c.title), Glyph.Archive) { vm.request(Task.Restore(c, backup)) }
            }
        }
    }
}
