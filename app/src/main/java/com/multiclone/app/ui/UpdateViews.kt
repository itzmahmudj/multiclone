package com.multiclone.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.stringResource as tr
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import com.multiclone.app.R
import com.multiclone.app.data.*
import com.multiclone.app.domain.*
import com.multiclone.app.updates.live
import kotlinx.coroutines.*
import java.io.File
import java.text.DateFormat
import java.util.Date
import kotlin.math.abs

@Composable
fun Versions(hint: UpdateHint) {
    Tech(tr(R.string.versions,hint.old,hint.latest),Cyan,13,Modifier.panel(12,Slate,relief = Relief.Inset)
        .padding(horizontal = 13.dp,vertical = 9.dp),lines = 5)
}

@Composable
fun UpdateBanner(s: Screen, vm: MultiViewModel) {
    var expanded by rememberSaveable { mutableStateOf(true) }
    Column(Modifier.fillMaxWidth().panel(21).padding(14.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .press(tr(if (expanded) R.string.hide_details else R.string.more_updates),card = true) { expanded = !expanded },
            horizontalArrangement = Arrangement.spacedBy(12.dp),verticalAlignment = Alignment.CenterVertically) {
            Mark(Glyph.Download,Cyan)
            Title(tr(R.string.updates_count,s.updates.size),Modifier.weight(1f),17,4)
            Mark(if (expanded) Glyph.Minus else Glyph.Plus,Muted)
        }
        AnimatedVisibility(expanded) {
            Action(tr(R.string.run_all),Glyph.Refresh,Modifier.padding(top = 8.dp),primary = false,tint = Cyan) { vm.show(Panel.Batch) }
        }
    }
}

@Composable
private fun Status(label: Int, good: Boolean) {
    val tone = if (good) Verified else Amber
    Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Mark(if (good) Glyph.Check else Glyph.Info,tone,19.dp)
        if (good) Note(tr(label),color = tone)
        else Note(tr(when (label) {
            R.string.signature_good -> R.string.signature_unchecked
            R.string.config_good -> R.string.config_unchecked
            else -> R.string.space_unchecked
        }),color = tone)
    }
}

@Composable
private fun CurrentIcon(c: Clone, opt: UpdateOptions) {
    val context = LocalContext.current.applicationContext
    val patch = c.revision?.appliedPatchConfig
    val keep = opt.preserve && !opt.reset
    val look = if (keep && patch != null) patch.look else Look()
    val style = look.copy(badge = opt.badge ?: look.badge)
    var bitmap by remember(c) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(c,opt.photo,style,keep) {
        bitmap = withContext(Dispatchers.IO) {
            runCatching {
                val image = when {
                    keep && opt.photo == null && look == style -> Artwork.saved(context,c.pkg)
                    opt.photo != null -> Photos.render(File(opt.photo),style,c.number)
                    keep && patch?.customIconPath != null -> Photos.render(context.live(c.pkg).resolve("photo.png"),style,c.number)
                    else -> Artwork.foreground(Artwork.source(context,c.original,384,
                        context.packageManager.getPackageInfo(c.original,0).lastUpdateTime),style,c.number)
                }
                image?.asImageBitmap()
            }.getOrNull()
        }
    }
    Row(Modifier.fillMaxWidth().panel(18,Slate,relief = Relief.Inset).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(68.dp).clip(CircleShape).background(if (bitmap != null) Color(0xff171b27) else Glass),contentAlignment = Alignment.Center) {
            bitmap?.let { Image(it,tr(R.string.preview),Modifier.fillMaxSize().graphicsLayer { scaleX = 1.5f; scaleY = 1.5f }) }
                ?: Mark(Glyph.Image,Muted)
        }
        Column(Modifier.weight(1f)) {
            Title(opt.title ?: c.title,size = 16,lines = 3)
            Tech(c.pkg,lines = 5)
        }
    }
}

@Composable
fun SafetySheet(c: Clone,s: Screen,vm: MultiViewModel,
                inspect: suspend (Clone) -> Inspection = vm::inspect) {
    var info by remember(c) { mutableStateOf<Inspection?>(null) }
    LaunchedEffect(c) {
        info = try { inspect(c) } catch (x: CancellationException) { throw x }
            catch (_: Exception) { Inspection(null,"",false,false,false,R.string.failed) }
    }
    val opt = s.edition
    val hasUpdate = c.pkg in s.updates
    Title(tr(if (hasUpdate) R.string.update_clone else R.string.edit_clone),size = 23)
    val result = info
    if (result == null) Note(tr(R.string.safety_check))
    else {
        result.hint?.let { hint ->
            Versions(hint)
            val delta = hint.bytes - c.bytes
            Note(tr(R.string.delta,(if (delta > 0) "+" else if (delta < 0) "−" else "") + sizeText(abs(delta))))
        }
        Column(Modifier.fillMaxWidth().panel(18,Slate,relief = Relief.Inset).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                Mark(Glyph.Shield,if (result.error == null) Verified else Amber)
                Title(tr(R.string.safe_header),size = 17)
            }
            Status(R.string.signature_good,result.signature)
            Status(R.string.config_good,result.config)
            Status(R.string.room_good,result.space)
            if (result.cert.isNotEmpty()) Tech(result.cert.chunked(8).joinToString(" "),size = 10,lines = 12)
            result.error?.let { Note(tr(it),color = Coral) }
        }
    }
    if (!c.installed) Note(tr(R.string.local_only),color = Amber)
    CurrentIcon(c,opt)
    Toggle(tr(R.string.preserve),opt.preserve) { keep ->
        vm.configure(opt.copy(preserve = keep,photo = null,reset = false,badge = null,title = null))
    }
    if (opt.preserve) {
        Input(opt.title ?: c.title,tr(R.string.clone_name),Modifier.fillMaxWidth()) { text ->
            vm.configure(opt.copy(title = text.filterNot { it.isISOControl() }.take(96)))
        }
    }
    Action(tr(R.string.from_photos),Glyph.Image,primary = false,tint = Cyan) { vm.chooseIcon(c.pkg) }
    Action(tr(R.string.restore_icon),Glyph.Refresh,primary = false) { vm.configure(opt.copy(photo = null,reset = true)) }
    val initial = if (opt.preserve && !opt.reset) c.revision?.appliedPatchConfig?.look?.badge ?: true else true
    Toggle(tr(R.string.badge),opt.badge ?: initial) { vm.configure(opt.copy(badge = it)) }
    Toggle(tr(R.string.retain_snapshot),opt.retain,tr(R.string.retain_details)) { vm.configure(opt.copy(retain = it)) }
    Note(tr(R.string.safety_details))
    Action(tr(if (hasUpdate) R.string.update else R.string.apply),Glyph.Check,
        enabled = result != null && result.error == null && opt.title?.isBlank() != true) {
        vm.request(Task.Upgrade(listOf(c),opt.copy(expected = result?.hint)))
    }
}

