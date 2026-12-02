package com.nabd.tv

import android.annotation.SuppressLint

import android.Manifest
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()
    private val notifPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    /** Floating window for the player (also used automatically when the user presses Home during playback). */
    fun enterPip(): Boolean {
        if (Build.VERSION.SDK_INT < 26 || !packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
            vm.say(vm.tx(R.string.pip_unsupported)); return false
        }
        return try {
            enterPictureInPictureMode(
                android.app.PictureInPictureParams.Builder().setAspectRatio(android.util.Rational(16, 9)).build()
            )
            true
        } catch (e: Exception) { false }
    }

    override fun onStart() {
        super.onStart(); AppState.foreground = true
        AccountSync.pull(vm.store) { vm.reloadProfileState() }   // merge what other devices saved
    }
    override fun onStop() {
        super.onStop(); AppState.foreground = false
        AccountSync.pushNow(vm.store)
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (vm.screen == Screen.Player) enterPip()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        vm.inPip = isInPictureInPictureMode
    }

    /** True full-screen: hides status + navigation bars (swipe from the edge shows them briefly). */
    private fun hideSystemBars() {
        val c = WindowInsetsControllerCompat(window, window.decorView)
        c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        c.hide(WindowInsetsCompat.Type.systemBars())
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= 28) {
            val lp = window.attributes
            lp.layoutInDisplayCutoutMode =
                if (Build.VERSION.SDK_INT >= 30) android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                else android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            window.attributes = lp
        }
        hideSystemBars()
        Recorder.ensureChannel(this)
        if (Build.VERSION.SDK_INT >= 33) runCatching { notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS) }
        setContent { AppTheme { App(vm) } }
        if (savedInstanceState == null) WatchNext.urlFrom(intent)?.let { vm.resumeFromWatchNext(it) }
        else vm.restoreAfterKill(savedInstanceState.getString("rs_tab"), savedInstanceState.getStringArray("rs_detail"))
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("rs_tab", vm.tab.name)
        vm.detail?.let { outState.putStringArray("rs_detail", arrayOf(it.name, it.url, it.logo.orEmpty(), it.group)) }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        WatchNext.urlFrom(intent)?.let { vm.resumeFromWatchNext(it) }
    }

    /**
     * Some TV remotes send ESC (or DEL) instead of KEYCODE_BACK. Those keys never reach the Compose
     * BackHandlers, so Back appeared dead — especially inside the player menus. Translate them to the
     * normal Back dispatcher. Backspace/Delete are only translated in the player so text fields keep working.
     */
    // Intentional Activity override: translate remote-specific Back keys into Android Back handling.
    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_UP) {
            val backLike = event.keyCode == KeyEvent.KEYCODE_ESCAPE ||
                (vm.screen == Screen.Player &&
                    (event.keyCode == KeyEvent.KEYCODE_DEL || event.keyCode == KeyEvent.KEYCODE_FORWARD_DEL))
            if (backLike) {
                onBackPressedDispatcher.onBackPressed()
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }
}

@Composable
fun App(vm: AppViewModel) {
    // First launch of the process with a playlist configured: logo + loading screen, then a cross-fade into the app.
    // (Setup, a Watch Next resume straight into the player and later re-entries skip it.)
    val showSplash = !vm.splashDone && vm.screen != Screen.Setup && vm.screen != Screen.Player
    androidx.compose.animation.Crossfade(targetState = showSplash, animationSpec = androidx.compose.animation.core.tween(450), label = "splashFade") { splash ->
        if (splash) SplashScreen(vm) else AppContent(vm)
    }
}

@Composable
private fun AppContent(vm: AppViewModel) {
    // Video screens use every pixel (even under the camera notch); the rest keep clear of the notch and the keyboard.
    val full = vm.screen == Screen.Player || vm.screen == Screen.MultiView
    // Home and Detail bleed their artwork under the notch; their foreground content applies the cut-out padding itself (edgePad).
    val edge = vm.screen == Screen.Main || vm.screen == Screen.Detail
    Box(
        Modifier.fillMaxSize().appBackground()
            .then(
                when {
                    full -> Modifier
                    edge -> Modifier.imePadding()
                    else -> Modifier.windowInsetsPadding(WindowInsets.displayCutout).imePadding()
                }
            )
    ) {
        when (vm.screen) {
            Screen.Setup -> SetupScreen(vm)
            Screen.Profiles -> ProfilesScreen(vm)
            Screen.Main -> MainScreen(vm)
            Screen.Player -> PlayerScreen(vm)
            Screen.Detail -> DetailScreen(vm)
            Screen.MultiView -> MultiViewScreen(vm)
            Screen.Settings -> SettingsScreen(vm)
        }
        Overlays(vm)
    }
}
