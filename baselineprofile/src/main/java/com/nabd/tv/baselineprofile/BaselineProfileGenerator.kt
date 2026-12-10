package com.nabd.tv.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Records which code runs while jolo starts and while the viewer moves around with the remote, so that code is compiled
 * ahead of time on install (faster start, no jank on the first scrolls).
 *
 * Without a provider login the app opens on the setup screen. When the workflow passes an M3U playlist url
 * (instrumentation argument `m3u`), the journey logs in with it and also walks the home screen, the lists and the player.
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {
    @get:Rule
    val rule = BaselineProfileRule()

    private val pkg = "com.jolo.tv"

    @Test
    fun startupAndBrowse() = rule.collect(packageName = pkg, includeInStartupProfile = true) {
        pressHome()
        startActivityAndWait()
        device.wait(Until.hasObject(By.pkg(pkg).depth(0)), 10_000)
        device.waitForIdle()

        val m3u = InstrumentationRegistry.getArguments().getString("m3u").orEmpty()
        if (m3u.isNotBlank()) {
            // Setup screen: pick the M3U option if it is offered, type the playlist url, confirm.
            device.findObject(By.textContains("M3U"))?.click()
            device.waitForIdle()
            device.findObject(By.clazz("android.widget.EditText"))?.let { it.text = m3u }
            device.pressEnter()
            device.wait(Until.gone(By.clazz("android.widget.EditText")), 60_000)
            device.waitForIdle()
        }

        // Remote-style navigation: rows down, cards to the right, then back up.
        repeat(5) { device.pressDPadDown(); device.waitForIdle() }
        repeat(6) { device.pressDPadRight(); device.waitForIdle() }
        repeat(5) { device.pressDPadUp(); device.waitForIdle() }
        if (m3u.isNotBlank()) {
            // Open whatever is focused (a channel), let the player start, then go back.
            device.pressDPadCenter()
            Thread.sleep(6_000)
            device.pressDPadUp(); device.waitForIdle()   // zap
            Thread.sleep(3_000)
            device.pressBack(); device.waitForIdle()
        }
    }
}
