package eu.kanade.presentation.webview

import android.content.pm.ActivityInfo
import android.view.View
import android.webkit.WebChromeClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/** What a page asks to show over everything else, which is its video player. */
class FullscreenVideo(
    val view: View,
    private val callback: WebChromeClient.CustomViewCallback,
) {
    fun exit() = callback.onCustomViewHidden()
}

@Composable
fun FullscreenVideoContent(video: FullscreenVideo) {
    val activity = LocalActivity.current

    BackHandler(onBack = video::exit)

    DisposableEffect(video) {
        val window = activity?.window ?: return@DisposableEffect onDispose {}
        val insetsController = WindowCompat.getInsetsController(window, window.decorView)
        val previousOrientation = activity.requestedOrientation

        insetsController.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        insetsController.hide(WindowInsetsCompat.Type.systemBars())
        // Turning the phone turns the video, even with rotation locked
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
        video.view.keepScreenOn = true

        onDispose {
            video.view.keepScreenOn = false
            activity.requestedOrientation = previousOrientation
            insetsController.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    key(video) {
        AndroidView(
            factory = { video.view },
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
        )
    }
}
