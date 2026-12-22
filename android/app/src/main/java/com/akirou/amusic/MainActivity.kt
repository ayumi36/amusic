package com.akirou.amusic

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel

class MainActivity : ComponentActivity() {
    private companion object {
        var crashHandlerInstalled = false
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        reportCrashes()
        AccountPref.load(applicationContext)
        Cloud.init(applicationContext)
        OnboardingPref.load(applicationContext)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        setContent {
            AmusicTheme {
                val vm: AppVm = viewModel()
                var showSplash by rememberSaveable { mutableStateOf(true) }
                LaunchedEffect(showSplash) { Intro.splashDone = !showSplash }
                Box {
                    AppRoot(vm)
                    if (showSplash) SplashScreen { showSplash = false }
                }
            }
        }
    }

    /** Saves any uncaught crash and shows it on the next launch. */
    private fun reportCrashes() {
        val file = java.io.File(applicationContext.filesDir, "crash.txt")
        if (file.exists()) {
            val text = file.readText().take(4000)
            file.delete()
            android.app.AlertDialog.Builder(this)
                .setTitle("Last crash")
                .setMessage(text)
                .setPositiveButton("Copy") { _, _ ->
                    getSystemService(android.content.ClipboardManager::class.java)
                        .setPrimaryClip(android.content.ClipData.newPlainText("crash", text))
                }
                .setNegativeButton("Close", null)
                .show()
        }
        // install once per process: onCreate runs again on rotation / theme change and would stack handlers
        if (crashHandlerInstalled) return
        crashHandlerInstalled = true
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { file.writeText(error.stackTraceToString()) }
            previous?.uncaughtException(thread, error)
        }
    }
}

@Composable
fun AppRoot(vm: AppVm) {
    // storage access is asked only on the Device songs page; this scan just shows what is already allowed
    val onboarding = OnboardingPref.active
    LaunchedEffect(onboarding) { vm.load() }

    // the notification permission is asked when a song starts playing (it only exists from Android 13)
    val ctx = LocalContext.current
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    val playing = vm.current != null
    LaunchedEffect(playing, onboarding) {
        if (playing && !onboarding && Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    if (onboarding) {
        OnboardingFlow()
    } else {
        Shell(vm)
    }
}
