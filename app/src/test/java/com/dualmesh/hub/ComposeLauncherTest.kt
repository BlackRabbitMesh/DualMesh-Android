package com.dualmesh.hub

import org.junit.Assert.assertEquals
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
}
