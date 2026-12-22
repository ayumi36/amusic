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
                // signed-out users get the sunrise from the login page itself
                var showSunrise by rememberSaveable { mutableStateOf(!OnboardingPref.active) }
                LaunchedEffect(showSplash) { if (!showSplash) Intro.splashDone = true }
                Box {
                    AppRoot(vm)
                    if (showSunrise) {
                        LoginScreen(firstLaunch = true, onBack = { showSunrise = false }, onIntroEnd = { showSunrise = false })
                    }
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
    val ctx = LocalContext.current
    val audioPerm = if (Build.VERSION.SDK_INT >= 33) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }
    val perms = remember {
        buildList {
            add(audioPerm)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }.toTypedArray()
    }
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(ctx, audioPerm) == PackageManager.PERMISSION_GRANTED)
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        granted = res[audioPerm] == true
    }
    val onboarding = OnboardingPref.active
    LaunchedEffect(granted, onboarding) {
        if (granted) vm.load() else if (!onboarding) launcher.launch(perms)
    }

    if (onboarding) {
        OnboardingFlow()
    } else if (granted) {
        Shell(vm)
    } else {
        PermissionScreen(
            onAllow = { launcher.launch(perms) },
            onSettings = {
                ctx.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null))
                )
            },
        )
    }
}
