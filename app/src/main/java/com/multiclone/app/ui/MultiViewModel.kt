package com.multiclone.app.ui

import android.app.Application
import android.net.Uri
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.multiclone.app.R
import com.multiclone.app.data.*
import com.multiclone.app.domain.*
import com.multiclone.app.updates.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import java.io.IOException

class MultiViewModel(app: Application) : AndroidViewModel(app) {
    private val catalog = LocalCatalog(app)
    private val storage = CacheStore(app, catalog)
    private val icons = LauncherIcons(app)
    private val prefs = app.getSharedPreferences("ui", 0)
    private fun readPrefs() = Prefs(
        mode = Mode.entries.find { it.name == prefs.getString("mode", "") } ?: Mode.Dark,
        dynamic = prefs.getBoolean("dynamic", false),
        guardCreate = prefs.getBoolean("create", false),
        guardDelete = prefs.getBoolean("delete", false),
        autoBackup = prefs.getBoolean("auto", false),
        folder = prefs.getString("folder", null),
        icon = icons.current()
    )
    private val listPermissions = AppListPermissions(app)
    private fun listAccess() = listPermissions.status(prefs.getBoolean("list_denied", false))
    private val state = MutableStateFlow(Screen(prefs.getBoolean("accepted", false), readPrefs(),
        hours = prefs.getInt("hours", 12), listAccess = listAccess()))
    val screen = state.asStateFlow()
    private val effects = Channel<Effect>(Channel.BUFFERED)
    val events = effects.receiveAsFlow()
    var toExport: Clone? = null
    var toInstall: Clone? = null
    var removing: Task.Remove? = null
    private var reading: Job? = null
    private var building: Job? = null
    private var pending: Task? = null
    private var afterNotification: Task? = null
    private val cleanup = viewModelScope.launch(Dispatchers.IO) { catalog.cleanAbandoned() }

    private val updater by lazy { Updater(getApplication()) }
    private var checking: Job? = null
    var toExportPoint: Snapshot? = null
    var awaitingPermission: Task.Upgrade? = null
    private var photoFor: String? = null

    fun interval(hours: Int) {
        prefs.edit().putInt("hours",hours).apply()
        state.update { it.copy(hours = hours) }
        Tracking.schedule(getApplication(),hours)
        if (hours > 0 && Build.VERSION.SDK_INT >= 33 &&
            getApplication<Application>().checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED) effects.trySend(Effect.NotificationAccess)
    }

    fun sync() {
        if (!state.value.accepted || state.value.upgrading != null) return
        checking?.cancel()
        checking = viewModelScope.launch {
            state.update { it.copy(checking = true) }
            try {
                val (items, changes) = withContext(Dispatchers.IO) {
                    updater.recoverAll()
                    val rows = catalog.clones()
                    rows to Packages(getApplication()).scan(rows)
                }
                state.update { it.copy(clones = items, updates = changes, checkedAt = System.currentTimeMillis()) }
                if (changes.isEmpty()) Tracking.notify(getApplication(),0)
            } catch (x: CancellationException) { throw x }
            catch (e: Exception) { notice(explain(e)) }
            finally { state.update { it.copy(checking = false) } }
        }
    }

    fun sourceChanged(pkg: String) {
        if (state.value.clones.any { it.original == pkg || it.pkg == pkg }) refresh()
    }

    fun openUpdates() {
        state.update { it.copy(page = Page.Clones, settings = null) }
        sync()
    }

    fun chooseIcon(pkg: String? = null) {
        photoFor = pkg
        effects.trySend(Effect.PickPhoto)
    }

