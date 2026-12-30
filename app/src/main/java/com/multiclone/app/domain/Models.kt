package com.multiclone.app.domain

import com.multiclone.app.R

class Issue(val id: Int) : IllegalArgumentException()

data class SourceApp(
    val pkg: String,
    val name: String,
    val version: String,
    val bytes: Long,
    val parts: Int,
    val system: Boolean,
    val updated: Long
)

data class Look(
    val hue: Float = 0f,
    val saturation: Float = 1f,
    val rotation: Float = 0f,
    val flip: Boolean = false,
    val badge: Boolean = true
)

data class Draft(
    val app: SourceApp,
    val number: Long,
    val name: String = app.name.take(70),
    val count: String = "1",
    val look: Look = Look(badge = false),
    val separateKey: Boolean = true,
    val photo: String? = null
) {
    val total get() = count.toLongOrNull() ?: 0L
    val valid get() = name.isNotBlank() && total > 0 && total <= Long.MAX_VALUE - number
    fun label(index: Long) = "${name.trim()} #$index"
}

data class Clone(
    val pkg: String,
    val original: String,
    val title: String,
    val number: Long,
    val bytes: Long,
    val parts: Int,
    val installed: Boolean,
    val created: Long,
    val identity: String = "",
    val revision: Revision? = null
) {
    val extension get() = if (parts == 1) "apk" else "zip"
}

enum class Phase(val title: Int, val detail: Int) {
    Extract(R.string.extract, R.string.extract_d),
    Patch(R.string.patch, R.string.patch_d),
    Morph(R.string.morph, R.string.morph_d),
    Sign(R.string.sign, R.string.sign_d),
    Ready(R.string.ready, R.string.ready_d)
}

data class JobState(
    val phase: Phase,
    val current: Long,
    val total: Long,
    val title: String,
    val error: Int? = null,
    val finished: Boolean = false
)

interface Catalog {
    fun scan(system: Boolean): List<SourceApp>
    fun clones(): List<Clone>
    fun next(app: SourceApp): Long
    suspend fun create(draft: Draft, number: Long, progress: (Phase) -> Unit): Clone
    fun forget(clone: Clone)
}
