package com.loingr.studio

import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.BLACK),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.BLACK),
        )
        super.onCreate(savedInstanceState)
        setContent { StudioTheme { StudioApp(vm) } }
    }
}

@Composable
fun StudioApp(vm: MainViewModel) {
    val htmlPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) vm.importFile(uri, false) }
    val zipPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) vm.importFile(uri, true) }
    val iconPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) vm.iconUri = uri }

    BackHandler(enabled = vm.canGoBack()) { vm.goBack() }

    Box(Modifier.fillMaxSize().background(Color.Black).systemBarsPadding()) {
        when (vm.screen) {
            Screen.Splash -> SplashScreen { vm.screen = Screen.Home }
            Screen.Home -> HomeScreen(vm, pickHtml = { htmlPicker.launch(arrayOf("*/*")) }, pickZip = { zipPicker.launch(arrayOf("*/*")) })
            Screen.Project -> ProjectScreen(vm, pickIcon = { iconPicker.launch(arrayOf("image/*")) })
            Screen.Build -> BuildScreen(vm)
            Screen.History -> HistoryScreen(vm)
            Screen.Settings -> SettingsScreen(vm)
            Screen.About -> AboutScreen(vm)
        }
    }
}
