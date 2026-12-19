package com.loingr.studio

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** One conversion attempt (successful or not). */
data class Record(
    val id: String,
    val name: String,
    val pkg: String,
    val versionName: String,
    val versionCode: Int,
    val time: Long,
    val ok: Boolean,
    val size: Long,
    val apk: String?,        // file name inside Store.apkDir
    val savedPath: String?,  // e.g. Download/STUDIO LOIN GR/x.apk
    val error: String?,
)

class Store(private val ctx: Context) {
    private val prefs = ctx.getSharedPreferences("studio", Context.MODE_PRIVATE)
    private val file = File(ctx.filesDir, "history.json")

    val apkDir: File get() = File(ctx.filesDir, "apks").also { it.mkdirs() }

    var pkgPrefix: String
        get() = prefs.getString("pkgPrefix", DEFAULT_PREFIX) ?: DEFAULT_PREFIX
        set(v) { prefs.edit().putString("pkgPrefix", v).apply() }

    var exportToDownloads: Boolean
        get() = prefs.getBoolean("exportDl", true)
        set(v) { prefs.edit().putBoolean("exportDl", v).apply() }

    @Synchronized
    fun history(): List<Record> = try {
        val arr = JSONArray(if (file.exists()) file.readText() else "[]")
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            Record(
                id = o.getString("id"), name = o.getString("name"), pkg = o.getString("pkg"),
                versionName = o.getString("vn"), versionCode = o.getInt("vc"), time = o.getLong("time"),
                ok = o.getBoolean("ok"), size = o.getLong("size"),
                apk = if (o.has("apk")) o.getString("apk") else null,
                savedPath = if (o.has("saved")) o.getString("saved") else null,
                error = if (o.has("error")) o.getString("error") else null,
            )
        }
    } catch (e: Exception) {
        emptyList()
    }

    @Synchronized
    fun add(r: Record) = save(listOf(r) + history().take(199))

    @Synchronized
    fun remove(id: String) = save(history().filter { it.id != id })

    private fun save(list: List<Record>) {
        val arr = JSONArray()
        list.forEach { r ->
            arr.put(JSONObject().apply {
                put("id", r.id); put("name", r.name); put("pkg", r.pkg); put("vn", r.versionName)
                put("vc", r.versionCode); put("time", r.time); put("ok", r.ok); put("size", r.size)
                r.apk?.let { put("apk", it) }
                r.savedPath?.let { put("saved", it) }
                r.error?.let { put("error", it) }
            })
        }
        file.writeText(arr.toString())
    }

    companion object {
        const val DEFAULT_PREFIX = "com.loingr.app"
    }
}
