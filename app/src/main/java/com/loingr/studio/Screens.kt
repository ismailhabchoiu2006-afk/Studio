package com.loingr.studio

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.loingr.studio.engine.ProjectImporter
import kotlinx.coroutines.delay

// =================================================================================== shared bits

@Composable
private fun TopBar(title: String, onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlineButton(stringResource(R.string.back), onBack, Modifier.width(96.dp))
        Spacer(Modifier.width(12.dp))
        Text(title, color = Gold, fontWeight = FontWeight.Bold, fontSize = 20.sp)
    }
}

@Composable
private fun Field(
    label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier,
    error: Boolean = false, numeric: Boolean = false, ltr: Boolean = false,
) {
    OutlinedTextField(
        value = value, onValueChange = onChange, label = { Text(label) }, singleLine = true, isError = error,
        modifier = modifier.fillMaxWidth(),
        keyboardOptions = KeyboardOptions(keyboardType = if (numeric) KeyboardType.Number else KeyboardType.Text),
        textStyle = if (ltr) LocalTextStyle.current.copy(textDirection = TextDirection.Ltr) else LocalTextStyle.current,
    )
}

@Composable
private fun ErrText(id: Int) = Text(stringResource(id), color = Danger, fontSize = 12.sp)

private fun lines() = Arrangement.spacedBy(14.dp)

// ======================================================================================= splash

@Composable
fun SplashScreen(onDone: () -> Unit) {
    val fade = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        fade.animateTo(1f, tween(1000))
        delay(900)
        fade.animateTo(0f, tween(800))
        onDone()
    }
    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        Image(
            painterResource(R.drawable.logo), null,
            Modifier.fillMaxSize(0.55f).graphicsLayer { alpha = fade.value },
            contentScale = ContentScale.Fit,
        )
    }
}

// ========================================================================================= home

@Composable
private fun BigAction(title: String, sub: String, enabled: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(Surface1)
            .border(BorderStroke(1.5.dp, if (enabled) Gold else Line), shape)
            .clickable(enabled = enabled, onClick = onClick).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(title, color = Gold, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(sub, color = Muted, fontSize = 13.sp)
    }
}

@Composable
private fun importErrorText(e: String): String =
    if (e == "NOT_HTML") stringResource(R.string.err_not_html) else stringResource(R.string.err_io, e)

