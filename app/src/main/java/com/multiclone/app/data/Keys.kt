package com.multiclone.app.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import com.android.apksig.ApkSigner
import com.multiclone.app.R
import com.multiclone.app.domain.Issue
import okhttp3.tls.HeldCertificate
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal data class SigningIdentity(private val key: PrivateKey, private val cert: X509Certificate) {
    val digest get() = MessageDigest.getInstance("SHA-256").digest(cert.encoded).hex()
    fun signer() = ApkSigner.SignerConfig.Builder("MULTI", com.android.apksig.KeyConfig.Jca(key), listOf(cert)).build()
}

/** Older aliases are non-exportable and must stay in AndroidKeyStore. New stores use AEAD at rest. */
internal object Keys {
    private const val PROVIDER = "AndroidKeyStore"
    private const val WRAP = "mc_signing_store_v3"
    private fun store() = KeyStore.getInstance(PROVIDER).apply { load(null) }
    private fun path(ctx: Context, alias: String): File {
        require(alias == "mc_shared" || alias.matches(Regex("com[.]multiclone[.]inst_[0-9a-f]{32}")))
        return File(ctx.noBackupFilesDir, "signers/$alias.p12.gcm")
    }
    private fun wrapping(ks: KeyStore, create: Boolean): SecretKey {
        (ks.getKey(WRAP, null) as? SecretKey)?.let { return it }
        if (!create) throw Issue(R.string.signer_missing)
        val spec = KeyGenParameterSpec.Builder(WRAP, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setKeySize(256)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER).run {
            init(spec)
            generateKey()
        }
    }

    @Synchronized
    fun load(ctx: Context, alias: String, create: Boolean = false): SigningIdentity {
        val ks = store()
        if (ks.containsAlias(alias)) return SigningIdentity(ks.getKey(alias, null) as PrivateKey,
            ks.getCertificate(alias) as X509Certificate)
        val file = path(ctx, alias)
        val atomic = AtomicFile(file)
        val pkcs = KeyStore.getInstance("PKCS12")
        val password = CharArray(0)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        if (file.exists() || File(file.path + ".bak").exists()) {
            val bytes = atomic.readFully()
            require(bytes.size > 28)
            cipher.init(Cipher.DECRYPT_MODE, wrapping(ks, false), GCMParameterSpec(128, bytes, 0, 12))
            cipher.updateAAD(alias.toByteArray())
            val plain = cipher.doFinal(bytes, 12, bytes.size - 12)
            try { pkcs.load(plain.inputStream(), password) } finally { plain.fill(0) }
        } else {
            if (!create) throw Issue(R.string.signer_missing)
            val pair = HeldCertificate.Builder().ecdsa256().commonName("Multi Clone local")
                .duration(30L * 365, TimeUnit.DAYS).build()
            pkcs.load(null, password)
            pkcs.setKeyEntry("key", pair.keyPair.private, password, arrayOf(pair.certificate))
            cipher.init(Cipher.ENCRYPT_MODE, wrapping(ks, true))
            require(cipher.iv.size == 12)
            cipher.updateAAD(alias.toByteArray())
            val plain = ByteArrayOutputStream().also { pkcs.store(it, password) }.toByteArray()
            val sealed = try { cipher.iv + cipher.doFinal(plain) } finally { plain.fill(0) }
            file.parentFile?.mkdirs()
            val stream = atomic.startWrite()
            try { stream.write(sealed); atomic.finishWrite(stream) }
            catch (e: Exception) { atomic.failWrite(stream); throw e }
            return load(ctx, alias)
        }
        return SigningIdentity(pkcs.getKey("key", password) as PrivateKey, pkcs.getCertificate("key") as X509Certificate)
    }

    @Synchronized
    fun delete(ctx: Context, alias: String) {
        require(alias != "mc_shared")
        AtomicFile(path(ctx, alias)).delete()
        val ks = store()
        if (ks.containsAlias(alias)) ks.deleteEntry(alias)
    }
}
