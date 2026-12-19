package com.loingr.studio

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val MIME_APK = "application/vnd.android.package-archive"

object Actions {
    private fun uri(ctx: Context, f: File): Uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", f)

    fun install(ctx: Context, apk: File) {
        if (!ctx.packageManager.canRequestPackageInstalls()) {
            ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri(ctx, apk), MIME_APK)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun share(ctx: Context, apk: File) {
        val send = Intent(Intent.ACTION_SEND).setType(MIME_APK)
            .putExtra(Intent.EXTRA_STREAM, uri(ctx, apk))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ctx.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

// ---- formatting helpers: always Western digits 0-9, whatever the phone language is -------------

fun fmtSize(b: Long): String = when {
    b >= 1_073_741_824L -> String.format(Locale.US, "%.1f GB", b / 1_073_741_824.0)
    b >= 1_048_576L -> String.format(Locale.US, "%.1f MB", b / 1_048_576.0)
    b >= 1024L -> String.format(Locale.US, "%.0f KB", b / 1024.0)
    else -> "$b B"
}

fun fmtDate(t: Long): String = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(t))

/** Converts Arabic-Indic and Persian digits typed on other keyboards to 0-9. */
fun westernDigits(s: String): String = buildString {
    for (c in s) append(
        when (c) {
            in '\u0660'..'\u0669' -> '0' + (c - '\u0660')
            in '\u06F0'..'\u06F9' -> '0' + (c - '\u06F0')
            else -> c
        }
    )
}
