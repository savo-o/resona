package com.savoo.scclient

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.network.ktor3.KtorNetworkFetcherFactory
import com.savoo.scclient.compat.AppContext
import com.savoo.scclient.compat.Strings
import com.savoo.scclient.data.remote.ClientIdProvider
import com.savoo.scclient.debug.ScreenshotModeInterceptor
import com.savoo.scclient.di.appModule
import com.savoo.scclient.player.AudioPlayer
import com.savoo.scclient.player.DesktopAudioPlayer
import com.savoo.scclient.player.PlayerController
import com.savoo.scclient.work.AutoExportManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okio.Path.Companion.toPath
import org.koin.core.context.startKoin
import org.koin.dsl.module
import org.koin.mp.KoinPlatform

private val desktopModule = module {
    single<AudioPlayer> { DesktopAudioPlayer(get()) }
}

private fun installCrashLogger() {
    java.lang.Thread.setDefaultUncaughtExceptionHandler { _, error ->
        error.printStackTrace()
        runCatching {
            java.io.File(AppContext.filesDir.absolutePath, "crash.log").appendText(error.stackTraceToString() + "\n")
        }
    }
}

private fun startApp() {
    installCrashLogger()
    startKoin { modules(appModule, desktopModule) }
    SingletonImageLoader.setSafe { context ->
        ImageLoader.Builder(context)
            .components {
                add(ScreenshotModeInterceptor())
                add(KtorNetworkFetcherFactory())
            }
            .diskCache {
                DiskCache.Builder()
                    .directory("${AppContext.cacheDir.absolutePath}/image_cache".toPath())
                    .maxSizeBytes(64L * 1024 * 1024)
                    .build()
            }
            .build()
    }
    val koin = KoinPlatform.getKoin()
    CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
        val provider = koin.get<ClientIdProvider>()
        if (provider.cachedOrFallback().isBlank()) provider.refresh()
    }
    koin.get<PlayerController>()
    CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
        val autoExport = koin.get<AutoExportManager>()
        autoExport.catchUpIfDue()
        autoExport.syncSchedule()
    }
}

fun main() {
    startApp()
    application {
        Window(
            onCloseRequest = {
                KoinPlatform.getKoin().get<PlayerController>().saveState()
                exitApplication()
            },
            title = "Resona",
            state = rememberWindowState(size = DpSize(440.dp, 860.dp)),
        ) {
            var ready by remember { mutableStateOf(Strings.loaded) }
            LaunchedEffect(Unit) {
                if (!ready) {
                    Strings.preload()
                    ready = true
                }
            }
            if (ready) {
                ResonaApp()
            } else {
                Box(Modifier.fillMaxSize().background(if (isSystemInDarkTheme()) Color.Black else Color.White))
            }
        }
    }
}
