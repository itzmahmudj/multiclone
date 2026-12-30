@file:Suppress("DEPRECATION")
package com.multiclone.app.updates

import android.content.Context
import android.net.Uri
import android.os.StatFs
import com.multiclone.app.R
import com.multiclone.app.data.*
import com.multiclone.app.domain.*
import com.multiclone.app.engine.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** No removal API is part of this transaction. Android owns the installed data directory. */
internal class Updater(private val ctx: Context) {
    private val pm = ctx.packageManager
    private val journal = Journal.open(ctx)
    private val packages = Packages(ctx)
    private val staging = File(ctx.filesDir, "staging")
    private fun draft(id: String) = staging.resolve("new/$id")
    private fun previous(id: String) = staging.resolve("old/$id")
    private fun backup(id: String) = staging.resolve("rollback/$id")

    private fun key(c: Clone, old: Revision): SigningIdentity {
        val installed = if (c.installed) pm.signed(c.pkg) else null
        if (!c.installed && LocalCatalog(ctx).installed(c.pkg)) throw Issue(R.string.updated)
        val cached = pm.getPackageArchiveInfo(ctx.live(c.pkg).resolve("base.apk").path, signingFlags)
            ?: throw Issue(R.string.bad_manifest)
        if (cached.packageName != c.pkg || old.clonePackageName != c.pkg || c.original != old.originalPackageName)
            throw Issue(R.string.config_changed)
        val key = try { Keys.load(ctx,ctx.alias(c,old.appliedPatchConfig.separateKey)) }
            catch (_: Exception) { throw Issue(R.string.signer_missing) }
        UpdateRules.signature(old.signingCertSha256, cached.signer(), key.digest)
        UpdateRules.signature(old.signingCertSha256, installed?.signer() ?: cached.signer(), key.digest)
        if (installed != null && (installed.code() != old.installedBaseVersionCode ||
            installed.parts().hashes() != ctx.live(c.pkg).apks().hashes())) throw Issue(R.string.different_build)
        return key
    }

    private fun room(source: Long, previous: Long): Boolean {
        val required = Math.addExact(Math.multiplyExact(source,3L), previous + 12L * 1024 * 1024)
        return StatFs(ctx.filesDir.path).availableBytes >= required
    }

    private fun contract(c: Clone, old: Revision, source: android.content.pm.PackageInfo) {
        if (source.signer() != old.sourceSigner) throw Issue(R.string.source_changed)
        UpdateRules.version(source.code(),old.installedBaseVersionCode)
        val resources = pm.getResourcesForApplication(requireNotNull(source.applicationInfo))
        val id = Identity(c.original,c.pkg,c.title,0x7f010000, emptySet()) { resources.getString(it) }
        val (a,p) = inspectContract(source.parts(),id)
        UpdateRules.contract(old,c.pkg,a,p)
        val stored = ctx.live(c.pkg)
        if (!stored.resolve("preview.png").isFile || (old.appliedPatchConfig.customIconPath != null &&
            (!stored.resolve("photo.png").isFile || old.appliedPatchConfig.customIconPath != "clone_icons/${c.pkg}.png")))
            throw Issue(R.string.photo_error)
    }

    fun inspect(c: Clone): Inspection {
        var hint: UpdateHint? = null
        var cert = ""
        var signature = false
        var config = false
        var space = false
        return try {
            val old = packages.current(c)
            cert = old.signingCertSha256
            val source = pm.signed(c.original)
            val stamp = source.stamp()
            val bytes = stamp.bytes
            hint = UpdateHint(old.installedBaseVersionName,stamp.name,stamp.code,bytes,stamp.timestamp,stamp.base,stamp.splits)
            key(c,old)
            signature = true
            contract(c,old,source)
            config = true
            space = room(bytes,c.bytes)
            Inspection(hint,cert,true,true,space,if (!space) R.string.update_space else null)
        } catch (x: Exception) {
            Inspection(hint,cert,signature,config,space,reason(x))
        }
    }

