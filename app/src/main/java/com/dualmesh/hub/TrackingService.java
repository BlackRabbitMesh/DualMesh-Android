package com.dualmesh.hub;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.database.Cursor;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.IBinder;

import org.json.JSONObject;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** Foreground GPS uploader. Queued fixes are posted through the same hardened client as mesh traffic. */
public final class TrackingService extends Service implements LocationListener {
    private LocationManager locationManager;
    private ScheduledExecutorService worker;
    private volatile boolean running;
    private String origin;
    private String queueEndpoint;
    private int sent;

    void status(String value) {
        getSharedPreferences("hub", 0).edit().putString("status", value).apply();
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        openOrCreateDatabase("gpsqueue", 0, null).execSQL(
                "CREATE TABLE IF NOT EXISTS queue(id INTEGER PRIMARY KEY, body TEXT NOT NULL)");
        locationManager = (LocationManager) getSystemService(LOCATION_SERVICE);
    }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        if (running) return START_NOT_STICKY;
        NotificationManager notifications = getSystemService(NotificationManager.class);
        notifications.createNotificationChannel(new NotificationChannel(
                "gps", "Mapping GPS", NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, ComposeActivity.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        startForeground(1, new Notification.Builder(this, "gps")
                .setContentTitle("DualMesh HUB")
                .setContentText("Background GPS tracking active")
                .setSmallIcon(android.R.drawable.ic_menu_mylocation)
                .setContentIntent(open).setOngoing(true).build());
        origin = getSharedPreferences("hub", 0).getString("url", HubClient.DEFAULT_ORIGIN);
        queueEndpoint = origin + "/api/gps";
        android.database.sqlite.SQLiteDatabase db = openOrCreateDatabase("gpsqueue", 0, null);
        if (!queueEndpoint.equals(getSharedPreferences("hub", 0).getString("gps_queue_endpoint", queueEndpoint))) {
            db.delete("queue", null, null);
        }
        getSharedPreferences("hub", 0).edit().putString("gps_queue_endpoint", queueEndpoint).apply();
        running = true;
        ((HubApplication)getApplication()).getHotspot().tracking(true);
        worker = Executors.newSingleThreadScheduledExecutor();
        try {
            locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000, 0, this);
            status("Waiting for GPS fix");
        } catch (Exception error) {
            status("GPS unavailable: " + error.getMessage());
            stopSelf();
            return START_NOT_STICKY;
        }
        worker.scheduleWithFixedDelay(this::flush, 0, 1, TimeUnit.SECONDS);
        return START_NOT_STICKY;
    }

    @Override public void onLocationChanged(Location location) {
        if (!running) return;
        try {
            JSONObject fix = new JSONObject()
                    .put("timestamp", location.getTime())
                    .put("latitude", location.getLatitude())
                    .put("longitude", location.getLongitude())
                    .put("accuracy", location.getAccuracy());
            if (location.hasSpeed()) fix.put("speed", location.getSpeed());
            if (location.hasBearing()) fix.put("heading", location.getBearing());
            android.content.ContentValues row = new android.content.ContentValues();
            row.put("body", fix.toString());
            openOrCreateDatabase("gpsqueue", 0, null).insertOrThrow("queue", null, row);
        } catch (Exception error) {
            status("GPS storage error: " + error.getMessage());
        }
    }

    void flush() {
        android.database.sqlite.SQLiteDatabase db = openOrCreateDatabase("gpsqueue", 0, null);
        try {
            for (int count = 0; count < 30 && running; count++) {
                long id;
                String body;
                try (Cursor cursor = db.rawQuery("SELECT id,body FROM queue ORDER BY id LIMIT 1", null)) {
                    if (!cursor.moveToFirst()) return;
                    id = cursor.getLong(0);
                    body = cursor.getString(1);
                }
                if (HubClient.staleFix(new JSONObject(body).optLong("timestamp"), System.currentTimeMillis())) {
                    db.delete("queue", "id=?", new String[]{Long.toString(id)});
                    continue;
                }
                // Re-read the origin so a Pi address change does not keep posting to a stale host.
                String current = getSharedPreferences("hub", 0).getString("url", HubClient.DEFAULT_ORIGIN);
                if (!current.equals(origin)) {
                    origin = current;
                    queueEndpoint = origin + "/api/gps";
                    db.delete("queue", null, null);
                    getSharedPreferences("hub", 0).edit().putString("gps_queue_endpoint", queueEndpoint).apply();
                    return;
                }
                HubClient.request(origin, "/api/gps", "POST", new JSONObject(body));
                db.delete("queue", "id=?", new String[]{Long.toString(id)});
                sent++;
                if (running) status("GPS active · Sent " + sent + " positions");
            }
        } catch (Exception error) {
            if (running) status("GPS buffering · " + error.getClass().getSimpleName() + ": " + error.getMessage());
        }
    }

    @Override public void onDestroy() {
        ((HubApplication)getApplication()).getHotspot().tracking(false);
        running = false;
        if (locationManager != null) locationManager.removeUpdates(this);
        if (worker != null) worker.shutdownNow();
        status("Tracking stopped");
        stopForeground(true);
        super.onDestroy();
    }

    @Override public void onProviderDisabled(String provider) { }
    @Override public void onProviderEnabled(String provider) { }
    @Override public void onStatusChanged(String provider, int status, android.os.Bundle extras) { }
}