    fun photo(uri: Uri?) {
        if (uri == null) return
        action(R.string.loading_image, R.string.photo_error) {
            val b = try { Photos.decode(getApplication(),uri) } catch (_: OutOfMemoryError) { throw Issue(R.string.photo_error) }
            state.update { it.copy(cropping = b) }
        }
    }
    fun discardCrop() = state.update { it.copy(cropping = null) }
    fun saveCrop(zoom: Float,x: Float,y: Float) {
        val image = state.value.cropping ?: return
        val pkg = photoFor
        action(R.string.loading_image,R.string.photo_error) {
            val path = Photos.crop(getApplication(),image,zoom,x,y)
            state.update { s ->
                if (pkg == null) s.copy(cropping = null, draft = s.draft?.copy(photo = path))
                else s.copy(cropping = null, edition = s.edition.copy(photo = path,reset = false,preserve = true))
            }
        }
    }
    fun configure(options: UpdateOptions) = state.update { it.copy(edition = options) }
    fun safety(c: Clone) {
        state.update { it.copy(panel = Panel.Safety(c),edition = UpdateOptions()) }
    }
    suspend fun inspect(c: Clone) = withContext(Dispatchers.IO) { updater.inspect(c) }
    suspend fun history(c: Clone) = withContext(Dispatchers.IO) { updater.history(c) }
    fun exportPoint(point: Snapshot) {
        toExportPoint = point
        effects.trySend(Effect.ExportPoint(point))
    }
    fun writePoint(point: Snapshot,uri: Uri) = action(R.string.exporting) {
        updater.export(point,uri)
        notice(R.string.exported)
    }

    fun finishUpdates() {
        if (state.value.upgrading?.finished == true) {
            state.update { it.copy(upgrading = null,page = Page.Clones) }
            refresh()
        }
    }

    private fun upgrade(task: Task.Upgrade) {
        if (task.items.isEmpty() || state.value.upgrading != null) return
        checking?.cancel()
        state.update { it.copy(checking = false, upgrading = RunState(task.items.first().title,1,task.items.size)) }
        viewModelScope.launch {
            val issues = mutableListOf<Pair<String,Int>>()
            for ((idx,c) in task.items.withIndex()) {
                state.update { it.copy(upgrading = RunState(c.title, idx + 1,task.items.size,failures = issues.toList())) }
                try {
                    val options = if (task.items.size > 1) task.options.copy(
                        expected = state.value.updates[c.pkg] ?: throw Issue(R.string.updated)) else task.options
                    val token = withContext(Dispatchers.IO) {
                        updater.begin(c,options) { step ->
                            state.update { it.copy(upgrading = it.upgrading?.copy(step = step)) }
                        }
                    }
                    var result = Step.INSTALLING
                    val start = android.os.SystemClock.elapsedRealtime()
                    while (result == Step.INSTALLING) {
                        delay(720)
                        result = withContext(Dispatchers.IO) { updater.status(token) }
                        if (result == Step.INSTALLING && android.os.SystemClock.elapsedRealtime() - start > 180000L)
                            throw Issue(R.string.update_unconfirmed)
                    }
                    if (result != Step.VERIFIED) throw Issue(R.string.update_failed)
                    state.update { it.copy(upgrading = it.upgrading?.copy(step = Step.VERIFIED)) }
                } catch (x: CancellationException) { throw x }
                catch (e: Exception) { issues += c.title to Updater.reason(e) }
            }
            state.update { it.copy(upgrading = it.upgrading?.copy(finished = true, failures = issues.toList(),
                step = if (issues.isEmpty()) Step.VERIFIED else Step.ROLLED_BACK)) }
        }
    }

    init {
        if (state.value.accepted) {
            Tracking.schedule(app,state.value.hours)
            refresh()
        }
    }

    fun notice(id: Int) { effects.trySend(Effect.Message(id)) }
    fun accept() {
        prefs.edit().putBoolean("accepted", true).apply()
        Tracking.schedule(getApplication(),state.value.hours)
        state.update { it.copy(accepted = true) }
        refresh()
        if (state.value.listAccess == ListAccess.Request) openListAccess()
    }

    fun openListAccess() {
        when (state.value.listAccess) {
            ListAccess.Request -> effects.trySend(Effect.RequestAppList)
            ListAccess.Settings, ListAccess.Restricted -> effects.trySend(Effect.AppListSettings)
            ListAccess.Available -> refresh()
        }
    }