    private fun snapshot(live: File, id: String) {
        val copy = backup(id)
        check(copy.mkdirs())
        val entries = live.listFiles().orEmpty().filter { it.isFile && it.name != "checksums" }
        for (f in entries) f.checkedCopy(copy.resolve(f.name))
        copy.resolve("checksums").durable(entries.joinToString("\n") { "${it.digest()} ${it.name}" }.toByteArray())
    }

    private fun verifySnapshot(dir: File) {
        val checks = dir.resolve("checksums").readLines().associate { it.substringAfter(' ') to it.substringBefore(' ') }
        val files = dir.listFiles().orEmpty().filter { it.name != "checksums" }
        if (files.size != checks.size || files.any { checks[it.name] != it.digest() }) throw Issue(R.string.bad_backup)
    }

    private fun checkOutput(c: Clone, old: Revision, files: List<File>, expected: Long) {
        val base = pm.getPackageArchiveInfo(files.first().path,signingFlags) ?: throw Issue(R.string.bad_manifest)
        if (base.code() != expected) throw Issue(R.string.updated)
        UpdateRules.version(base.code(),old.installedBaseVersionCode)
        UpdateRules.signature(old.signingCertSha256,base.signer(),old.signingCertSha256)
        val (a,p) = inspectContract(files)
        UpdateRules.contract(old,base.packageName,a,p)
        if (c.pkg != base.packageName) throw Issue(R.string.config_changed)
    }

    private suspend fun rebuild(c: Clone, old: Revision, options: UpdateOptions, signing: SigningIdentity,
                                next: File, phase: (Step) -> Unit) {
        val source = pm.signed(c.original)
        val stamp = source.stamp()
        if (stamp.certificate != old.sourceSigner) throw Issue(R.string.source_changed)
        options.expected?.let {
            if (stamp.code != it.code || stamp.bytes != it.bytes || stamp.name != it.latest ||
                (it.timestamp > 0 && stamp.timestamp != it.timestamp) || (it.hash != null && stamp.base != it.hash) ||
                (it.splits != null && stamp.splits != it.splits)) throw Issue(R.string.updated)
        }
        val ctxJob = currentCoroutineContext()
        val patch = old.appliedPatchConfig
        val live = ctx.live(c.pkg)
        val app = requireNotNull(source.applicationInfo)
        val name = options.title?.trim()?.takeIf { it.isNotEmpty() } ?:
            if (options.preserve) patch.name else "${app.loadLabel(pm).toString().take(72)} #${c.number}"
        val keep = options.preserve && !options.reset
        val initialLook = if (keep) patch.look else Look()
        val look = initialLook.copy(badge = options.badge ?: initialLook.badge)
        val chosen = options.photo?.let { File(it) } ?:
            if (keep && patch.customIconPath != null) live.resolve("photo.png") else null
        chosen?.checkedCopy(next.resolve("photo.png"))
        val resources = pm.getResourcesForApplication(app)
        val request = BuildRequest(c.original, c.pkg, name, source.parts(), next, {
            when {
                keep && options.photo == null && look == patch.look -> live.resolve("preview.png").readBytes()
                chosen != null -> Artwork.png(Photos.render(chosen,look,c.number))
                else -> Artwork.png(Artwork.foreground(Artwork.source(ctx,c.original,384,source.lastUpdateTime),look,c.number))
            }
        }, { signing.signer() }, { resources.getString(it) })
        val output = Repackager { ctxJob.ensureActive() }.build(request) {
            when (it) {
                Phase.Extract -> phase(Step.EXTRACTING)
                Phase.Patch -> phase(Step.PATCHING)
                Phase.Sign -> phase(Step.SIGNING)
                else -> Unit
            }
        }
        if (pm.signed(c.original).stamp() != stamp) throw Issue(R.string.updated)
        checkOutput(c,old,output,stamp.code)
        val revision = stamp.record(c.original, c.pkg,name,signing.digest,look,patch.separateKey,chosen != null,output)
        val json = live.json().put("title",name).put("bytes",output.sumOf { it.length() }).put("parts",output.size)
            .put("identity","${stamp.code}:${stamp.certificate}")
        next.resolve("info.json").durable(revision.put(json).toString().toByteArray())
    }

