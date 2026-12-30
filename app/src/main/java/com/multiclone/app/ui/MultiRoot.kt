package com.multiclone.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource as tr
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.multiclone.app.R
import kotlinx.coroutines.launch

@Composable
fun MultiRoot(vm: MultiViewModel, actions: CloneActions, alerts: SnackbarHostState) {
    val s by vm.screen.collectAsStateWithLifecycle()
    MultiTheme(s.prefs) { WorkspaceRoot(s, vm, actions, alerts) }
}

@Composable
fun WorkspaceRoot(s: Screen, vm: MultiViewModel, actions: CloneActions, alerts: SnackbarHostState,
                  intro: Boolean = true) {
    var splash by rememberSaveable { mutableStateOf(intro) }
    val apps = rememberLazyListState()
    val clones = rememberLazyListState()
    val settings = rememberLazyListState()
    val studio = rememberScrollState()
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val inModal = s.panel != null || s.busy != null || s.cropping != null
    val depth by animateFloatAsState(if (inModal) .958f else 1f, MotionPhysics.snap(), label = "depth")
    fun previousSettings() = vm.settings(if (s.settings == Setting.Backups) Setting.Main else null)
    BackHandler(enabled = s.upgrading != null || inModal || s.settings != null || s.page != Page.Apps || s.progress != null || s.query.isNotEmpty()) {
        val job = s.progress
        when {
            s.busy != null -> Unit
            s.cropping != null -> vm.discardCrop()
            s.upgrading != null -> vm.finishUpdates()
            s.panel != null -> vm.show(null)
            s.settings != null -> previousSettings()
            job != null && job.finished -> vm.closeBuild(job.error == null)
            job != null -> vm.notice(R.string.how_stop)
            s.page != Page.Apps -> vm.page(Page.Apps)
            else -> vm.query("")
        }
    }
    Viewport {
        Box(Modifier.align(Alignment.TopCenter).widthIn(max = 620.dp).fillMaxSize()
            .safeDrawingPadding().imePadding().graphicsLayer {
                scaleX = depth
                scaleY = depth
                translationY = -8.dp.toPx() * (1f - depth) * 22f
            }.then(if (inModal) Modifier.clearAndSetSemantics { } else Modifier)) {
            val progress = s.progress
            when {
                splash -> Splash { splash = false }
                !s.accepted -> Welcome(s.listAccess, vm::accept)
                s.upgrading != null -> UpdateProgress(s.upgrading,vm)
                progress != null -> Pipeline(progress, vm)
                else -> Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Header(s, vm) { previousSettings() }
                    AnimatedContent(s.settings ?: s.page, modifier = Modifier.weight(1f), transitionSpec = {
                        val sign = if (targetState is Setting || targetState is Page && initialState is Page &&
                            (targetState as Page).ordinal > (initialState as Page).ordinal) 1 else -1
                        (slideInHorizontally(MotionPhysics.enter()) { it / 7 * sign } + fadeIn(MotionPhysics.enter()))
                            .togetherWith(slideOutHorizontally(MotionPhysics.enter()) { -it / 8 * sign } + fadeOut(MotionPhysics.enter()))
                    }, label = "workspace") { destination ->
                        when (destination) {
                            Setting.Main -> SettingsPage(s, vm, actions, settings)
                            Setting.Backups -> BackupsPage(s, vm, actions)
                            Page.Apps -> Apps(s, vm, apps) { app ->
                                focus.clearFocus()
                                scope.launch { studio.scrollTo(0) }
                                vm.select(app)
                            }
                            Page.Studio -> Studio(s, vm, studio)
                            Page.Clones -> Workspace(s, vm, clones, actions)
                            else -> Unit
                        }
                    }
                    if (s.settings == null && WindowInsets.ime.asPaddingValues().calculateBottomPadding() == 0.dp)
                        Dock(s.page,s.updates.size) { dest ->
                            focus.clearFocus()
                            if (s.page == dest) scope.launch {
                                when (dest) {
                                    Page.Apps -> apps.animateScrollToItem(0)
                                    Page.Studio -> studio.animateScrollTo(0)
                                    Page.Clones -> clones.animateScrollToItem(0)
                                }
                            } else vm.page(dest)
                        }
                }
            }
        }
        if (s.cropping == null) Sheets(s, vm, actions)
        else GalleryCrop(s.cropping,vm)
        s.busy?.let { label ->
            Box(Modifier.fillMaxSize().background(Color.Black.copy(.48f))
                .pointerInput(Unit) { detectTapGestures { } }, contentAlignment = Alignment.Center) {
                Column(Modifier.widthIn(max = 420.dp).fillMaxWidth().padding(24.dp).panel(22, Slate).padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Title(tr(label), size = 18)
                    val value = s.fraction
                    if (value != null) {
                        val fraction by animateFloatAsState(value, MotionPhysics.colors(), label = "bytes")
                        LinearProgressIndicator(progress = { fraction.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth(),
                            color = Cyan, trackColor = Edge)
                        Tech(tr(R.string.percent, (fraction * 100).toInt().coerceIn(0,100)), Cyan)
                    } else LinearProgressIndicator(Modifier.fillMaxWidth(), Cyan, Edge)
                }
            }
        }
        SnackbarHost(alerts, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 84.dp)) {
            Snackbar(it, containerColor = Frost, contentColor = Ink)
        }
    }
}

@Composable
private fun Header(s: Screen, vm: MultiViewModel, back: () -> Unit) {
    val focus = LocalFocusManager.current
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 7.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        if (s.settings != null) {
            Tool(Glyph.Left, tr(R.string.back), matte = true, onClick = back)
            Title(tr(if (s.settings == Setting.Main) R.string.settings else R.string.backups),
                Modifier.weight(1f), 23, lines = 4)
        } else {
            Echo(Modifier.size(37.dp))
            Title(tr(R.string.app_name), Modifier.weight(1f), 20)
            if (s.page == Page.Studio) Tool(Glyph.Left, tr(R.string.choose), matte = true) { vm.page(Page.Apps) }
            else {
                val angle = if (s.scanning) rememberInfiniteTransition(label = "scan").animateFloat(0f, 360f,
                    infiniteRepeatable(tween(1000, easing = LinearEasing)), label = "refresh") else null
                Tool(Glyph.Refresh, tr(R.string.refresh), Muted, matte = true,
                    modifier = Modifier.graphicsLayer { rotationZ = angle?.value ?: 0f }) { vm.refresh() }
            }
            Tool(Glyph.Settings, tr(R.string.settings), matte = true) { focus.clearFocus(); vm.settings(Setting.Main) }
        }
    }
}
