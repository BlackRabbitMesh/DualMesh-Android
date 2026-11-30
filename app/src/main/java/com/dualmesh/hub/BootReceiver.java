package com.dualmesh.hub;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

/** Restores background messaging only for a paired device that still enables it. */
public class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        String action = intent == null ? null : intent.getAction();
        if (!Intent.ACTION_BOOT_COMPLETED.equals(action) && !Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) return;
        SharedPreferences prefs = context.getSharedPreferences("hub", 0);
        String origin = prefs.getString("url", HubClient.DEFAULT_ORIGIN);
        if (!prefs.getBoolean("mesh_enabled", true) || HubClient.deviceCredential.apply(origin).isEmpty()) return;
        try {
            context.startForegroundService(new Intent(context, MeshService.class));
        } catch (RuntimeException error) {
            android.util.Log.w("DualMesh", "Could not restore background messaging", error);
        }
    }
}
