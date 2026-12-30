package com.multiclone.app.ui

import com.multiclone.app.R
import androidx.compose.ui.res.stringResource as tr
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.multiclone.app.data.ListAccess
import com.multiclone.app.domain.JobState
import com.multiclone.app.domain.Phase
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun Splash(done: () -> Unit) {
    val layers = remember { Animatable(0f) }
    val finish by rememberUpdatedState(done)
    LaunchedEffect(Unit) {
        launch { layers.animateTo(1f, spring(dampingRatio = .46f, stiffness = 230f)) }
        delay(900)
        finish()
    }
    Box(Modifier.fillMaxSize().background(Ink), contentAlignment = Alignment.Center) {
        val violet = Violet
        Canvas(Modifier.size(310.dp)) {
            drawCircle(Brush.radialGradient(listOf(violet.copy(.19f), Color.Transparent)))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Echo(Modifier.size(118.dp), layers.value)
            Spacer(Modifier.height(15.dp))
            Title(tr(R.string.app_name), Modifier.graphicsLayer { alpha = layers.value.coerceIn(0f, 1f) }, 31)
        }
    }
}

@Composable
fun Welcome(access: ListAccess, accept: () -> Unit) {
    val needsAccess = access != ListAccess.Available
    Column(Modifier.fillMaxSize().padding(horizontal = 22.dp)) {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Echo(Modifier.size(86.dp))
            Title(tr(R.string.app_name), size = 32)
            Text(tr(R.string.welcome), color = Muted, fontSize = 14.sp,
                fontFamily = Sans, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Spacer(Modifier.height(2.dp))
            Column(Modifier.fillMaxWidth().panel(22).padding(17.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                WelcomeRow(Glyph.Grid, tr(if (needsAccess) R.string.list_title else R.string.installed_apps),
                    tr(if (needsAccess) R.string.list_reason else R.string.why_scan))
                WelcomeRow(Glyph.Key, tr(R.string.signature),
                    tr(R.string.why_sign))
                WelcomeRow(Glyph.Download, tr(R.string.why_install),
                    tr(R.string.install_help))
            }
            Note(tr(R.string.rights), color = Lilac)
        }
        Action(tr(if (needsAccess) R.string.list_allow else R.string.open_list), Glyph.Arrow, Modifier.padding(top = 8.dp, bottom = 16.dp), onClick = accept)
    }
}

@Composable
private fun WelcomeRow(glyph: Glyph, title: String, description: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Mark(glyph, Cyan, 22.dp, Modifier.padding(top = 1.dp))
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, fontSize = 16.sp, fontFamily = Sans, fontWeight = FontWeight.SemiBold)
            Note(description)
        }
    }
}

@Composable
fun Pipeline(job: JobState, vm: MultiViewModel) {
    val haptic = LocalHapticFeedback.current
    LaunchedEffect(job.finished) {
        if (job.finished && job.error == null) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
    }
    val phaseIcons = listOf(Glyph.Download, Glyph.Code, Glyph.Image, Glyph.Key, Glyph.Layers)
    val motion = rememberInfiniteTransition(label = "wire").animateFloat(0f, 1f,
        infiniteRepeatable(tween(1100, easing = LinearEasing)), label = "spark")
    val active = job.phase.ordinal
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Echo(Modifier.size(40.dp))
            Spacer(Modifier.width(10.dp))
            Tech(tr(R.string.app_name).uppercase(), Frost, 13, Modifier.weight(1f))
            Tech(tr(R.string.progress_count, job.current, job.total), Cyan, 13)
        }
        Title(when {
            job.error != null -> tr(R.string.stopped)
            job.finished -> if (job.total > 1) tr(R.string.ready_many) else tr(R.string.ready_one)
            else -> tr(R.string.building)
        })
        Tech(job.title, Lilac, 14, lines = 2)
        Column(Modifier.fillMaxWidth().panel(24, Slate.copy(.84f)).padding(horizontal = 16.dp, vertical = 12.dp)) {
            Phase.entries.forEachIndexed { index, phase ->
                val failed = job.error != null && active == index
                val complete = index < active || (index == active && job.finished && !failed)
                val tint = when {
                    failed -> Amber
                    complete -> Cyan
                    index == active -> Lilac
                    else -> Muted
                }
                val pop by animateFloatAsState(if (index == active) 1.08f else 1f, spring(.52f, 380f),
                    label = "stage$index")
                Row(Modifier.height(IntrinsicSize.Min).heightIn(min = 77.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(Modifier.width(46.dp).fillMaxHeight(), contentAlignment = Alignment.Center) {
                        val activeLine = Cyan
                        val dimLine = Edge
                        val spark = Lilac
                        Canvas(Modifier.matchParentSize()) {
                            val x = center.x
                            val y = center.y
                            if (index > 0) drawLine(if (index <= active) activeLine else dimLine, Offset(x, 0f),
                                center, 1.5.dp.toPx())
                            if (index < Phase.Ready.ordinal) {
                                drawLine(if (index < active) activeLine else dimLine, center, Offset(x, size.height), 1.5.dp.toPx())
                                if (index == active && !job.finished) {
                                    val p = Offset(x, y + y * motion.value)
                                    drawCircle(spark.copy(.2f), 7.dp.toPx(), p)
                                    drawCircle(activeLine, 2.dp.toPx(), p)
                                }
                            }
                            if (index == active && !job.finished) {
                                drawCircle(tint.copy(.55f * (1f - motion.value)), (21 + 9 * motion.value).dp.toPx(),
                                    style = Stroke(1.5.dp.toPx()))
                            }
                        }
                        Box(Modifier.graphicsLayer { scaleX = pop; scaleY = pop }.size(40.dp)
                            .background(Slate, CircleShape).border(1.dp, tint.copy(.67f), CircleShape),
                            contentAlignment = Alignment.Center) {
                            Mark(if (complete) Glyph.Check else phaseIcons[index], tint, 19.dp)
                        }
                    }
                    Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
                        Tech(tr(phase.title), tint, 14, lines = 3)
                        Note(tr(phase.detail), Modifier.padding(top = 2.dp))
                    }
                }
            }
        }
        if (job.error != null) {
            Note(tr(job.error), color = Amber)
            if (job.current > 1) Note(tr(R.string.prior_ok))
            Action(tr(R.string.go_studio), Glyph.Left) { vm.closeBuild(false) }
        } else if (job.finished) {
            Action(tr(R.string.go_clones), Glyph.Arrow) { vm.closeBuild(true) }
            Action(tr(R.string.go_studio), Glyph.Studio, primary = false) { vm.closeBuild(false) }
        } else {
            Note(tr(R.string.wait_build))
            Action(tr(R.string.stop), Glyph.Close, primary = false, onClick = { vm.cancelBuild() })
        }
    }
}
