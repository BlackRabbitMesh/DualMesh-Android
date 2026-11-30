package com.dualmesh.hub;

import android.app.Application;
import android.content.Intent;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class BootReceiverTest {
    private static final String ORIGIN = "https://paired-boot.example:8443";

    @After public void resetCredential() {
        HubClient.deviceCredential = origin -> "";
    }

    private void credential(String token) {
        HubClient.deviceCredential = origin -> origin.equals(ORIGIN) ? token : "";
    }

    @Test public void pairedAndEnabledDeviceRestoresBackgroundMessaging() {
        Application app = RuntimeEnvironment.getApplication();
        app.getSharedPreferences("hub", 0).edit().putString("url", ORIGIN).putBoolean("mesh_enabled", true).apply();
        credential("device-token");

        new BootReceiver().onReceive(app, new Intent(Intent.ACTION_BOOT_COMPLETED));

        Intent started = Shadows.shadowOf(app).getNextStartedService();
        assertEquals(MeshService.class.getName(), started == null ? null : started.getComponent().getClassName());
    }

    @Test public void disabledBackgroundMessagingDoesNotStartTheService() {
        Application app = RuntimeEnvironment.getApplication();
        app.getSharedPreferences("hub", 0).edit().putString("url", ORIGIN).putBoolean("mesh_enabled", false).apply();
        credential("device-token");

        new BootReceiver().onReceive(app, new Intent(Intent.ACTION_BOOT_COMPLETED));

        assertNull(Shadows.shadowOf(app).getNextStartedService());
    }

    @Test public void unpairedDeviceDoesNotStartTheService() {
        Application app = RuntimeEnvironment.getApplication();
        app.getSharedPreferences("hub", 0).edit().putString("url", ORIGIN).putBoolean("mesh_enabled", true).apply();
        credential("");

        new BootReceiver().onReceive(app, new Intent(Intent.ACTION_MY_PACKAGE_REPLACED));

        assertNull(Shadows.shadowOf(app).getNextStartedService());
    }

    @Test public void unrelatedBroadcastDoesNotStartTheService() {
        Application app = RuntimeEnvironment.getApplication();
        app.getSharedPreferences("hub", 0).edit().putString("url", ORIGIN).putBoolean("mesh_enabled", true).apply();
        credential("device-token");

        new BootReceiver().onReceive(app, new Intent(Intent.ACTION_TIME_TICK));

        assertNull(Shadows.shadowOf(app).getNextStartedService());
    }
}
