package com.hriyaan.photostorage.ui

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiScrollable
import androidx.test.uiautomator.UiSelector
import androidx.test.uiautomator.Until
import java.util.regex.Pattern
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SettingsLoginFlowUiTest {

    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private val packageName = "com.hriyaan.photostorage"
    private val timeout = 20000L

    @Before
    fun setup() {
        grantPermission("android.permission.READ_MEDIA_IMAGES")
        grantPermission("android.permission.READ_MEDIA_VIDEO")
        grantPermission("android.permission.POST_NOTIFICATIONS")
    }

    private fun grantPermission(permission: String) {
        device.executeShellCommand("pm grant $packageName $permission")
    }

    @Test
    fun loginWithTest0307AndSignOut() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val intent = context.packageManager.getLaunchIntentForPackage(packageName)!!
            .apply { addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK) }
        context.startActivity(intent)

        assertTrue(
            "Login button not shown",
            device.wait(Until.hasObject(By.text("Login with test0307 Bucket")), timeout)
        )
        device.findObject(By.text("Login with test0307 Bucket")).click()

        assertTrue(
            "Gallery not shown",
            device.wait(Until.hasObject(By.text("Photo Backup")), timeout)
        )

        device.findObject(By.desc("More options")).click()

        assertTrue(
            "Settings not shown in menu",
            device.wait(Until.hasObject(By.text("Settings")), timeout)
        )
        device.findObject(By.text("Settings")).click()

        assertTrue(
            "Auto-upload not visible - Settings may have crashed",
            device.wait(Until.hasObject(By.text("Auto-upload")), timeout)
        )

        // Scroll down to the Account section and sign out.
        val signOutPattern = Pattern.compile("Sign out", Pattern.CASE_INSENSITIVE)
        val scrollable = UiScrollable(UiSelector().className("android.widget.ScrollView"))
        repeat(20) {
            if (device.wait(Until.hasObject(By.text(signOutPattern)), 500)) return@repeat
            scrollable.scrollForward()
        }
        device.findObject(By.text(signOutPattern)).click()

        // Confirm the sign-out dialog.
        assertTrue(
            "Sign-out confirmation dialog not shown",
            device.wait(Until.hasObject(By.textContains("Sign out of B2")), timeout)
        )
        device.findObject(By.text(signOutPattern)).click()

        // Verify we are back at the onboarding screen.
        assertTrue(
            "Login button not shown after sign out",
            device.wait(Until.hasObject(By.text("Login with test0307 Bucket")), timeout)
        )
    }
}