@Composable
fun VersionHistory(c: Clone,vm: MultiViewModel) {
    val locale = LocalConfiguration.current.locales[0]
    val date = remember(locale) { DateFormat.getDateTimeInstance(DateFormat.MEDIUM,DateFormat.SHORT,locale) }
    var points by remember(c) { mutableStateOf<List<Snapshot>?>(null) }
    LaunchedEffect(c) {
        points = try { vm.history(c) } catch (e: CancellationException) { throw e }
            catch (_: Exception) { vm.notice(R.string.io_error); emptyList() }
    }
    Title(tr(R.string.history),size = 23)
    Note(c.title,color = Frost)
    if (points == null) Note(tr(R.string.calculating))
    if (points?.isEmpty() == true) Note(tr(R.string.history_empty))
    points.orEmpty().forEach { point ->
        Column(Modifier.fillMaxWidth().panel(17).padding(14.dp),verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Tech(tr(R.string.version,point.version),Cyan,14,lines = 3)
            Tech(tr(R.string.snapshot_time,date.format(Date(point.time)),sizeText(point.bytes)),lines = 4)
            val canRestore = point.code >= (c.revision?.installedBaseVersionCode ?: c.identity.substringBefore(':').toLongOrNull() ?: 0L)
            if (!canRestore) Note(tr(R.string.older_version),color = Amber)
            else Action(tr(R.string.restore_version),Glyph.Refresh) { vm.show(Panel.Revert(c,point)) }
            Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                Action(tr(R.string.export,"ZIP"),Glyph.Export,Modifier.weight(1f),primary = false) { vm.exportPoint(point) }
                Tool(Glyph.Trash,tr(R.string.remove),Coral) { vm.show(Panel.ErasePoint(point)) }
            }
        }
    }
}

@Composable
fun UpdateProgress(run: RunState,vm: MultiViewModel) {
    val haptic = LocalHapticFeedback.current
    LaunchedEffect(run.finished) { if (run.finished) haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
    val failed = run.step == Step.ROLLED_BACK
    val active = if (failed) -1 else run.step.ordinal
    Column(Modifier.fillMaxSize().padding(20.dp),verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Tech(tr(R.string.progress_count,run.current,run.total),Cyan,14)
            Title(tr(if (failed) R.string.safe_stop else if (run.finished) R.string.update_done else R.string.update_clone),lines = 4)
            Note(run.name,color = Frost)
            Column(Modifier.fillMaxWidth().panel(23,Slate,relief = Relief.Inset).padding(20.dp)) {
                Step.entries.dropLast(1).forEachIndexed { index, step ->
                    val fill by animateFloatAsState(if (index < active) 1f else 0f,MotionPhysics.colors(),label = "connection")
                    val color = when {
                        index < active || step == Step.VERIFIED && run.step == step -> Verified
                        index == active -> Cyan
                        else -> Muted
                    }
                    Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.size(32.dp).panel(16,Glass,color),contentAlignment = Alignment.Center) {
                            if (index < active || step == Step.VERIFIED && run.step == step) Mark(Glyph.Check,color,18.dp)
                            else Tech((index + 1).toString().padStart(2,'0'),color,12)
                        }
                        Text(tr(step.label),color = color,fontFamily = Sans)
                    }
                    if (step != Step.VERIFIED) Box(Modifier.padding(start = 14.dp).size(4.dp,19.dp).background(Edge,CircleShape)) {
                        val tone = Cyan
                        Canvas(Modifier.matchParentSize()) {
                            drawRect(tone,size = size.copy(height = size.height * fill.coerceIn(0f,1f)))
                        }
                    }
                }
            }
            if (run.finished) Note(tr(R.string.update_summary,run.total - run.failures.size,run.total),
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },if (failed) Amber else Verified)
            run.failures.forEach { (name,id) ->
                Title(name,size = 16,lines = 4)
                Note(tr(id),color = Coral)
            }
        }
        if (run.finished) Action(tr(R.string.workspace),Glyph.Layers,onClick = vm::finishUpdates)
    }
}
