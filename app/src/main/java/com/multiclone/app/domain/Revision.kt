package com.multiclone.app.domain

import com.multiclone.app.R
import org.json.JSONArray
import org.json.JSONObject

data class PatchConfig(
    val name: String,
    val customIconPath: String?,
    val look: Look,
    val separateKey: Boolean,
    val authorities: List<String>,
    val permissions: List<String>
) {
    fun json() = JSONObject().put("name", name).put("customIconPath", customIconPath ?: JSONObject.NULL)
        .put("separateKey", separateKey).put("authorities", JSONArray(authorities)).put("permissions", JSONArray(permissions))
        .put("look", JSONObject().put("hue", look.hue.toDouble()).put("saturation", look.saturation.toDouble())
            .put("rotation", look.rotation.toDouble()).put("flip", look.flip).put("badge", look.badge))
    companion object {
        fun read(o: JSONObject): PatchConfig {
            fun strings(k: String) = o.getJSONArray(k).let { a -> List(a.length()) { a.getString(it) } }
            val look = with(o.getJSONObject("look")) {
                Look(getDouble("hue").toFloat(), getDouble("saturation").toFloat(), getDouble("rotation").toFloat(),
                    getBoolean("flip"), getBoolean("badge"))
            }
            return PatchConfig(o.getString("name"), if (o.isNull("customIconPath")) null else o.getString("customIconPath"),
                look, o.getBoolean("separateKey"), strings("authorities"), strings("permissions"))
        }
    }
}

data class Revision(
    val originalPackageName: String,
    val clonePackageName: String,
    val installedBaseVersionCode: Long,
    val installedBaseVersionName: String,
    val lastUpdateTimestamp: Long,
    val sourceUpdated: Long,
    val baseSha256: String,
    val splitHashes: List<String>,
    val signingCertSha256: String,
    val sourceSigner: String,
    val appliedPatchConfig: PatchConfig
) {
    fun put(o: JSONObject): JSONObject = o.put("originalPackageName", originalPackageName)
        .put("clonePackageName", clonePackageName).put("installedBaseVersionCode", installedBaseVersionCode)
        .put("installedBaseVersionName", installedBaseVersionName).put("lastUpdateTimestamp", lastUpdateTimestamp)
        .put("sourceUpdated", sourceUpdated).put("baseSha256", baseSha256).put("splitHashes", JSONArray(splitHashes))
        .put("signingCertSha256", signingCertSha256).put("sourceSigner", sourceSigner)
        .put("appliedPatchConfig", appliedPatchConfig.json())
    companion object {
        fun read(o: JSONObject): Revision? {
            if (!o.has("appliedPatchConfig")) return null
            return Revision(o.getString("originalPackageName"), o.getString("clonePackageName"),
                o.getLong("installedBaseVersionCode"), o.getString("installedBaseVersionName"),
                o.getLong("lastUpdateTimestamp"), o.getLong("sourceUpdated"), o.getString("baseSha256"),
                o.getJSONArray("splitHashes").let { a -> List(a.length()) { a.getString(it) } },
                o.getString("signingCertSha256"), o.getString("sourceSigner"),
                PatchConfig.read(o.getJSONObject("appliedPatchConfig")))
        }
    }
}

data class SourceVersion(val code: Long, val name: String, val timestamp: Long, val base: String,
                         val splits: List<String>, val bytes: Long, val certificate: String) {
    fun newerThan(old: Revision): Boolean = when {
        code != old.installedBaseVersionCode -> code > old.installedBaseVersionCode
        old.baseSha256.isBlank() -> timestamp > old.sourceUpdated
        else -> base != old.baseSha256 || splits != old.splitHashes
    }
}

data class UpdateHint(val old: String, val latest: String, val code: Long, val bytes: Long,
                      val timestamp: Long = 0, val hash: String? = null, val splits: List<String>? = null)
data class Inspection(val hint: UpdateHint?, val cert: String, val signature: Boolean,
                      val config: Boolean, val space: Boolean, val error: Int? = null)
data class Snapshot(val id: String, val pkg: String, val version: String, val code: Long, val time: Long, val bytes: Long)
data class UpdateOptions(val retain: Boolean = true, val preserve: Boolean = true, val photo: String? = null,
                         val reset: Boolean = false, val badge: Boolean? = null, val title: String? = null,
                         val restore: String? = null, val expected: UpdateHint? = null)
enum class Step(val label: Int) {
    IDLE(R.string.verify_signer), SNAPSHOT(R.string.data_guard), EXTRACTING(R.string.extract_new),
    PATCHING(R.string.apply_patch), SIGNING(R.string.sign), INSTALLING(R.string.in_place),
    VERIFIED(R.string.finished_update), ROLLED_BACK(R.string.safe_stop)
}

enum class Recovery { DISCARD_DRAFT, WAIT, PUBLISH, COMPLETE }
object UpdateRules {
    fun signature(stored: String, installed: String, key: String) {
        if (key.isBlank() || installed != stored || key != stored) throw Issue(R.string.signer_mismatch)
    }
    fun version(proposed: Long, installed: Long) {
        if (proposed < installed) throw Issue(R.string.older_version)
    }
    fun contract(previous: Revision, target: String, authorities: List<String>, permissions: List<String>) {
        val old = previous.appliedPatchConfig
        if (target != previous.clonePackageName || authorities != old.authorities || permissions != old.permissions)
            throw Issue(R.string.config_changed)
    }
    fun recovery(phase: Step, sessionAlive: Boolean, success: Boolean, matches: Boolean): Recovery = when {
        phase == Step.VERIFIED || phase == Step.ROLLED_BACK -> Recovery.COMPLETE
        phase != Step.INSTALLING -> Recovery.DISCARD_DRAFT
        matches -> Recovery.PUBLISH
        sessionAlive || success -> Recovery.WAIT
        else -> Recovery.DISCARD_DRAFT
    }
}