    fun appListResult(granted: Boolean) {
        prefs.edit().putBoolean("list_denied", !granted).apply()
        refresh()
    }

    fun resume() {
        val current = state.value
        val access = listAccess()
        if (!current.accepted) state.update { it.copy(listAccess = access) }
        else if (current.listAccess != access) refresh()
        else updateClones()
    }

    fun settings(next: Setting?) = state.update { it.copy(settings = next, panel = null) }
    fun show(panel: Panel?) = state.update { it.copy(panel = panel) }
    fun mode(value: Mode) {
        prefs.edit().putString("mode", value.name).apply()
        state.update { it.copy(prefs = it.prefs.copy(mode = value)) }
    }
    fun dynamic(value: Boolean) {
        prefs.edit().putBoolean("dynamic", value).apply()
        state.update { it.copy(prefs = it.prefs.copy(dynamic = value)) }
    }
    fun auto(value: Boolean) {
        prefs.edit().putBoolean("auto", value).apply()
        state.update { it.copy(prefs = it.prefs.copy(autoBackup = value)) }
    }
    fun folder(uri: Uri?) {
        prefs.edit().putString("folder", uri?.toString()).apply()
        state.update { it.copy(prefs = it.prefs.copy(folder = uri?.toString())) }
    }
    fun icon(value: LauncherIcon) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { icons.switch(value) }
                state.update { it.copy(prefs = it.prefs.copy(icon = icons.current())) }
            } catch (x: Exception) { notice(R.string.settings_error) }
        }
    }

    fun refresh() {
        if (!state.value.accepted) return
        reading?.cancel()
        val access = listAccess()
        if (access != ListAccess.Available) {
            state.update { it.copy(listAccess = access, scanning = false, apps = emptyList()) }
            updateClones()
            return
        }
        if (prefs.contains("list_denied")) prefs.edit().remove("list_denied").apply()
        sync()
        reading = viewModelScope.launch {
            state.update { it.copy(scanning = true, listAccess = ListAccess.Available) }
            try {
                val apps = withContext(Dispatchers.IO) { catalog.scan(state.value.system) }
                state.update { it.copy(apps = apps, scanning = false) }
            } catch (_: SecurityException) {
                state.update { it.copy(apps = emptyList(), scanning = false, listAccess = ListAccess.Restricted) }
            } catch (x: CancellationException) {
                throw x
            } catch (x: Exception) {
                state.update { it.copy(scanning = false) }
                notice(explain(x))
            }
        }
        updateClones()
    }

    private var reloading: Job? = null
    fun updateClones() {
        if (!state.value.accepted || state.value.upgrading != null) return
        reloading?.cancel()
        reloading = viewModelScope.launch {
            val (clones, backups) = withContext(Dispatchers.IO) { catalog.clones() to storage.list() }
            state.update { it.copy(clones = clones, backups = backups) }
            if (state.value.panel != null || state.value.busy != null || state.value.progress != null) return@launch
            for (candidate in clones) {
                if (backups.none { it.matches(candidate) } || prefs.contains("offered." + candidate.pkg)) continue
                val installedAt = withContext(Dispatchers.IO) {
                    runCatching { getApplication<Application>().packageManager.getPackageInfo(candidate.pkg, 0).firstInstallTime }
                        .getOrDefault(candidate.created)
                }
                val backup = backups.firstOrNull {
                    it.matches(candidate) && it.created <= maxOf(installedAt, candidate.created)
                } ?: continue
                if (volume(candidate).supported && state.value.panel == null && state.value.busy == null) {
                    prefs.edit().putBoolean("offered." + candidate.pkg, true).apply()
                    show(Panel.Restore(backup, candidate))
                    break
                }
            }
        }
    }

    fun page(page: Page) = state.update { it.copy(page = page) }
    fun query(value: String) = state.update { it.copy(query = value) }
    fun toggleSystem() {
        state.update { it.copy(system = !it.system) }
        refresh()
    }

    fun select(app: SourceApp) = state.update {
        it.copy(page = Page.Studio, draft = Draft(app, catalog.next(app)))
    }

    fun edit(draft: Draft) = state.update { it.copy(draft = draft) }

    suspend fun volume(item: Clone) = withContext(Dispatchers.IO) { storage.stats(item) }

    // Only the in-memory request that opened the system prompt can be completed.
    fun request(task: Task) {
        val s = state.value
        if (pending != null || afterNotification != null || s.busy != null || s.progress != null || removing != null) return
        if (s.upgrading != null) return
        if (task is Task.Upgrade && task.items.any { it.installed } &&
            !getApplication<Application>().packageManager.canRequestPackageInstalls()) {
            awaitingPermission = task
            effects.trySend(Effect.Permit)
            return
        }
        if (task is Task.Create && (!task.draft.valid || task.draft != s.draft)) return
        val save = task is Task.Save || task is Task.Remove && task.backup
        if (save && Build.VERSION.SDK_INT < 29 && s.prefs.folder == null) {
            notice(R.string.folder_needed)
            effects.trySend(Effect.Folder)
            return
        }
        if (save && Build.VERSION.SDK_INT >= 33 && !prefs.getBoolean("askedNotify", false) &&
            getApplication<Application>().checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED) {
            prefs.edit().putBoolean("askedNotify", true).apply()
            afterNotification = task
            effects.trySend(Effect.NotificationAccess)
            return
        }
        if (task.needsAuth(s.prefs)) {
            pending = task
            effects.trySend(Effect.Auth(task))
        } else execute(task)
    }

    fun notificationResult() {
        val task = afterNotification ?: return
        afterNotification = null
        // Notification permission is optional. The authentication gate still applies.
        request(task)
    }

    fun authResult(success: Boolean, missingLock: Boolean = false) {
        val task = pending ?: return
        pending = null
        if (missingLock) show(Panel.NeedLock)
        else if (success) execute(task)
    }

    private fun execute(task: Task) {
        show(null)
        when (task) {
            is Task.Protection -> {
                val key = if (task.creation) "create" else "delete"
                // Persist before exposing the new state. Revert the in-memory value on IO failure.
                val previous = prefs.getBoolean(key, false)
                action(R.string.checking) {
                    if (!prefs.edit().putBoolean(key, task.enable).commit()) {
                        prefs.edit().putBoolean(key, previous).apply()
                        throw Issue(R.string.settings_error)
                    }
                    state.update { it.copy(prefs = readPrefs()) }
                }
            }
            is Task.Create -> build(task.draft)
            is Task.Upgrade -> upgrade(task)
            is Task.Drop -> action(R.string.deleting) { updater.remove(task.point) }
            is Task.Remove -> {
                if (!task.item.installed) forget(task.item)
                else if (task.backup) saveCache(task.item, task)
                else action(R.string.checking) {
                    if (updater.busy(task.item.pkg)) throw Issue(R.string.pending_install)
                    effects.send(Effect.Uninstall(task))
                }
            }
            is Task.Save -> saveCache(task.item, null)
            is Task.Clear -> if (!task.supported) effects.trySend(Effect.Details(task.item))
                else action(R.string.clear_cache, R.string.cache_unavailable) {
                    if (updater.busy(task.item.pkg)) throw Issue(R.string.pending_install)
                    storage.clear(task.item)
                    notice(R.string.cleared)
                }
            is Task.Restore -> action(R.string.restoring, R.string.restore_failed, true) {
                if (updater.busy(task.item.pkg)) throw Issue(R.string.pending_install)
                storage.restore(task.item, task.backup, ::progress)
                notice(R.string.restored)
            }
            is Task.DeleteBackup -> action(R.string.deleting, R.string.not_deleted) {
                storage.delete(task.backup)
            }
        }
    }

    private fun saveCache(item: Clone, remove: Task.Remove?) {
        val folder = state.value.prefs.folder
        action(R.string.saving, R.string.backup_failed, true) {
            cleanup.join()
            if (updater.busy(item.pkg)) throw Issue(R.string.pending_install)
            val backup = storage.save(item, folder, ::progress)
            effects.send(Effect.Saved(backup))
            if (remove != null) effects.send(Effect.Uninstall(remove))
        }
    }

    private fun progress(f: Float) = state.update {
        if (it.fraction == null) it else it.copy(fraction = maxOf(it.fraction, f.coerceIn(0f, 1f)))
    }

    fun afterUninstall(confirmed: Boolean) {
        val request = removing
        removing = null
        if (confirmed && request != null && !catalog.installed(request.item.pkg)) {
            prefs.edit().remove("offered." + request.item.pkg).apply()
            if (request.erase) forget(request.item) else refresh()
        }
        else refresh()
    }

    private fun forget(c: Clone) = action(R.string.deleting) {
        if (updater.busy(c.pkg)) throw Issue(R.string.pending_install)
        if (catalog.installed(c.pkg)) throw Issue(R.string.first_remove)
        updater.history(c).forEach { updater.remove(it) }
        catalog.forget(c)
        prefs.edit().remove("offered." + c.pkg).apply()
    }

    private fun build(draft: Draft) {
        if (!draft.valid || building?.isActive == true || state.value.busy != null) return
        building = viewModelScope.launch {
            val first = catalog.next(draft.app)
            var latest = JobState(Phase.Extract, 1L, draft.total, draft.label(first))
            state.update { it.copy(progress = latest) }
            try {
                cleanup.join()
                withContext(Dispatchers.IO) {
                    for (n in first until first + draft.total) {
                        ensureActive()
                        catalog.create(draft, n) { phase ->
                            latest = JobState(phase, n - first + 1, draft.total, draft.label(n))
                            state.update { it.copy(progress = latest) }
                        }
                    }
                }
                state.update { it.copy(progress = latest.copy(phase = Phase.Ready, finished = true)) }
            } catch (cancel: CancellationException) {
                state.update { it.copy(progress = null) }
                notice(R.string.cancelled)
                throw cancel
            } catch (x: Exception) {
                state.update { it.copy(progress = latest.copy(error = explain(x), finished = true)) }
            } finally {
                val next = catalog.next(draft.app)
                state.update { it.copy(draft = draft.copy(number = next)) }
                updateClones()
            }
        }
    }

    fun cancelBuild() = building?.cancel()
    fun closeBuild(toClones: Boolean) {
        if (state.value.progress?.finished == true) state.update {
            it.copy(progress = null, page = if (toClones) Page.Clones else Page.Studio)
        }
    }

    private fun action(hint: Int, failure: Int? = null, track: Boolean = false, run: suspend () -> Unit) {
        if (state.value.busy != null || state.value.upgrading != null) return
        viewModelScope.launch {
            state.update { it.copy(busy = hint, fraction = if (track) 0f else null) }
            try {
                withContext(Dispatchers.IO) { run() }
            } catch (x: CancellationException) {
                throw x
            } catch (x: Exception) {
                notice(failure ?: explain(x))
            } finally {
                state.update { it.copy(busy = null, fraction = null) }
                updateClones()
            }
        }
    }

    fun export(clone: Clone, uri: Uri) = action(R.string.exporting) {
        catalog.export(clone, uri)
        notice(R.string.exported)
    }
    fun install(clone: Clone) = action(R.string.installing) {
        if (updater.busy(clone.pkg)) throw Issue(R.string.pending_install)
        installPackages(getApplication(), clone, catalog.files(clone))
    }
    private fun explain(x: Exception) = when (x) {
        is Issue -> x.id
        is android.content.pm.PackageManager.NameNotFoundException -> R.string.missing
        is SecurityException -> R.string.access
        is IOException -> R.string.io_error
        else -> R.string.failed
    }
}
