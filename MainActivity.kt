package com.yuta4k.companion.ui

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import com.yuta4k.companion.App
import com.yuta4k.companion.dl.Engine

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        Engine.recover(this) // resume any transfer interrupted by a restart/kill
        setContent {
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                Surface(Modifier.fillMaxSize()) { Root() }
            }
        }
    }
}

@Composable
fun Root() {
    var loggedIn by remember { mutableStateOf(App.store.isLoggedIn()) }
    var tab by remember { mutableIntStateOf(0) }
    if (!loggedIn) {
        LoginScreen { loggedIn = true }
    } else {
        Scaffold(bottomBar = {
            NavigationBar {
                listOf("Browse", "Downloads", "My Downloads", "Settings").forEachIndexed { i, t ->
                    NavigationBarItem(selected = tab == i, onClick = { tab = i }, icon = {}, label = { Text(t) })
                }
            }
        }) { pad ->
            Box(Modifier.padding(pad).fillMaxSize()) {
                when (tab) {
                    0 -> BrowseScreen()
                    1 -> ManagerScreen()
                    2 -> MyDownloadsScreen()
                    else -> SettingsScreen { loggedIn = false }
                }
            }
        }
    }
}