@Composable
fun HomeScreen(vm: MainViewModel, pickHtml: () -> Unit, pickZip: () -> Unit) {
    val apps = vm.history.filter { it.ok && vm.apkFile(it) != null }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = lines()) {
        item {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Image(painterResource(R.drawable.logo), null, Modifier.height(110.dp))
                Text(stringResource(R.string.app_name), color = Gold, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
                Text(stringResource(R.string.tagline), color = Muted, fontSize = 13.sp)
            }
        }
        item { BigAction(stringResource(R.string.import_html), stringResource(R.string.import_html_sub), !vm.importing, pickHtml) }
        item { BigAction(stringResource(R.string.import_zip), stringResource(R.string.import_zip_sub), !vm.importing, pickZip) }
        if (vm.importing) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(Modifier.size(22.dp), color = Gold, strokeWidth = 2.dp)
                    Text(stringResource(R.string.importing), color = Soft)
                }
            }
        }
        vm.importError?.let { err -> item { Text(importErrorText(err), color = Danger) } }
        item { SectionTitle(stringResource(R.string.generated_apps)) }
        if (apps.isEmpty()) {
            item { Text(stringResource(R.string.no_apps), color = Muted) }
        } else {
            items(apps, key = { it.id }) { r -> AppCard(vm, r) }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlineButton(stringResource(R.string.history), { vm.refreshHistory(); vm.screen = Screen.History }, Modifier.weight(1f))
                OutlineButton(stringResource(R.string.settings), { vm.refreshHistory(); vm.message = null; vm.screen = Screen.Settings }, Modifier.weight(1f))
                OutlineButton(stringResource(R.string.about), { vm.screen = Screen.About }, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun AppCard(vm: MainViewModel, r: Record) {
    val ctx = LocalContext.current
    Panel {
        Text(r.name, fontWeight = FontWeight.Bold, fontSize = 17.sp, color = Soft)
        Text(r.pkg, color = Muted, fontSize = 12.sp)
        Text("v${r.versionName} (${r.versionCode}) \u00B7 ${fmtSize(r.size)} \u00B7 ${fmtDate(r.time)}", color = Muted, fontSize = 12.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GoldButton(stringResource(R.string.install), { vm.apkFile(r)?.let { Actions.install(ctx, it) } }, Modifier.weight(1f))
            OutlineButton(stringResource(R.string.share), { vm.apkFile(r)?.let { Actions.share(ctx, it) } }, Modifier.weight(1f))
            OutlineButton(stringResource(R.string.delete), { vm.deleteRecord(r) }, Modifier.weight(1f), Danger)
        }
    }
}

// ===================================================================================== project

@Composable
private fun issueText(i: ProjectImporter.Issue): String = when (i.code) {
    "NO_HTML" -> stringResource(R.string.issue_NO_HTML)
    "EMPTY" -> stringResource(R.string.issue_EMPTY)
    "BAD_ZIP" -> stringResource(R.string.issue_BAD_ZIP, i.detail)
    "UNSAFE_PATH" -> stringResource(R.string.issue_UNSAFE_PATH, i.detail)
    "TOO_LARGE" -> stringResource(R.string.issue_TOO_LARGE)
    "TOO_MANY_FILES" -> stringResource(R.string.issue_TOO_MANY_FILES)
    "NO_INDEX" -> stringResource(R.string.issue_NO_INDEX, i.detail)
    "MULTI_INDEX" -> stringResource(R.string.issue_MULTI_INDEX, i.detail)
    "MISSING_REF" -> stringResource(R.string.issue_MISSING_REF, i.detail)
    "CASE_MISMATCH" -> stringResource(R.string.issue_CASE_MISMATCH, i.detail)
    "OUTSIDE_ROOT" -> stringResource(R.string.issue_OUTSIDE_ROOT, i.detail)
    "REMOTE_REF" -> stringResource(R.string.issue_REMOTE_REF, i.detail)
    "SERVER_FILES" -> stringResource(R.string.issue_SERVER_FILES, i.detail)
    "FILES_OUTSIDE_ROOT" -> stringResource(R.string.issue_FILES_OUTSIDE_ROOT, i.detail)
    "MORE_ISSUES" -> stringResource(R.string.issue_MORE_ISSUES, i.detail)
    else -> i.code + ": " + i.detail
}

@Composable
private fun IssueRow(i: ProjectImporter.Issue) {
    val c = when (i.level) { "error" -> Danger; "warn" -> Warn; else -> Muted }
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.padding(top = 6.dp).size(8.dp).clip(RoundedCornerShape(4.dp)).background(c))
        Text(issueText(i), color = Soft, fontSize = 13.sp)
    }
}

@Composable
fun ProjectScreen(vm: MainViewModel, pickIcon: () -> Unit) {
    val p = vm.project ?: return
    val r = p.result
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = lines()) {
        item { TopBar(stringResource(R.string.project_title)) { vm.goHome() } }
        item {
            Panel {
                Text(p.sourceName, color = Soft, fontWeight = FontWeight.Bold)
                if (!r.hasErrors()) {
                    Text(stringResource(R.string.project_entry, r.entry), color = Muted, fontSize = 13.sp)
                    Text(stringResource(R.string.project_files, r.fileCount.toString(), fmtSize(r.totalBytes)), color = Muted, fontSize = 13.sp)
                }
            }
        }
        item {
            Panel {
                SectionTitle(stringResource(R.string.scan_title))
                if (r.issues.isEmpty()) Text(stringResource(R.string.no_issues), color = Good) else r.issues.forEach { IssueRow(it) }
            }
        }
        if (r.hasErrors()) {
            item { Text(stringResource(R.string.fix_errors), color = Danger) }
        } else {
            item { AppForm(vm, pickIcon) }
            item { GoldButton(stringResource(R.string.build_apk), { vm.startBuild() }, Modifier.fillMaxWidth()) }
        }
    }
}

