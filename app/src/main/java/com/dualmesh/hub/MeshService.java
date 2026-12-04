package com.dualmesh.hub;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.os.IBinder;

import org.json.JSONObject;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public class MeshService extends Service {
    static final String ACTION_SYNC = "com.dualmesh.hub.SYNC";
    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor();
    private volatile boolean running;
    private long delay = 3, nextDiscovery;
    private NotificationManager notifications;

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        String origin = currentOrigin();
        if (!allowed(origin)) {
            stop("Background connection stopped");
            return START_NOT_STICKY;
        }
        if (running) return START_STICKY;
        notifications = getSystemService(NotificationManager.class);
        notifications.createNotificationChannel(new NotificationChannel("connection", "Mesh connection", NotificationManager.IMPORTANCE_LOW));
        notifications.createNotificationChannel(new NotificationChannel("messages", "Mesh messages", NotificationManager.IMPORTANCE_DEFAULT));
        startForeground(2, notification("connection", "DualMesh HUB", "Listening for mesh messages").setOngoing(true).build());
        running = true;
        ((HubApplication)getApplication()).getHotspot().background(true);
        worker.execute(this::poll);
        return START_STICKY;
    }

    private Notification.Builder notification(String channel, String title, String text) {
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, ComposeActivity.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Builder(this, channel).setSmallIcon(android.R.drawable.stat_notify_chat)
                .setContentTitle(title).setContentText(text).setContentIntent(open);
    }

    JSONObject request(String origin, String path) throws Exception {
        return HubClient.request(origin, path, "GET", null);
    }

    private String currentOrigin() {
        return getSharedPreferences("hub", 0).getString("url", HubClient.DEFAULT_ORIGIN);
    }

    private boolean originChanged(String origin) {
        return !origin.equals(currentOrigin());
    }

    private boolean allowed(String origin) {
        return getSharedPreferences("hub", 0).getBoolean("mesh_enabled", true)
                && !HubClient.deviceCredential.apply(origin).isEmpty();
    }

    boolean allowedForTest() { return allowed(currentOrigin()); }

    private void stop(String status) {
        running = false;
        getSharedPreferences("hub", 0).edit().putString("mesh_status", status).apply();
        stopSelf();
    }

    void pollOnceForTest() {
        running = true;
        nextDiscovery = Long.MAX_VALUE;
        poll();
    }

    private void poll() {
        boolean success = true;
        String origin = currentOrigin();
        if (!allowed(origin)) {
            stop("Background connection stopped");
            return;
        }
        if (notifications == null) notifications = getSystemService(NotificationManager.class);
        HubStore store = HubStore.get(this);
        boolean checkDiscovery=android.os.SystemClock.elapsedRealtime()>=nextDiscovery;
        if(checkDiscovery)nextDiscovery=android.os.SystemClock.elapsedRealtime()+30_000;
        for (String radio : HubClient.NETWORKS) {
            if (!running || originChanged(origin) || !allowed(origin)) return;
            String scope = origin + "|" + radio;
            try {
                for (int pages = 0; running && pages < 5; pages++) {
                    long cursor = store.cursor(scope);
                    String path = "/api/sync/" + radio + "?watch=" + store.pendingIds(scope);
                    if (cursor >= 0) path += "&after=" + cursor;
                    JSONObject response = request(origin, path);
                    if (!running || originChanged(origin) || !allowed(origin)) return;
                    for (JSONObject message : store.apply(scope, response, true)) {
                        if(message.optString("event_type").startsWith("channel")){
                            JSONObject payload=new JSONObject(message.optString("payload","{}"));
                            String address=Conversations.address(payload.optString("channel_idx"),payload.optInt("channel_generation"));
                            if(getSharedPreferences("hub",0).getBoolean("channel:"+scope+"|"+address+"|mute",false))continue;
                        }else if(message.optString("event_type").startsWith("contact")){
                            JSONObject payload=new JSONObject(message.optString("payload","{}"));
                            String key=Conversations.resolveKey(store.contacts(scope),payload.optString("public_key",payload.optString("pubkey_prefix")));
                            if(getSharedPreferences("hub",0).getBoolean("direct:"+scope+"|"+key+"|mute",false))continue;
                        }
                        notifications.notify(scope, (int) message.getLong("id"),
                                notification("messages", "New message · " + radio, "Open DualMesh to read")
                                        .setVisibility(Notification.VISIBILITY_PRIVATE).setAutoCancel(true).build());
                    }
                    if (cursor < 0 || !response.getBoolean("more")) break;
                }
                if(checkDiscovery&&running) discoveredNotifications(origin,radio);
            } catch (Exception error) {
                success = false;
                android.util.Log.w("DualMesh", "Sync failed for " + radio, error);
            }
            if (originChanged(origin)) return;
        }
        if (!running || !allowed(origin)) return;
        if (!originChanged(origin)) {
            sendBroadcast(new Intent(ACTION_SYNC).setPackage(getPackageName()));
            getSharedPreferences("hub", 0).edit().putString("mesh_status", success ? "Connected to Pi" : "Reconnecting to Pi").apply();
            delay = success ? 3 : Math.min(30, delay * 2);
            try {
                worker.schedule(this::poll, delay, TimeUnit.SECONDS);
            } catch (java.util.concurrent.RejectedExecutionException ignored) {
                // Service was stopped while the request completed.
            }
        }
    }

    private void discoveredNotifications(String origin,String radio){
        try{
            org.json.JSONArray channels=request(origin,"/api/discovery/"+radio).getJSONArray("channels");
            if (originChanged(origin)) return;
            android.content.SharedPreferences state=getSharedPreferences("discovery-notifications",MODE_PRIVATE);
            android.content.SharedPreferences.Editor edit=state.edit();
            for(int i=0;i<channels.length();i++){
                JSONObject channel=channels.getJSONObject(i);
                String title=channel.getString("name");
                // Public already has an ordinary message notification when configured on the radio.
                if(title.equals("Public"))continue;
                String key=origin+"|"+radio+"|"+title;
                int current=channel.getInt("messages"),previous=state.getInt(key,-1);
                edit.putInt(key,current);
                if(channel.optInt("muted",1)==0&&previous>=0&&current>previous){
                    notifications.notify("discovery:"+key,0,notification("messages",radio+" · "+title,
                            (current-previous)+" new observations").setVisibility(Notification.VISIBILITY_PRIVATE).setAutoCancel(true).build());
                }
            }
            edit.apply();
        }catch(Exception ignored){ /* Older Pi versions have no discovery endpoint. */ }
    }

    @Override public void onDestroy() {
        ((HubApplication)getApplication()).getHotspot().background(false);
        running = false;
        worker.shutdownNow();
        getSharedPreferences("hub", 0).edit().putString("mesh_status", "Background connection stopped").apply();
        super.onDestroy();
    }
}
