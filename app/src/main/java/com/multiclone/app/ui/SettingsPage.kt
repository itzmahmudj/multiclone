package com.multiclone.app.ui

import android.os.Build
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.stringResource as tr
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import androidx.core.graphics.drawable.toBitmap
import androidx.core.os.LocaleListCompat
import com.multiclone.app.R
import com.multiclone.app.data.*
import java.text.DateFormat
import java.util.Date

internal const val SOURCE_URL = "https://github.com/itzmahmudj/multiclone"

@Composable
private fun Group(glyph: Glyph, label: Int, body: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().panel(22).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Mark(glyph, Cyan, 20.dp)
            Title(tr(label), size = 18, lines = 4)
        }
        body()
    }
}

@Composable
private fun Choice(label: Int, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(modifier.semantics { this.selected = selected }
        .press(role = Role.RadioButton, onClick = onClick)
        .panel(14, if (selected) Cyan.copy(.115f) else Slate, if (selected) Cyan.copy(.52f) else Edge, if (selected) Relief.Inset else Relief.Extruded)
        .heightIn(min = 48.dp).padding(horizontal = 4.dp, vertical = 7.dp), contentAlignment = Alignment.Center) {
        Text(tr(label), fontFamily = Sans, fontWeight = FontWeight.SemiBold, fontSize = 12.sp,
            color = if (selected) Cyan else Muted, textAlign = TextAlign.Center)
    }
}

@Composable
private fun Options(labels: List<Int>, selected: Int, change: (Int) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth < 292.dp || LocalDensity.current.fontScale > 1.12f) {
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                labels.forEachIndexed { index, label ->
                    Choice(label, selected == index, Modifier.fillMaxWidth()) { change(index) }
                }
            }
        } else Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.height(IntrinsicSize.Min)) {
            labels.forEachIndexed { index, label ->
                Choice(label, selected == index, Modifier.weight(1f).fillMaxHeight()) { change(index) }
            }
        }
    }
}

