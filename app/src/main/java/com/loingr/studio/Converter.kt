package com.loingr.studio

import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.provider.MediaStore
import com.android.apksig.ApkSigner
import com.android.apksig.ApkVerifier
import com.loingr.studio.engine.ApkAssembler
import com.loingr.studio.engine.ApkException
import com.loingr.studio.engine.ApkInspector
import com.loingr.studio.engine.AppOptions
import com.loingr.studio.engine.ProjectImporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID

class Project(val dir: File, val result: ProjectImporter.Result, val sourceName: String)

/**
 * The full local pipeline: patch template -> align -> sign (v1+v2) -> verify signature ->
 * let Android's own parser read the APK -> only then publish it. Any failed gate = no APK is offered.
 */
object Converter {
    private const val RUNNER_ACTIVITY = "com.loingr.runner.MainActivity"
    private const val MIME_APK = "application/vnd.android.package-archive"

    suspend fun run(
        ctx: Context, store: Store, keys: SigningKeyStore, project: Project, opts: AppOptions,
        iconUri: android.net.Uri?, onProgress: (Int, String) -> Unit,
    ): Record = withContext(Dispatchers.IO) {
        val id = UUID.randomUUID().toString()
        val work = File(ctx.cacheDir, "build/$id").also { it.mkdirs() }
        val record: Record = try {
            onProgress(2, "prepare")
            val template = File(work, "runner.apk")
            ctx.assets.open("runner/runner.apk").use { i -> template.outputStream().use { i.copyTo(it) } }
            if (iconUri != null) {
                onProgress(4, "icons")
                opts.icons = IconProcessor.build(ctx, iconUri)
            }

            val unsigned = File(work, "unsigned.apk")
            ApkAssembler.assemble(template, project.result.webRoot, project.result.entry, opts, unsigned, File(work, "tmp")) { p, s ->
                onProgress(5 + p * 65 / 100, s)
            }

            onProgress(72, "sign")
            val (key, cert) = keys.get()
            val signed = File(work, "signed.apk")
            val signer = ApkSigner.SignerConfig.Builder("LOINGR", key, listOf(cert)).build()
            ApkSigner.Builder(listOf(signer))
                .setInputApk(unsigned)
                .setOutputApk(signed)
                .setMinSdkVersion(24)
                .setV1SigningEnabled(true)
                .setV2SigningEnabled(true)
                .build()
                .sign()

            onProgress(86, "verify")
            ApkInspector.requireInstallable(signed)                       // arsc stored + 4-byte aligned, core entries
            val vr = ApkVerifier.Builder(signed).setMinCheckedPlatformVersion(24).build().verify()
            if (!vr.isVerified || !vr.isVerifiedUsingV2Scheme) {
                throw ApkException("VERIFY", "Signature check failed: " + vr.errors.joinToString("; "))
            }
            verifyWithPackageManager(ctx, signed, opts)

            val name = "${id.take(8)}.apk"
            val finalApk = File(store.apkDir, name)
            signed.copyTo(finalApk, overwrite = true)

            var saved: String? = null
            if (store.exportToDownloads) {
                onProgress(94, "export")
                saved = try {
                    exportToDownloads(ctx, finalApk, "${opts.packageName}-${opts.versionName}.apk")
                } catch (e: Exception) {
                    null                                                   // internal copy still exists
                }
            }
            onProgress(100, "done")
            Record(id, opts.appName.trim(), opts.packageName, opts.versionName, opts.versionCode,
                System.currentTimeMillis(), true, finalApk.length(), name, saved, null)
        } catch (e: Throwable) {
            val msg = if (e is ApkException) "[${e.code}] ${e.message}" else "${e.javaClass.simpleName}: ${e.message}"
            Record(id, opts.appName.trim(), opts.packageName, opts.versionName, opts.versionCode,
                System.currentTimeMillis(), false, 0, null, null, msg)
        } finally {
            work.deleteRecursively()
        }
        store.add(record)
        record
    }

    /** Android itself must be able to parse the APK and report exactly what we asked for. */
    private fun verifyWithPackageManager(ctx: Context, apk: File, o: AppOptions) {
        val pm = ctx.packageManager
        val info = pm.getPackageArchiveInfo(apk.absolutePath, PackageManager.GET_ACTIVITIES)
            ?: throw ApkException("PARSE", "Android could not parse the generated APK")
        if (info.packageName != o.packageName) throw ApkException("PARSE", "Package mismatch: ${info.packageName}")
        if (info.versionName != o.versionName || info.longVersionCode != o.versionCode.toLong()) {
            throw ApkException("PARSE", "Version mismatch: ${info.versionName} (${info.longVersionCode})")
        }
        if (info.activities?.any { it.name == RUNNER_ACTIVITY } != true) throw ApkException("PARSE", "Launcher activity missing")
        val ai = info.applicationInfo ?: throw ApkException("PARSE", "No application info")
        ai.sourceDir = apk.absolutePath
        ai.publicSourceDir = apk.absolutePath
        val label = ai.loadLabel(pm).toString()
        if (label != o.appName.trim()) throw ApkException("PARSE", "Label mismatch: $label")
        if (ai.loadIcon(pm) == null) throw ApkException("PARSE", "Launcher icon could not be loaded")
    }

    private fun exportToDownloads(ctx: Context, src: File, displayName: String): String {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, MIME_APK)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/STUDIO LOIN GR")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val resolver = ctx.contentResolver
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("MediaStore insert failed")
        try {
            resolver.openOutputStream(uri)!!.use { out -> src.inputStream().use { it.copyTo(out) } }
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
        return "Download/STUDIO LOIN GR/$displayName"
    }
}
