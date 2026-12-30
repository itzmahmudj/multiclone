package com.multiclone.app.ui

import com.multiclone.app.R
import com.multiclone.app.data.*
import com.multiclone.app.domain.*

enum class Page(val label: Int) { Apps(R.string.apps), Studio(R.string.studio), Clones(R.string.clones) }
enum class Mode(val label: Int) { System(R.string.system), Light(R.string.theme_light), Dark(R.string.theme_dark) }
enum class Setting { Main, Backups }

data class Prefs(
    val mode: Mode = Mode.System,
    val dynamic: Boolean = false,
    val guardCreate: Boolean = false,
    val guardDelete: Boolean = false,
    val autoBackup: Boolean = false,
    val folder: String? = null,
    val icon: LauncherIcon = LauncherIcon.Classic
)

data class RunState(val name: String, val current: Int, val total: Int, val step: Step = Step.IDLE,
                    val failures: List<Pair<String,Int>> = emptyList(), val finished: Boolean = false)
sealed interface Panel {
    data class Safety(val item: Clone) : Panel
    data class History(val item: Clone) : Panel
    data class Revert(val item: Clone, val point: Snapshot) : Panel
    data class ErasePoint(val point: Snapshot) : Panel
    data object Batch : Panel
    data class Manage(val item: Clone) : Panel
    data class Remove(val item: Clone) : Panel
    data class Clear(val item: Clone) : Panel
    data class DeleteBackup(val backup: Backup) : Panel
    data class Restore(val backup: Backup, val target: Clone? = null) : Panel
    data object NeedLock : Panel
}

sealed interface Task {
    data class Upgrade(val items: List<Clone>, val options: UpdateOptions) : Task
    data class Drop(val point: Snapshot) : Task
    data class Protection(val creation: Boolean, val enable: Boolean) : Task
    data class Create(val draft: Draft) : Task
    data class Remove(val item: Clone, val backup: Boolean, val erase: Boolean) : Task
    data class Clear(val item: Clone, val supported: Boolean) : Task
    data class Save(val item: Clone) : Task
    data class Restore(val item: Clone, val backup: Backup) : Task
    data class DeleteBackup(val backup: Backup) : Task
}

fun Task.needsAuth(prefs: Prefs) = when (this) {
    is Task.Protection -> true
    is Task.Create -> prefs.guardCreate
    is Task.Upgrade -> prefs.guardCreate || prefs.guardDelete
    else -> prefs.guardDelete
}

sealed interface Effect {
    data object RequestAppList : Effect
    data object AppListSettings : Effect
    data object PickPhoto : Effect
    data object Permit : Effect
    data class ExportPoint(val item: Snapshot) : Effect
    data class Message(val id: Int) : Effect
    data class Auth(val task: Task) : Effect
    data class Uninstall(val task: Task.Remove) : Effect
    data class Details(val item: Clone) : Effect
    data class Saved(val backup: Backup) : Effect
    data object Folder : Effect
    data object NotificationAccess : Effect
}

data class Screen(
    val accepted: Boolean,
    val prefs: Prefs = Prefs(),
    val page: Page = Page.Apps,
    val settings: Setting? = null,
    val panel: Panel? = null,
    val apps: List<SourceApp> = emptyList(),
    val clones: List<Clone> = emptyList(),
    val backups: List<Backup> = emptyList(),
    val draft: Draft? = null,
    val query: String = "",
    val system: Boolean = false,
    val scanning: Boolean = false,
    val progress: JobState? = null,
    val busy: Int? = null,
    val fraction: Float? = null,
    val hours: Int = 12,
    val checking: Boolean = false,
    val checkedAt: Long = 0,
    val updates: Map<String,UpdateHint> = emptyMap(),
    val upgrading: RunState? = null,
    val edition: UpdateOptions = UpdateOptions(),
    val cropping: android.graphics.Bitmap? = null,
    val listAccess: ListAccess = ListAccess.Available
)