@Composable
private fun IconGrid(current: LauncherIcon, select: (LauncherIcon) -> Unit) {
    val context = LocalContext.current
    BoxWithConstraints {
        val columns = if (maxWidth < 305.dp || LocalDensity.current.fontScale > 1.18f) 2 else 3
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            LauncherIcon.entries.chunked(columns).forEach { group ->
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp), modifier = Modifier.height(IntrinsicSize.Min)) {
                    group.forEach { icon ->
                        val bitmap = remember(context, icon) {
                            requireNotNull(androidx.appcompat.content.res.AppCompatResources.getDrawable(context, icon.artwork)).toBitmap(180, 180).asImageBitmap()
                        }
                        val active = current == icon
                        val zoom by animateFloatAsState(if (active) 1.09f else .96f, MotionPhysics.spring(), label = "icon")
                        val finger = remember { Contact() }
                        Column(Modifier.weight(1f).fillMaxHeight().semantics { selected = active }
                            .press(role = Role.RadioButton, contact = finger) { if (!active) select(icon) }
                            .panel(16, if (active) Cyan.copy(.08f) else Slate, if (active) Cyan.copy(.55f) else Edge, if (active) Relief.Inset else Relief.Extruded)
                            .padding(horizontal = 4.dp, vertical = 11.dp),
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            Box {
                                Image(bitmap, null, Modifier.size(52.dp).parallax(finger).graphicsLayer {
                                    scaleX = zoom
                                    scaleY = zoom
                                })
                                if (active) Box(Modifier.align(Alignment.BottomEnd).size(18.dp).background(Cyan, CircleShape),
                                    contentAlignment = Alignment.Center) {
                                    Mark(Glyph.Check, MaterialTheme.colorScheme.onPrimary, 12.dp)
                                }
                            }
                            Text(tr(icon.label), fontFamily = Sans, fontSize = 12.sp, textAlign = TextAlign.Center,
                                color = if (active) Cyan else Frost, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    repeat(columns - group.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
fun SettingsPage(s: Screen, vm: MultiViewModel, actions: CloneActions, list: LazyListState) {
    val browser = LocalUriHandler.current
    val p = s.prefs
    val languages = listOf("", "ru", "en")
    val lang = AppCompatDelegate.getApplicationLocales().get(0)?.language.orEmpty()
    LazyColumn(Modifier.fillMaxSize().testTag("settings_list"), list, contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item("language") {
            Group(Glyph.Language, R.string.language) {
                Options(listOf(R.string.lang_sys, R.string.ru, R.string.en), languages.indexOf(lang).coerceAtLeast(0)) {
                    AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(languages[it]))
                }
            }
        }
        item("appearance") {
            Group(Glyph.Palette, R.string.appearance) {
                Options(Mode.entries.map { it.label }, p.mode.ordinal) { vm.mode(Mode.entries[it]) }
                if (Build.VERSION.SDK_INT >= 31) {
                    Toggle(tr(R.string.dynamic), p.dynamic, tr(R.string.dynamic_d), vm::dynamic)
                } else Note(tr(R.string.dynamic_old))
            }
        }
        item("security") {
            Group(Glyph.Shield, R.string.security) {
                Toggle(tr(R.string.guard_create), p.guardCreate) { vm.request(Task.Protection(true, it)) }
                HorizontalDivider(color = Edge)
                Toggle(tr(R.string.guard_delete), p.guardDelete) { vm.request(Task.Protection(false, it)) }
                Note(tr(R.string.guard_info))
            }
        }
        item("icons") {
            Group(Glyph.Image, R.string.launcher) {
                IconGrid(p.icon, vm::icon)
                Note(tr(R.string.launcher_info))
            }
        }
        item("storage") {
            Group(Glyph.Archive, R.string.storage) {
                Toggle(tr(R.string.auto_backup), p.autoBackup, tr(R.string.auto_info), vm::auto)
                HorizontalDivider(color = Edge)
                Text(tr(R.string.folder), fontFamily = Sans, fontWeight = FontWeight.SemiBold)
                Tech(if (p.folder == null && Build.VERSION.SDK_INT < 29) tr(R.string.choose_folder)
                    else CacheStore.folderName(p.folder), lines = 5)
                Action(tr(R.string.choose_folder), Glyph.Export, primary = false, onClick = actions.folder)
                if (p.folder != null && Build.VERSION.SDK_INT >= 29) {
                    Action(tr(R.string.use_default), Glyph.Refresh, primary = false) { vm.folder(null) }
                }
                Action(tr(R.string.notify), Glyph.Info, primary = false, onClick = actions.notifications)
                Action(tr(R.string.backups), Glyph.Archive) { vm.settings(Setting.Backups) }
            }
        }
        item("checks") {
            Group(Glyph.Refresh, R.string.automatic) {
                Note(tr(R.string.interval_info))
                val hours = listOf(0,6,12,24)
                hours.chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        pair.forEach { h ->
                            val active = s.hours == h
                            val label = if (h == 0) tr(R.string.off) else tr(R.string.interval,h)
                            Box(Modifier.weight(1f).semantics { selected = active }
                                .press(role = Role.RadioButton) { vm.interval(h) }
                                .panel(14,relief = if (active) Relief.Inset else Relief.Extruded)
                                .heightIn(min = 48.dp).padding(6.dp),contentAlignment = Alignment.Center) {
                                Text(label,color = if (active) Cyan else Frost,textAlign = TextAlign.Center)
                            }
                        }
                    }
                }
                if (s.checkedAt > 0) Tech(tr(R.string.last_checked,DateFormat.getTimeInstance(
                    DateFormat.SHORT,LocalConfiguration.current.locales[0]).format(Date(s.checkedAt))),lines = 3)
                Action(tr(if (s.checking) R.string.checking_updates else R.string.check_now),
                    Glyph.Refresh,enabled = !s.checking,onClick = vm::sync)
                Action(tr(R.string.updates_channel),Glyph.Info,primary = false,onClick = actions.notifications)
            }
        }
        item("source_code") {
            Row(Modifier.fillMaxWidth().press(card = true) {
                runCatching { browser.openUri(SOURCE_URL) }.onFailure { vm.notice(R.string.unavailable) }
            }.panel(20).padding(16.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Mark(Glyph.Code, Cyan, 22.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Title(tr(R.string.source_code), size = 17, lines = 4)
                    Note(SOURCE_URL.removePrefix("https://").wrappablePath())
                }
                Mark(Glyph.Right, Muted, 18.dp)
            }
        }
    }
}

@Composable
fun BackupsPage(s: Screen, vm: MultiViewModel, actions: CloneActions) {
    val locale = LocalConfiguration.current.locales[0]
    val date = remember(locale) { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, locale) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (s.backups.isEmpty()) item {
            EmptyPane(Glyph.Archive, tr(R.string.no_backups), tr(R.string.backup_intro))
        } else {
            item { Note(tr(R.string.private_warning), color = Amber) }
            items(s.backups, key = { it.id }) { backup ->
                Column(Modifier.fillMaxWidth().panel().padding(15.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Title(backup.title, size = 18)
                    Tech(date.format(Date(backup.created)), Cyan, 12, lines = 2)
                    Tech(backup.path.wrappablePath(), lines = 9)
                    Tech(sizeText(backup.length), Lilac, 12)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Action(tr(R.string.restore), Glyph.Refresh, Modifier.weight(1f), primary = false, tint = Cyan) {
                            vm.show(Panel.Restore(backup))
                        }
                        Tool(Glyph.Export, tr(R.string.share)) { actions.share(backup) }
                        Tool(Glyph.Trash, tr(R.string.remove), Coral) { vm.show(Panel.DeleteBackup(backup)) }
                    }
                }
            }
        }
    }
}