    private fun restore(c: Clone, old: Revision, restore: String, next: File) {
        val point = journal.history(c.pkg).single { it.id == restore }
        val saved = backup(point.id)
        verifySnapshot(saved)
        val files = saved.apks()
        val info = pm.getPackageArchiveInfo(files.first().path,signingFlags) ?: throw Issue(R.string.bad_backup)
        checkOutput(c, old, files, info.code())
        saved.listFiles().orEmpty().filter { it.name != "checksums" }.forEach { it.checkedCopy(next.resolve(it.name)) }
    }

    suspend fun begin(c: Clone, options: UpdateOptions, report: (Step) -> Unit): String = lock.withLock {
        if (busy(c.pkg)) throw Issue(R.string.pending_install)
        val id = journal.begin(c.pkg,options.retain,!c.installed)
        val next = draft(id)
        val live = ctx.live(c.pkg)
        fun phase(step: Step) {
            journal.move(id,step)
            report(step)
        }
        var dispatched = false
        try {
            report(Step.IDLE)
            val old = packages.current(c)
            val signing = key(c,old)
            if (c.installed && !pm.canRequestPackageInstalls()) throw Issue(R.string.install_denied)
            val source = if (options.restore == null) pm.signed(c.original) else null
            if (source != null) contract(c,old,source)
            val bytes = source?.parts()?.sumOf { it.length() }
                ?: history(c).singleOrNull { it.id == options.restore }?.bytes ?: throw Issue(R.string.bad_backup)
            if (!room(bytes,c.bytes)) throw Issue(R.string.update_space)
            phase(Step.SNAPSHOT)
            snapshot(live,id)
            verifySnapshot(backup(id))
            check(next.mkdirs())
            currentCoroutineContext().ensureActive()
            if (options.restore != null) {
                phase(Step.EXTRACTING)
                restore(c,old,options.restore,next)
                phase(Step.SIGNING)
            } else rebuild(c,old,options,signing,next,::phase)
            currentCoroutineContext().ensureActive()
            key(c,old)
            val files = next.apks()
            next.listFiles().orEmpty().filter { it.isFile }.forEach { file ->
                java.io.RandomAccessFile(file,"rw").use { it.fd.sync() }
            }
            if (c.installed) {
                installPackages(ctx,c,files,id,created = { session ->
                    journal.move(id,Step.SIGNING,session)
                }) { session ->
                    key(c,old)
                    journal.move(id,Step.INSTALLING,session)
                    report(Step.INSTALLING)
                }
                dispatched = true
            } else {
                journal.move(id,Step.INSTALLING)
                dispatched = true
                publish(journal.get(id))
            }
            id
        } catch (e: Throwable) {
            if (!dispatched) discard(journal.get(id))
            throw e
        }
    }

    private fun publish(row: Tx) {
        val live = ctx.live(row.pkg)
        val next = draft(row.id)
        val old = previous(row.id)

        if (next.isDirectory) {
            live.parentFile?.mkdirs()
            old.parentFile?.mkdirs()
            if (live.isDirectory && !old.exists()) check(live.renameTo(old))
            if (!next.renameTo(live)) {
                if (!live.exists()) old.renameTo(live)
                throw Issue(R.string.io_error)
            }
        }
        check(live.resolve("info.json").isFile && live.resolve("base.apk").isFile)
        ctx.bindIcon(row.pkg,live)
        journal.move(row.id,Step.VERIFIED)
        old.deleteRecursively()
        // A missing callback may be reconciled by byte equality, but never prunes the snapshot.
        if (!row.keep && (row.ack == 1 || row.local)) backup(row.id).deleteRecursively()
    }