@Composable
private fun AppForm(vm: MainViewModel, pickIcon: () -> Unit) {
    val errs = vm.formErrors
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionTitle(stringResource(R.string.sec_app))
        Field(stringResource(R.string.f_name), vm.appName, { vm.appName = it }, error = "NAME" in errs)
        if ("NAME" in errs) ErrText(R.string.err_NAME)
        Field(stringResource(R.string.f_pkg), vm.pkg, { vm.onPkg(it) }, error = "PACKAGE" in errs, ltr = true)
        if ("PACKAGE" in errs) ErrText(R.string.err_PACKAGE)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Field(stringResource(R.string.f_vname), vm.versionName, { vm.versionName = it }, Modifier.weight(1f), error = "VERSION_NAME" in errs, ltr = true)
            Field(stringResource(R.string.f_vcode), vm.versionCode, { vm.onVersionCode(it) }, Modifier.weight(1f), error = "VERSION_CODE" in errs, numeric = true, ltr = true)
        }
        if ("VERSION_NAME" in errs) ErrText(R.string.err_VERSION_NAME)
        if ("VERSION_CODE" in errs) ErrText(R.string.err_VERSION_CODE)

        Panel {
            Text(stringResource(R.string.f_icon), color = Soft, fontWeight = FontWeight.SemiBold)
            Text(stringResource(if (vm.iconUri == null) R.string.icon_default else R.string.icon_custom), color = Muted, fontSize = 13.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlineButton(stringResource(R.string.icon_pick), pickIcon, Modifier.weight(1f))
                if (vm.iconUri != null) OutlineButton(stringResource(R.string.icon_reset), { vm.iconUri = null }, Modifier.weight(1f), Muted)
            }
        }

        SectionTitle(stringResource(R.string.sec_display))
        Panel {
            Text(stringResource(R.string.f_orientation), color = Soft, fontWeight = FontWeight.SemiBold)
            Choice(
                listOf("portrait" to stringResource(R.string.o_portrait), "landscape" to stringResource(R.string.o_landscape),
                    "auto" to stringResource(R.string.o_auto)),
                vm.orientation,
            ) { vm.orientation = it }
            SwitchRow(stringResource(R.string.f_fullscreen), vm.fullscreen) { vm.fullscreen = it }
            if (!vm.fullscreen) {
                SwitchRow(stringResource(R.string.f_status), vm.showStatus) { vm.showStatus = it }
                SwitchRow(stringResource(R.string.f_nav), vm.showNav) { vm.showNav = it }
            }
            SwitchRow(stringResource(R.string.f_keepon), vm.keepOn) { vm.keepOn = it }
            SwitchRow(stringResource(R.string.f_internet), vm.internet) { vm.internet = it }
        }
        Panel {
            Text(stringResource(R.string.f_back), color = Soft, fontWeight = FontWeight.SemiBold)
            Choice(
                listOf("history" to stringResource(R.string.b_history), "exit" to stringResource(R.string.b_exit),
                    "double" to stringResource(R.string.b_double), "disabled" to stringResource(R.string.b_disabled)),
                vm.backMode,
            ) { vm.backMode = it }
        }
    }
}

// ======================================================================================== build

@Composable
private fun stageText(s: String): String = when (s) {
    "prepare" -> stringResource(R.string.stage_prepare)
    "icons" -> stringResource(R.string.stage_icons)
    "manifest" -> stringResource(R.string.stage_manifest)
    "assets" -> stringResource(R.string.stage_assets)
    "finalize" -> stringResource(R.string.stage_finalize)
    "sign" -> stringResource(R.string.stage_sign)
    "verify" -> stringResource(R.string.stage_verify)
    "export" -> stringResource(R.string.stage_export)
    else -> s
}

