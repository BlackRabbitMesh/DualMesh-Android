package com.dualmesh.hub

import android.content.ComponentName
import android.content.pm.PackageManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ComposeLauncherTest {
    @Test fun shippedLauncherResolvesToComposeActivity() {
        val context = RuntimeEnvironment.getApplication()
        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName)
        assertEquals(ComposeActivity::class.java.name, intent?.component?.className)
    }

    @Test fun bootReceiverIsDeclaredWithoutBeingExternallyExported() {
        val context = RuntimeEnvironment.getApplication()
        val receiver = context.packageManager.getReceiverInfo(
            ComponentName(context.packageName, BootReceiver::class.java.name), 0)
        assertFalse(receiver.exported)
        assertEquals(PackageManager.PERMISSION_GRANTED,
            context.packageManager.checkPermission(
                android.Manifest.permission.RECEIVE_BOOT_COMPLETED, context.packageName))
    }
}
