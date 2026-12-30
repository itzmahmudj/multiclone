package com.multiclone.app

import android.app.Application
import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.activity.ComponentActivity
import androidx.compose.ui.platform.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.multiclone.app.domain.*
import com.multiclone.app.data.ListAccess
import com.multiclone.app.ui.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
import java.io.File
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w392dp-h832dp-mdpi")
class ComposeTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<Application>()
    private val actions = CloneActions({}, {}, {}, {}, {}, {}, {}, {})
    private val sample = SourceApp("dev.echo.sample", "Echo Sample", "1.0", 240230, 2, false, 1)
    private val clone = Clone("com.multiclone.inst_0123456789abcdef0123456789abcdef",sample.pkg,
        "Echo Sample #1",1,423109,2,false,12)

    private fun capture(screen: String) {
        ui.waitForIdle()
        val file = File("build/screens/$screen.png")
        file.parentFile!!.mkdirs()
        ui.runOnIdle {
            val view = ui.activity.window.decorView
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(android.graphics.Canvas(bitmap))
            file.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 95, it)) }
            bitmap.recycle()
        }
    }


    @Test fun textAndButtonContrast() {
        val prefs = mutableStateOf(Prefs())
        var checks: List<Pair<String,Float>> = emptyList()
        ui.setContent {
            MultiTheme(prefs.value) {
                val bg = Glass.compositeOver(Ink)
                val surfaces = listOf("card" to bg,"inset" to Slate,"base" to Ink)
                val primary = Cyan
                val onPrimary = androidx.compose.material3.MaterialTheme.colorScheme.onPrimary
                val samples = listOf("label" to Frost, "hint" to Muted, "accent" to primary, "secondary" to Lilac,
                    "warning" to Amber, "delete" to Coral,"verified" to Verified)
                SideEffect {
                    fun ratio(a: Color, b: Color): Float {
                        val first = a.luminance() + .05f
                        val second = b.luminance() + .05f
                        return maxOf(first, second) / minOf(first, second)
                    }
                    checks = surfaces.flatMap { (surface, background) ->
                        samples.map { (name, value) -> "$surface/$name" to ratio(value,background) }
                    } +
                        ("button" to ratio(onPrimary,primary))
                }
            }
        }
        for (dynamic in listOf(false, true)) for (mode in Mode.entries) {
            ui.runOnIdle { prefs.value = Prefs(mode,dynamic) }
            ui.waitForIdle()
            ui.runOnIdle {
                assertEquals(22,checks.size)
                val dir = File("build/screens").also { it.mkdirs() }
                File(dir,"contrast-$mode-$dynamic.txt").writeText(checks.joinToString("\n") { "${it.first} ${it.second}" })
                for ((name, value) in checks)
                    assertTrue("$name / $mode / dynamic=$dynamic: $value", value >= 4.5f)
            }
        }
    }

    private fun assertFits() {
        val key = androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult
        val nodes = ui.onAllNodes(SemanticsMatcher.keyIsDefined(key), useUnmergedTree = true).fetchSemanticsNodes()
        val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        ui.runOnIdle { nodes.forEach { it.config[key].action?.invoke(layouts) } }
        assertTrue(layouts.isNotEmpty())
        val clipped = layouts.mapNotNull { item ->
            val last = item.lineCount - 1
            if (last < 0 || item.layoutInput.text.isEmpty()) return@mapNotNull null
            val widest = (0..last).maxOf { item.getLineRight(it) - item.getLineLeft(it) }
            val bottom = item.getLineBottom(last)
            val lost = item.getLineEnd(last) < item.layoutInput.text.length ||
                (0..last).any { item.isLineEllipsized(it) }
            // Native fonts report fractional advances. Allow rounding to one physical pixel.
            if (lost || widest > item.size.width + 1f || bottom > item.size.height + 1f) {
                "${item.layoutInput.text.text}: ${item.size}, width=$widest bottom=$bottom lost=$lost"
            } else null
        }
        assertTrue("Overflow: $clipped", clipped.isEmpty())
    }

    @Test @Config(sdk = [29], qualifiers = "w320dp-h720dp-mdpi")
    fun narrowAndPreDynamic() {
        val vm = MultiViewModel(app)
        val state = Screen(true, Prefs(mode = Mode.Light, dynamic = true),settings = Setting.Main)
        ui.setContent {
            val conf = remember { Configuration(app.resources.configuration).apply { setLocale(Locale("ru")) } }
            val ctx = remember { app.createConfigurationContext(conf) }
            CompositionLocalProvider(LocalConfiguration provides conf, LocalContext provides ctx,
                LocalDensity provides androidx.compose.ui.unit.Density(1f, 1.3f)) {
                MultiTheme(state.prefs) { WorkspaceRoot(state,vm,actions,remember { SnackbarHostState() }, false) }
            }
        }
        for (i in 0..6) {
            ui.onNodeWithTag("settings_list").performScrollToIndex(i)
            capture("narrow-$i")
            assertFits()
        }
    }

    @Test fun actionDialogsMatrix() {
        val vm = MultiViewModel(app)
        val item = clone.copy(installed = true, identity = "1:test")
        val backup = com.multiclone.app.data.Backup("test",android.net.Uri.parse("content://media/1"),
            "Documents/MultiClone/CacheBackups/MultiClone_dev.echo.sample_1_20261227_112500.zip",
            "test", 12000L, """{"sourcePackage":"dev.echo.sample","identity":"1:test","created":10,"size":15000,"appName":"Echo Sample #1"}""")
        val prefs = mutableStateOf(Prefs())
        val language = mutableStateOf("ru")
        val dialog = mutableStateOf<Panel>(Panel.NeedLock)
        ui.setContent {
            val conf = remember(language.value) { Configuration(app.resources.configuration).apply { setLocale(Locale(language.value)) } }
            val ctx = remember(conf) { app.createConfigurationContext(conf) }
            CompositionLocalProvider(LocalConfiguration provides conf, LocalContext provides ctx) {
                MultiTheme(prefs.value) {
                    val state = Screen(true, prefs.value, clones = listOf(item), backups = listOf(backup))
                    androidx.compose.material3.Surface(color = Slate) {
                        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            SheetContents(dialog.value,state,vm,actions) { com.multiclone.app.data.Volume(15000,6000,true) }
                        }
                    }
                }
            }
        }
        for (lang in listOf("ru","en")) for (variant in listOf(Prefs(mode = Mode.Light), Prefs(mode = Mode.Dark),
            Prefs(mode = Mode.Dark,dynamic = true), Prefs(mode = Mode.Light,dynamic = true), Prefs())) {
            for (panel in listOf(Panel.NeedLock, Panel.Clear(item), Panel.Remove(item), Panel.Restore(backup),
                Panel.DeleteBackup(backup))) {
                ui.runOnIdle {
                    prefs.value = variant.copy(autoBackup = true)
                    language.value = lang
                    dialog.value = panel
                }
                assertFits()
                if (panel is Panel.Remove || panel is Panel.Restore)
                    capture("$lang-${variant.mode}-${variant.dynamic}-${panel.javaClass.simpleName}")
            }
        }
    }

    @Test fun settingsMatrix() {
        var opened = ""
        val browser = object : UriHandler {
            override fun openUri(uri: String) { opened = uri }
        }
        val vm = MultiViewModel(app)
        val state = mutableStateOf(Screen(true, settings = Setting.Main))
        val language = mutableStateOf("ru")
        ui.setContent {
            val conf = remember(language.value) {
                Configuration(app.resources.configuration).apply { setLocale(Locale(language.value)) }
            }
            val ctx = remember(conf) { app.createConfigurationContext(conf) }
            CompositionLocalProvider(LocalConfiguration provides conf, LocalContext provides ctx, LocalUriHandler provides browser) {
                MultiTheme(state.value.prefs) {
                    WorkspaceRoot(state.value, vm, actions, remember { SnackbarHostState() }, false)
                }
            }
        }
        for (locale in listOf("ru","en")) {
            for ((variant, prefs) in listOf("dark" to Prefs(mode = Mode.Dark), "light" to Prefs(mode = Mode.Light),
                "system" to Prefs(), "wallpaper" to Prefs(mode = Mode.Dark, dynamic = true),
                "wallpaper-light" to Prefs(mode = Mode.Light, dynamic = true))) {
                ui.runOnIdle {
                    language.value = locale
                    state.value = state.value.copy(prefs = prefs, settings = Setting.Main)
                }
                val list = ui.onNodeWithTag("settings_list")
                list.performScrollToIndex(0)
                ui.onNodeWithText(if (locale == "ru") "Настройки" else "Settings").assertIsDisplayed()
                assertFits()
                capture("$locale-$variant-settings")
                list.performScrollToIndex(3)
                ui.onNodeWithText(if (locale == "ru") "Изумруд" else "Emerald").assertIsDisplayed()
                assertFits()
                capture("$locale-$variant-icons")
                list.performScrollToIndex(4)
                ui.onNodeWithText(if (locale == "ru") "Сохранённые кэши" else "Saved backups").assertIsDisplayed()
                assertFits()
                capture("$locale-$variant-storage")
                list.performScrollToIndex(5)
                ui.onNodeWithText(if (locale == "ru") "Проверить сейчас" else "Check now").assertIsDisplayed()
                assertFits()
                capture("$locale-$variant-checks")
                list.performScrollToIndex(6)
                val code = ui.onNodeWithText(if (locale == "ru") "Исходный код" else "Source code")
                code.assertIsDisplayed().assertHasClickAction()
                assertFits()
                if (variant == "dark") capture("$locale-$variant-source")
                ui.runOnIdle { opened = "" }
                code.performClick()
                ui.runOnIdle { assertEquals("https://github.com/itzmahmudj/multiclone", opened) }
                ui.runOnIdle { state.value = state.value.copy(settings = Setting.Backups) }
                ui.onNodeWithText(if (locale == "ru") "Пока нет архивов" else "No backups yet").assertIsDisplayed()
                assertFits()
                capture("$locale-$variant-backups")
            }
        }
    }

    @Test fun compactStudioAndFirstLaunch() {
        val vm = MultiViewModel(app)
        val state = mutableStateOf(Screen(false, Prefs(mode = Mode.Dark)))
        val lang = mutableStateOf("ru")
        ui.setContent {
            val conf = remember(lang.value) {
                Configuration(app.resources.configuration).apply { setLocale(Locale(lang.value)) }
            }
            val ctx = remember(conf) { app.createConfigurationContext(conf) }
            CompositionLocalProvider(LocalConfiguration provides conf, LocalContext provides ctx) {
                MultiTheme(state.value.prefs) {
                    WorkspaceRoot(state.value, vm, actions, remember { SnackbarHostState() }, false)
                }
            }
        }
        for (locale in listOf("ru", "en")) {
            val ru = locale == "ru"
            val mode = if (ru) Mode.Dark else Mode.Light
            val draft = Draft(sample, 7, count = "2")
            assertFalse(draft.look.badge)
            assertEquals("Echo Sample #7", draft.label(7))
            ui.runOnIdle {
                lang.value = locale
                state.value = Screen(false, Prefs(mode), listAccess = ListAccess.Request)
            }
            ui.onNodeWithText(if (ru) "Разрешить доступ" else "Allow access").assertIsDisplayed()
            assertFits()
            capture("$locale-$mode-welcome")
            for (access in listOf(ListAccess.Settings, ListAccess.Restricted)) {
                ui.runOnIdle { state.value = state.value.copy(accepted = true, listAccess = access) }
                ui.onNodeWithText(if (ru) "Открыть разрешения" else "Open permissions")
                    .assertIsDisplayed().assertHasClickAction()
                ui.onNodeWithText(if (ru) "Проверить ещё раз" else "Check again").assertIsDisplayed()
                assertFits()
                capture("$locale-$mode-access-$access")
            }
            ui.runOnIdle { state.value = Screen(true, Prefs(mode), page = Page.Studio, draft = draft) }
            for (qty in listOf(2, 3, 21, 120)) {
                ui.runOnIdle { state.value = state.value.copy(draft = draft.copy(count = qty.toString())) }
                ui.onNodeWithText(if (ru) "$qty шт." else "$qty copies").assertIsDisplayed()
                ui.onNodeWithText(if (ru) "ПРЕВЬЮ" else "PREVIEW").assertDoesNotExist()
                ui.onNodeWithText("#", substring = true).assertDoesNotExist()
                assertFits()
                if (qty == 2) capture("$locale-$mode-studio")
            }
            ui.runOnIdle { state.value = state.value.copy(draft = draft.copy(count = "1")) }
            ui.onNodeWithText(if (ru) "шт." else " copies", substring = true).assertDoesNotExist()
        }
    }

    @Test fun pagesAndSheets() {
        val vm = MultiViewModel(app)
        val state = mutableStateOf(Screen(true, Prefs(mode = Mode.Dark), apps = listOf(sample), draft = Draft(sample,1),
            clones = listOf(clone)))
        ui.setContent {
            MultiTheme(state.value.prefs) { WorkspaceRoot(state.value, vm, actions, remember { SnackbarHostState() }, false) }
        }
        for (page in Page.entries) {
            ui.runOnIdle { state.value = state.value.copy(page = page) }
            capture("page-$page")
        }
        for (panel in listOf(Panel.Manage(clone), Panel.Remove(clone), Panel.NeedLock)) {
            ui.runOnIdle { state.value = state.value.copy(panel = panel) }
            ui.onNodeWithTag("sheet").assertIsDisplayed()
            capture("sheet-${panel.javaClass.simpleName}")
        }
    }

    @Test fun scrollingDoesNotClickCards() {
        var count = 0
        val list = LazyListState()
        ui.setContent {
            MultiTheme {
                LazyColumn(Modifier.fillMaxSize().testTag("cards"), list) {
                    items(28) {
                        Box(Modifier.fillMaxWidth().height(100.dp).press(card = true) { count++ })
                    }
                }
            }
        }
        ui.onNodeWithTag("cards").performTouchInput { swipeUp() }
        ui.runOnIdle {
            assertTrue(list.firstVisibleItemIndex > 0)
            assertEquals(0, count)
        }
    }

    @Test fun slideAcrossDockAndCancelPress() {
        val current = mutableStateOf(Page.Apps)
        var clicks = 0
        ui.setContent {
            MultiTheme {
                Column {
                    Action("Test", Glyph.Check, Modifier.width(160.dp).testTag("button")) { clicks++ }
                    Dock(current.value) { current.value = it }
                }
            }
        }
        ui.onNodeWithTag("button").performTouchInput {
            down(center)
            moveTo(Offset(width + 24f, center.y))
            moveTo(center)
            up()
        }
        ui.runOnIdle { assertEquals(0, clicks) }
        ui.onNodeWithTag("button").performTouchInput { click() }
        ui.runOnIdle { assertEquals(1, clicks) }
        ui.onNodeWithTag("island").performTouchInput {
            down(Offset(width * .15f, center.y))
            moveTo(center, 46)
            moveTo(Offset(width * 1.1f, center.y), 50)
        }
        ui.runOnIdle { assertEquals(Page.Apps, current.value) }
        ui.onNodeWithTag("island").performTouchInput { up() }
        ui.runOnIdle { assertEquals(Page.Clones, current.value) }
        ui.onNodeWithTag("island").performTouchInput { click(center) }
        ui.runOnIdle { assertEquals(Page.Studio, current.value) }
    }
    @Test fun updateAndCropMatrix() {
        val vm = MultiViewModel(app)
        val prefs = mutableStateOf(Prefs(mode = Mode.Dark))
        val locale = mutableStateOf("ru")
        val item = clone.copy(installed = true)
        val hint = UpdateHint("1.0","2.0",2,502100)
        val image = Bitmap.createBitmap(900,600,Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(image)
        canvas.drawColor(0xff3459b4.toInt())
        val paint = android.graphics.Paint().apply { color = 0xff81e5df.toInt() }
        canvas.drawCircle(450f,300f,206f,paint)
        paint.color = 0xff20406c.toInt()
        canvas.drawCircle(450f,300f,132f,paint)
        val badge = com.multiclone.app.data.Artwork.foreground(image,Look(),1)
        val icon = File(app.filesDir,"clones/${item.pkg}/preview.png")
        icon.parentFile!!.mkdirs()
        icon.writeBytes(com.multiclone.app.data.Artwork.png(badge))
        val page = mutableIntStateOf(0)
        ui.setContent {
            val conf = remember(locale.value) {
                Configuration(app.resources.configuration).apply { setLocale(Locale(locale.value)) }
            }
            val ctx = remember(conf) { app.createConfigurationContext(conf) }
            CompositionLocalProvider(LocalConfiguration provides conf, LocalContext provides ctx) {
                MultiTheme(prefs.value) {
                    val state = Screen(true,prefs.value,Page.Clones,clones = listOf(item),updates = mapOf(item.pkg to hint))
                    androidx.compose.material3.Surface(color = Ink) {
                        when (page.intValue) {
                            0 -> WorkspaceRoot(state,vm,actions,remember { SnackbarHostState() },false)
                            1 -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                SafetySheet(item,state,vm) { Inspection(hint,"abcd".repeat(16),true,true,true) }
                            }
                            2 -> GalleryCrop(image,vm)
                            3 -> UpdateProgress(RunState(item.title,1,1,Step.INSTALLING),vm)
                            4 -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp)) {
                                SheetContents(Panel.Batch,state,vm,actions)
                            }
                        }
                    }
                }
            }
        }
        for (lang in listOf("ru","en")) for (variant in listOf(Prefs(mode = Mode.Dark),Prefs(mode = Mode.Light),
            Prefs(mode = Mode.Dark,dynamic = true),Prefs(mode = Mode.Light,dynamic = true),Prefs())) {
            for ((idx,name) in listOf("workspace","safety","crop","upgrade","batch").withIndex()) {
                ui.runOnIdle { prefs.value = variant; locale.value = lang; page.intValue = idx }
                ui.waitForIdle()
                if (idx == 1) ui.onNodeWithText(if (lang == "ru") "Подпись подтверждена" else "Signature verified").assertExists()
                if (idx == 2) {
                    ui.onNodeWithTag("crop").performTouchInput {
                        pinch(start0 = center - Offset(30f,0f),start1 = center + Offset(30f,0f),
                            end0 = center - Offset(60f,0f),end1 = center + Offset(60f,0f))
                    }
                }
                assertFits()
                if (!variant.dynamic && variant.mode != Mode.System) capture("$lang-${variant.mode}-$name")
            }
        }
    }
}
