package com.loingr.studio

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.loingr.studio.engine.AppOptions
import com.loingr.studio.engine.ProjectImporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.abs

enum class Screen { Splash, Home, Project, Build, History, Settings, About }

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val ctx get() = getApplication<Application>().applicationContext
    val store = Store(app)
    val keys = SigningKeyStore(app)

    var screen by mutableStateOf(Screen.Splash)

    // ---- import
    var importing by mutableStateOf(false)
    var importError by mutableStateOf<String?>(null)      // "NOT_HTML" or an I/O message
    var project by mutableStateOf<Project?>(null)

    // ---- form
    var appName by mutableStateOf("")
    var pkg by mutableStateOf("")
    var versionName by mutableStateOf("1.0.0")
    var versionCode by mutableStateOf("1")
    var iconUri by mutableStateOf<Uri?>(null)
    var orientation by mutableStateOf("auto")
    var fullscreen by mutableStateOf(false)
    var showStatus by mutableStateOf(true)
    var showNav by mutableStateOf(true)
    var keepOn by mutableStateOf(false)
    var internet by mutableStateOf(true)
    var backMode by mutableStateOf("history")
    var formErrors by mutableStateOf<List<String>>(emptyList())

    // ---- build
    var building by mutableStateOf(false)
    var progress by mutableStateOf(0)
    var stage by mutableStateOf("prepare")
    var result by mutableStateOf<Record?>(null)

    // ---- lists / settings
    var history by mutableStateOf(store.history())
    var pkgPrefix by mutableStateOf(store.pkgPrefix)
    var exportDl by mutableStateOf(store.exportToDownloads)
    var keyFingerprint by mutableStateOf(keys.fingerprint())
    var message by mutableStateOf<Int?>(null)              // string resource id shown in Settings

    init { clearTemp() }

    // ------------------------------------------------------------------------------ navigation

    fun canGoBack() = screen != Screen.Home && screen != Screen.Splash && !building

    fun goBack() = goHome()

    fun goHome() {
        if (building) return
        discardProject()
        screen = Screen.Home
        refreshHistory()
    }

    private fun discardProject() {
        project?.dir?.let { d -> viewModelScope.launch(Dispatchers.IO) { ProjectImporter.deleteRecursive(d) } }
        project = null
        iconUri = null
        result = null
        formErrors = emptyList()
    }

    fun refreshHistory() {
        history = store.history()
        keyFingerprint = keys.fingerprint()
    }

    fun clearTemp() {
        viewModelScope.launch(Dispatchers.IO) {
            File(ctx.cacheDir, "project").deleteRecursively()
            File(ctx.cacheDir, "build").deleteRecursively()
        }
    }

    // ---------------------------------------------------------------------------------- import

    fun importFile(uri: Uri, zip: Boolean) {
        if (importing || building) return
        importing = true
        importError = null
        viewModelScope.launch {
            var error: String? = null
            var p: Project? = null
            withContext(Dispatchers.IO) {
                try {
                    val name = displayName(uri)
                    val lower = name.lowercase(Locale.ROOT)
                    if (!zip && !(lower.endsWith(".html") || lower.endsWith(".htm"))) {
                        error = "NOT_HTML"
                    } else {
                        val dir = File(ctx.cacheDir, "project")
                        val res = ctx.contentResolver.openInputStream(uri)!!.use {
                            if (zip) ProjectImporter.importZip(it, dir) else ProjectImporter.importHtml(it, dir)
                        }
                        p = Project(dir, res, name)
                    }
                } catch (e: Exception) {
                    error = e.message ?: e.javaClass.simpleName
                }
            }
            importing = false
            importError = error
            p?.let { openProject(it) }
        }
    }

    private fun displayName(uri: Uri): String =
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: "project"

    private fun openProject(p: Project) {
        project = p
        val base = p.sourceName.substringBeforeLast('.')
        appName = (p.result.title ?: base).take(40)
        pkg = store.pkgPrefix + "." + slug(base)
        versionName = "1.0.0"
        versionCode = ((store.history().filter { it.ok && it.pkg == pkg }.maxOfOrNull { it.versionCode } ?: 0) + 1).toString()
        iconUri = null; orientation = "auto"; fullscreen = false; showStatus = true; showNav = true
        keepOn = false; internet = true; backMode = "history"; formErrors = emptyList(); result = null
        screen = Screen.Project
    }

    private fun slug(s: String): String {
        val t = s.lowercase(Locale.ROOT).map { if (it in 'a'..'z' || it in '0'..'9') it else '_' }
            .joinToString("").replace(Regex("_+"), "_").trim('_')
        return if (t.isEmpty() || !t[0].isLetter()) "app" + (abs(s.hashCode()) % 100000) else t.take(30)
    }

    // ----------------------------------------------------------------------------- form input

    fun onPkg(s: String) { pkg = s.filter { (it.isLetterOrDigit() && it.code < 128) || it == '.' || it == '_' }.lowercase(Locale.ROOT) }
    fun onVersionCode(s: String) { versionCode = westernDigits(s).filter { it in '0'..'9' }.take(9) }

    // ------------------------------------------------------------------------------- building

    fun startBuild() {
        val p = project ?: return
        if (building || p.result.hasErrors()) return
        val o = AppOptions().also {
            it.appName = appName.trim(); it.packageName = pkg.trim(); it.versionName = westernDigits(versionName.trim())
            it.versionCode = versionCode.toIntOrNull() ?: 0
            it.orientation = orientation; it.fullscreen = fullscreen; it.showStatusBar = showStatus; it.showNavBar = showNav
            it.keepScreenOn = keepOn; it.allowInternet = internet; it.backMode = backMode
            it.exitMessage = ctx.getString(R.string.exit_toast)
        }
        val errs = o.validate()
        formErrors = errs
        if (errs.isNotEmpty()) return
        building = true; progress = 0; stage = "prepare"; result = null
        screen = Screen.Build
        viewModelScope.launch {
            val rec = Converter.run(ctx, store, keys, p, o, iconUri) { pr, st -> progress = pr; stage = st }
            result = rec
            building = false
            refreshHistory()
        }
    }

    fun backToForm() { if (!building && project != null) { result = null; screen = Screen.Project } }

    fun apkFile(r: Record): File? = r.apk?.let { File(store.apkDir, it) }?.takeIf { it.exists() }

    fun deleteRecord(r: Record) {
        r.apk?.let { File(store.apkDir, it).delete() }
        store.remove(r.id)
        refreshHistory()
    }

    // ---------------------------------------------------------------------------- settings

    fun setPrefix(s: String) {
        val clean = s.filter { (it.isLetterOrDigit() && it.code < 128) || it == '.' || it == '_' }.lowercase(Locale.ROOT)
        pkgPrefix = clean
        if (Regex("^[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)*$").matches(clean)) store.pkgPrefix = clean
    }

    fun setExport(v: Boolean) { exportDl = v; store.exportToDownloads = v }

    fun exportKey(uri: Uri) = viewModelScope.launch {
        val ok = withContext(Dispatchers.IO) {
            try { ctx.contentResolver.openOutputStream(uri)!!.use { keys.export(it) }; true } catch (e: Exception) { false }
        }
        message = if (ok) R.string.s_key_exported else R.string.s_key_bad
        refreshHistory()
    }

    fun importKey(uri: Uri) = viewModelScope.launch {
        val ok = withContext(Dispatchers.IO) {
            try { ctx.contentResolver.openInputStream(uri)!!.use { keys.import(it) } } catch (e: Exception) { false }
        }
        message = if (ok) R.string.s_key_imported else R.string.s_key_bad
        refreshHistory()
    }

    fun clearAll() {
        clearTemp()
        message = R.string.s_cleared
    }
}