@Composable
fun BuildScreen(vm: MainViewModel) {
    val ctx = LocalContext.current
    val r = vm.result
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = lines(),
    ) {
        if (vm.building || r == null) {
            Panel {
                Text(stringResource(R.string.building), color = Gold, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                Text(stageText(vm.stage), color = Soft)
                LinearProgressIndicator(progress = { vm.progress / 100f }, modifier = Modifier.fillMaxWidth(), color = Gold, trackColor = Surface2)
                Text("${vm.progress}%", color = Muted)
            }
        } else if (r.ok) {
            val apk = vm.apkFile(r)
            Panel {
                Text("\u2713 " + stringResource(R.string.build_done), color = Good, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                Text(r.name, color = Soft, fontWeight = FontWeight.Bold)
                Text(r.pkg, color = Muted, fontSize = 12.sp)
                Text("v${r.versionName} (${r.versionCode}) \u00B7 ${fmtSize(r.size)}", color = Muted, fontSize = 12.sp)
                r.savedPath?.let { Text(stringResource(R.string.saved_to, it), color = Soft, fontSize = 13.sp) }
                Text(stringResource(R.string.verified_note), color = Muted, fontSize = 12.sp)
            }
            if (apk != null) {
                GoldButton(stringResource(R.string.install), { Actions.install(ctx, apk) }, Modifier.fillMaxWidth())
                OutlineButton(stringResource(R.string.share), { Actions.share(ctx, apk) }, Modifier.fillMaxWidth())
            }
            Text(stringResource(R.string.install_hint), color = Muted, fontSize = 12.sp)
            OutlineButton(stringResource(R.string.new_conversion), { vm.goHome() }, Modifier.fillMaxWidth(), Muted)
        } else {
            Panel {
                Text(stringResource(R.string.build_failed), color = Danger, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                Text(stringResource(R.string.build_failed_note), color = Soft)
                SelectionContainer { Text(r.error ?: "", color = Danger, fontSize = 12.sp) }
            }
            OutlineButton(stringResource(R.string.edit_settings), { vm.backToForm() }, Modifier.fillMaxWidth())
            OutlineButton(stringResource(R.string.new_conversion), { vm.goHome() }, Modifier.fillMaxWidth(), Muted)
        }
    }
}

// ======================================================================================= history

@Composable
fun HistoryScreen(vm: MainViewModel) {
    val ctx = LocalContext.current
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = lines()) {
        item { TopBar(stringResource(R.string.history)) { vm.goHome() } }
        if (vm.history.isEmpty()) item { Text(stringResource(R.string.no_history), color = Muted) }
        items(vm.history, key = { it.id }) { r ->
            val apk = vm.apkFile(r)
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(if (r.ok) R.string.hist_ok else R.string.hist_fail), color = if (r.ok) Good else Danger, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.weight(1f))
                    Text(fmtDate(r.time), color = Muted, fontSize = 12.sp)
                }
                Text(r.name, color = Soft, fontWeight = FontWeight.Bold)
                Text("${r.pkg} \u00B7 v${r.versionName} (${r.versionCode})", color = Muted, fontSize = 12.sp)
                if (r.ok) {
                    Text(fmtSize(r.size), color = Muted, fontSize = 12.sp)
                    r.savedPath?.let { Text(it, color = Muted, fontSize = 12.sp) }
                } else {
                    SelectionContainer { Text(r.error ?: "", color = Danger, fontSize = 12.sp) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (apk != null) {
                        GoldButton(stringResource(R.string.install), { Actions.install(ctx, apk) }, Modifier.weight(1f))
                        OutlineButton(stringResource(R.string.share), { Actions.share(ctx, apk) }, Modifier.weight(1f))
                    }
                    OutlineButton(stringResource(R.string.delete), { vm.deleteRecord(r) }, Modifier.weight(1f), Danger)
                }
            }
        }
    }
}

// ====================================================================================== settings

@Composable
fun SettingsScreen(vm: MainViewModel) {
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { u -> if (u != null) vm.exportKey(u) }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) vm.importKey(u) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = lines()) {
        item { TopBar(stringResource(R.string.settings)) { vm.goHome() } }
        item {
            Panel {
                SectionTitle(stringResource(R.string.s_prefix))
                Field(stringResource(R.string.s_prefix), vm.pkgPrefix, { vm.setPrefix(it) }, ltr = true)
                SwitchRow(stringResource(R.string.s_export), vm.exportDl) { vm.setExport(it) }
            }
        }
        item {
            Panel {
                SectionTitle(stringResource(R.string.s_key))
                Text(stringResource(R.string.s_key_desc), color = Muted, fontSize = 13.sp)
                val fp = vm.keyFingerprint
                SelectionContainer {
                    Text(if (fp == null) stringResource(R.string.s_key_none) else stringResource(R.string.s_key_fp, fp), color = Soft, fontSize = 11.sp)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlineButton(stringResource(R.string.s_key_export), { exportLauncher.launch("loingr-signing-key.zip") }, Modifier.weight(1f))
                    OutlineButton(stringResource(R.string.s_key_import), { importLauncher.launch(arrayOf("*/*")) }, Modifier.weight(1f))
                }
            }
        }
        item {
            Panel {
                OutlineButton(stringResource(R.string.s_clear), { vm.clearAll() }, Modifier.fillMaxWidth(), Muted)
                vm.message?.let { Text(stringResource(it), color = Gold, fontSize = 13.sp) }
            }
        }
    }
}

// ======================================================================================== about

@Composable
fun AboutScreen(vm: MainViewModel) {
    val ctx = LocalContext.current
    val ver = remember { runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "1.0.0" }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = lines()) {
        item { TopBar(stringResource(R.string.about)) { vm.goHome() } }
        item {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Image(painterResource(R.drawable.logo), null, Modifier.height(140.dp))
                Text(stringResource(R.string.app_name), color = Gold, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                Text(stringResource(R.string.about_version, ver), color = Muted, fontSize = 12.sp, textAlign = TextAlign.Center)
            }
        }
        item { Panel { Text(stringResource(R.string.about_text), color = Soft) } }
        item { Panel { SectionTitle(stringResource(R.string.about_how)); Text(stringResource(R.string.about_how_body), color = Soft, fontSize = 13.sp) } }
        item { Panel { SectionTitle(stringResource(R.string.about_limits)); Text(stringResource(R.string.about_limits_body), color = Soft, fontSize = 13.sp) } }
    }
}