    private fun discard(row: Tx) {
        val old = previous(row.id)

        val live = ctx.live(row.pkg)
        if (!live.exists() && old.exists()) check(old.renameTo(live))
        draft(row.id).deleteRecursively()
        val copy = backup(row.id)
        if (!copy.resolve("checksums").isFile) copy.deleteRecursively()
        journal.move(row.id,Step.ROLLED_BACK)
    }

    private fun recover(row: Tx): Step {
        if (row.phase == Step.SIGNING && row.session >= 0) {
            // A session interrupted before commit is private temporary installer storage.
            runCatching { pm.packageInstaller.abandonSession(row.session) }
        }
        val next = draft(row.id).takeIf { it.isDirectory } ?: ctx.live(row.pkg)
        val inFlight = row.phase == Step.INSTALLING && !row.local
        val alive = inFlight && row.ack == 0 && pm.packageInstaller.getSessionInfo(row.session) != null
        if (alive) return Step.INSTALLING
        val matches = row.phase == Step.INSTALLING && (row.local || (row.ack >= 0 && runCatching {
            val installed = pm.signed(row.pkg)
            installed.parts().hashes() == next.apks().hashes() &&
                installed.signer() == pm.getPackageArchiveInfo(next.resolve("base.apk").path, signingFlags)?.signer()
        }.getOrDefault(false)))
        when (UpdateRules.recovery(row.phase,alive,row.ack == 1,matches)) {
            Recovery.PUBLISH -> publish(row)
            Recovery.DISCARD_DRAFT -> discard(row)
            Recovery.WAIT -> return Step.INSTALLING
            Recovery.COMPLETE -> return row.phase
        }
        return journal.get(row.id).phase
    }

    suspend fun recoverAll() = lock.withLock {
        journal.active().forEach { recover(it) }
        // A crash immediately after marking VERIFIED can leave the redundant previous tree.
        staging.resolve("old").listFiles().orEmpty().filter { it.isDirectory }.forEach { dir ->
            val tx = runCatching { journal.get(dir.name) }.getOrNull()
            if (tx?.phase == Step.VERIFIED && ctx.live(tx.pkg).resolve("info.json").isFile)
                dir.deleteRecursively()
        }
    }
    suspend fun status(id: String): Step = lock.withLock { recover(journal.get(id)) }
    fun busy(pkg: String) = journal.active().any { it.pkg == pkg }

    fun history(c: Clone): List<Snapshot> = journal.history(c.pkg).mapNotNull { tx ->
        runCatching {
            val dir = backup(tx.id)
            require(dir.resolve("checksums").isFile)
            val meta = dir.json()
            Snapshot(tx.id,c.pkg,meta.optString("installedBaseVersionName",meta.optString("identity").substringBefore(':')),
                meta.optLong("installedBaseVersionCode",meta.optString("identity").substringBefore(':').toLongOrNull() ?: -1),
                tx.created,meta.getLong("bytes"))
        }.getOrNull()
    }

    fun export(snapshot: Snapshot, uri: Uri) {
        val tx = journal.history(snapshot.pkg).single { it.id == snapshot.id }
        val dir = backup(tx.id)
        verifySnapshot(dir)
        ZipOutputStream(requireNotNull(ctx.contentResolver.openOutputStream(uri,"wt")).buffered()).use { zip ->
            dir.listFiles().orEmpty().forEach { f ->
                zip.putNextEntry(ZipEntry(f.name))
                f.inputStream().use { it.copyTo(zip,131072) }
                zip.closeEntry()
            }
        }
    }

    fun remove(snapshot: Snapshot) {
        val tx = journal.history(snapshot.pkg).single { it.id == snapshot.id }
        check(backup(tx.id).deleteRecursively())
    }

    companion object {
        private val lock = Mutex()
        fun reason(e: Exception) = when (e) {
            is Issue -> e.id
            is android.content.pm.PackageManager.NameNotFoundException -> R.string.missing
            is java.io.IOException -> R.string.io_error
            else -> R.string.failed
        }
    }
}
