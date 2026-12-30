package com.messages.app.security

import android.content.Intent
import android.os.Looper
import android.os.SystemClock
import com.messages.app.MainActivity
import com.messages.app.ui.secret.SecretSession
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SecretRelockTest {

    @After
    fun tearDown() {
        SecretSession.lock()
    }

    @Test
    fun `onPause alone keeps SecretSession unlocked while onUserLeaveHint and ACTION_SCREEN_OFF lock immediately`() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).create().start().resume()
        try {
            val activity = controller.get()

            SecretSession.unlock()
            controller.pause()
            assertTrue("onPause alone must not lock SecretSession", SecretSession.unlocked)

            controller.resume()
            SecretSession.unlock()
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().callActivityOnUserLeaving(activity)
            assertFalse("onUserLeaveHint must lock SecretSession immediately", SecretSession.unlocked)

            SecretSession.unlock()
            activity.sendBroadcast(Intent(Intent.ACTION_SCREEN_OFF))
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertFalse("ACTION_SCREEN_OFF must lock SecretSession immediately", SecretSession.unlocked)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun `ACTION_SCREEN_OFF receiver is unregistered on destroy`() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).create().start().resume()
        val activity = controller.get()
        controller.pause().stop().destroy()

        SecretSession.unlock()
        activity.sendBroadcast(Intent(Intent.ACTION_SCREEN_OFF))
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertTrue("Destroyed activity must have unregistered screen-off receiver", SecretSession.unlocked)
    }

    @Test
    fun `own picker exemption survives leave and stop then clears on return so next HOME locks`() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).create().start().resume()
        try {
            val activity = controller.get()
            SecretSession.unlock()
            SecretSession.beginExternalPicker()

            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().callActivityOnUserLeaving(activity)
            controller.pause().stop()
            assertTrue("In-flight own picker must keep SecretSession unlocked across leave and stop", SecretSession.unlocked)

            // Returning from picker (result or cancel): activity restarts and resumes.
            controller.start().resume()
            assertTrue("Returning from own picker must remain unlocked", SecretSession.unlocked)
            assertEquals("Picker exemption must be cleared once returned", 0L, SecretSession.externalPickerArmedAtMs)

            // Subsequent HOME must lock immediately again.
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().callActivityOnUserLeaving(activity)
            assertFalse("HOME after picker return must lock SecretSession immediately", SecretSession.unlocked)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun `ACTION_SCREEN_OFF while own picker is open locks immediately and clears exemption`() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).create().start().resume()
        try {
            val activity = controller.get()
            SecretSession.unlock()
            SecretSession.beginExternalPicker()

            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().callActivityOnUserLeaving(activity)
            controller.pause().stop()
            assertTrue(SecretSession.unlocked)

            activity.sendBroadcast(Intent(Intent.ACTION_SCREEN_OFF))
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertFalse("ACTION_SCREEN_OFF while picker open must lock immediately", SecretSession.unlocked)
            assertEquals("ACTION_SCREEN_OFF must clear picker exemption", 0L, SecretSession.externalPickerArmedAtMs)

            // Returning after screen-off must stay locked.
            controller.start().resume()
            assertFalse("Returning after screen-off during picker must remain locked", SecretSession.unlocked)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun `expired picker exemption locks on start and locked session cannot arm exemption`() {
        SecretSession.lock()
        SecretSession.beginExternalPicker(nowMs = 1_000L)
        assertEquals("Locked session must never arm picker exemption", 0L, SecretSession.externalPickerArmedAtMs)

        val controller = Robolectric.buildActivity(MainActivity::class.java).create().start().resume()
        try {
            SecretSession.unlock()
            val armedAt = SystemClock.elapsedRealtime()
            SecretSession.beginExternalPicker(nowMs = armedAt)

            controller.pause().stop()
            ShadowSystemClock.advanceBy(Duration.ofMillis(SecretSession.EXTERNAL_PICKER_TIMEOUT_MS + 1_000L))
            controller.start()
            assertFalse("Expired picker exemption must lock on return", SecretSession.unlocked)
            assertEquals(0L, SecretSession.externalPickerArmedAtMs)
        } finally {
            controller.pause().stop().destroy()
        }
    }
}
