package com.amberwave.player

import android.app.Activity
import android.app.role.RoleManager
import android.content.Intent
import android.os.SystemClock
import androidx.navigation.fragment.NavHostFragment
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import androidx.test.uiautomator.UiDevice
import com.amberwave.player.glass.GlassSdk
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Real SDK navigation, restricted to emulators; no attribution or ad configuration is changed. */
@RunWith(AndroidJUnit4::class)
class HomeLauncherBackTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)
    private val homeClasses by lazy {
        app.packageManager.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setPackage(app.packageName), 0,
        ).map { it.activityInfo.name }.toSet()
    }

    @Test fun skippedSetupBackOpensOwnDesktopWithoutChangingDefaultAndCanRepeat() = session { scenario ->
        assertFalse(app.getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_HOME))
        repeat(2) {
            backToDesktop()
            scenario.onActivity { activity ->
                assertFalse("Content must remain available", activity.isFinishing)
                assertFalse(GlassSdk.isDefaultLauncherSettingsPending())
            }
            assertFalse(app.getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_HOME))
            reopenContent()
        }
    }

    @Test fun childBackReturnsToContentBeforeDesktop() = session { scenario ->
        scenario.onActivity { it.navigator.openSettings() }
        awaitDestination(R.id.dest_settings)
        device.pressBack()
        awaitDestination(R.id.dest_home)
        assertFalse(desktopVisible())
        // Toolbar navigation uses the same Router, and must preserve the home destination.
        scenario.onActivity { it.navigator.openSettings() }
        awaitDestination(R.id.dest_settings)
        scenario.onActivity { it.onSupportNavigateUp() }
        awaitDestination(R.id.dest_home)
        backToDesktop()
    }

    @Test fun recreatedHomeBackStillOpensOwnDesktop() = session { scenario ->
        scenario.recreate()
        awaitDestination(R.id.dest_home)
        backToDesktop()
    }

    @Test fun alreadyDefaultBackStillOpensOwnDesktop() = session { _ ->
        device.executeShellCommand("cmd role add-role-holder --user 0 android.app.role.HOME ${app.packageName}")
        await("HOME role not granted") {
            app.getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_HOME)
        }
        reopenContent()
        backToDesktop()
        assertTrue(app.getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_HOME))
    }

    private fun backToDesktop() {
        awaitDestination(R.id.dest_home)
        device.pressBack()
        await("Back did not open our launcher desktop") { desktopVisible() }
        assertEquals(app.packageName, device.currentPackageName)
    }

    private fun reopenContent() {
        instrumentation.runOnMainSync {
            app.startActivity(Intent(app, HostActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        }
        awaitDestination(R.id.dest_home)
    }

    private fun awaitDestination(destination: Int) = await("Content destination $destination did not resume") {
        var found = false
        instrumentation.runOnMainSync {
            found = resumed().filterIsInstance<HostActivity>().any { activity ->
                val host = activity.supportFragmentManager.findFragmentById(R.id.navHost) as? NavHostFragment
                activity.hasWindowFocus() && host?.navController?.currentDestination?.id == destination
            }
        }
        found
    }

    private fun desktopVisible(): Boolean {
        var found = false
        instrumentation.runOnMainSync {
            found = resumed().any { it.javaClass.name in homeClasses && it.hasWindowFocus() }
        }
        return found
    }

    private fun resumed(): List<Activity> =
        ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).toList()

    private fun holders(): List<String> {
        val block = requireNotNull(Regex("name=android\\.app\\.role\\.HOME([^}]*)")
            .find(device.executeShellCommand("dumpsys role"))).groupValues[1]
        return Regex("holders=([^\\n]+)").find(block)?.groupValues?.get(1)?.trim()
            ?.split(Regex("[,\\s]+"))?.filter(String::isNotEmpty) ?: emptyList()
    }

    private fun session(test: (ActivityScenario<HostActivity>) -> Unit) {
        check(device.executeShellCommand("getprop ro.kernel.qemu").trim() == "1") { "Emulator only" }
        val original = holders()
        try {
            device.executeShellCommand("cmd role clear-role-holders --user 0 android.app.role.HOME")
            instrumentation.runOnMainSync { app.packageManager.clearPackagePreferredActivities(app.packageName) }
            ActivityScenario.launch(HostActivity::class.java).use(test)
        } finally {
            instrumentation.runOnMainSync {
                resumed().filter { it.packageName == app.packageName }.forEach(Activity::finish)
            }
            device.executeShellCommand("cmd role clear-role-holders --user 0 android.app.role.HOME")
            instrumentation.runOnMainSync { app.packageManager.clearPackagePreferredActivities(app.packageName) }
            original.forEach { holder ->
                check(holder.matches(Regex("[a-zA-Z0-9_.]+")))
                device.executeShellCommand("cmd role add-role-holder --user 0 android.app.role.HOME $holder")
            }
            assertEquals("Restore HOME role", original, holders())
        }
    }

    private fun await(message: String, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 15_000
        while (SystemClock.uptimeMillis() < deadline) {
            if (condition()) return
            SystemClock.sleep(100)
        }
        fail(message)
    }
}
