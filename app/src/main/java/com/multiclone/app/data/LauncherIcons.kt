package com.multiclone.app.data

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.PackageManager.*
import android.os.Build
import com.multiclone.app.R

enum class LauncherIcon(val label: Int, val artwork: Int) {
    Classic(R.string.classic, R.mipmap.ic_launcher),
    Obsidian(R.string.obsidian_name, R.mipmap.ic_obsidian),
    Glass(R.string.glass_name, R.mipmap.ic_glass),
    Mono(R.string.mono_name, R.mipmap.ic_mono),
    Emerald(R.string.emerald, R.mipmap.ic_emerald),
    Titanium(R.string.titanium, R.mipmap.ic_titanium),
    Neutral(R.string.neutral, R.mipmap.ic_neutral)
}

class LauncherIcons(private val ctx: Context) {
    private val pm get() = ctx.packageManager
    fun component(item: LauncherIcon) = ComponentName(ctx, "${ctx.packageName}.launcher.${item.name}")
    private fun enabled(item: LauncherIcon) = when (pm.getComponentEnabledSetting(component(item))) {
        COMPONENT_ENABLED_STATE_DEFAULT -> item == LauncherIcon.Classic
        COMPONENT_ENABLED_STATE_ENABLED -> true
        else -> false
    }

    fun current() = LauncherIcon.entries.firstOrNull(::enabled) ?: LauncherIcon.Classic

    @Synchronized
    fun switch(item: LauncherIcon) {
        val entries = LauncherIcon.entries
        val old = entries.associateWith { pm.getComponentEnabledSetting(component(it)) }
        val ordered = listOf(item) + entries.filter { it != item }
        val changes = ordered.filter { enabled(it) != (it == item) }.associateWith {
            if (it == item) COMPONENT_ENABLED_STATE_ENABLED else COMPONENT_ENABLED_STATE_DISABLED
        }
        if (changes.isEmpty()) return
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                pm.setComponentEnabledSettings(changes.map { (key, state) ->
                    PackageManager.ComponentEnabledSetting(component(key), state, DONT_KILL_APP)
                })
            } else {
                // Keep one entry point active even if this process stops halfway through.
                changes.forEach { (key, state) -> pm.setComponentEnabledSetting(component(key), state, DONT_KILL_APP) }
            }
            check(entries.filter(::enabled) == listOf(item))
        } catch (e: Exception) {
            changes.keys.reversed().forEach { key ->
                runCatching { pm.setComponentEnabledSetting(component(key), old.getValue(key), DONT_KILL_APP) }
            }
            throw e
        }
    }
}
