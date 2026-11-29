package com.dualmesh.hub;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

final class HubStore extends SQLiteOpenHelper {
    private static HubStore instance;

    static synchronized HubStore get(Context context) {
        if (instance == null) instance = new HubStore(context.getApplicationContext());
        return instance;
    }

    private HubStore(Context context) {
        super(context, "dualmesh-history.db", null, 3);
    }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE messages(scope TEXT, direction TEXT, id INTEGER, body TEXT, PRIMARY KEY(scope,direction,id))");
        db.execSQL("CREATE TABLE sync(scope TEXT PRIMARY KEY, cursor INTEGER, online INTEGER, checked INTEGER, contacts TEXT)");
        createUnread(db);
        createChannels(db);
    }

    private void createUnread(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE unread(scope TEXT, id INTEGER, PRIMARY KEY(scope,id))");
    }

    private void createChannels(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE radio_channels(scope TEXT PRIMARY KEY, contents TEXT NOT NULL)");
    }

    JSONArray channels(String scope) throws JSONException {
        try (Cursor rows=getReadableDatabase().rawQuery("SELECT contents FROM radio_channels WHERE scope=?",new String[]{scope})){
            return rows.moveToFirst()?new JSONArray(rows.getString(0)):null;
        }
    }

    void saveChannels(String scope,JSONArray channels) {
        ContentValues values=new ContentValues();values.put("scope",scope);values.put("contents",channels.toString());
        getWritableDatabase().insertWithOnConflict("radio_channels",null,values,SQLiteDatabase.CONFLICT_REPLACE);
    }

    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2) createUnread(db);
        if (oldVersion < 3) createChannels(db);
    }

    long cursor(String scope) {
        try (Cursor rows = getReadableDatabase().rawQuery("SELECT cursor FROM sync WHERE scope=?", new String[]{scope})) {
            return rows.moveToFirst() ? rows.getLong(0) : -1;
        }
    }

    boolean online(String scope) {
        try (Cursor rows = getReadableDatabase().rawQuery("SELECT online,checked FROM sync WHERE scope=?", new String[]{scope})) {
            return rows.moveToFirst() && rows.getInt(0) != 0 && System.currentTimeMillis() - rows.getLong(1) < 25_000;
        }
    }

    JSONArray contacts(String scope) throws JSONException {
        try (Cursor rows = getReadableDatabase().rawQuery("SELECT contacts FROM sync WHERE scope=?", new String[]{scope})) {
            return rows.moveToFirst() ? new JSONArray(rows.getString(0)) : new JSONArray();
        }
    }

    List<JSONObject> messages(String scope, String direction, long before, int limit) throws JSONException {
        List<JSONObject> messages = new ArrayList<>();
        SQLiteDatabase db = getReadableDatabase();
        try (Cursor rows = db.rawQuery("SELECT body FROM messages WHERE scope=? AND direction=? AND (CAST(? AS INTEGER)=0 OR id<?) ORDER BY id DESC LIMIT ?",
                new String[]{scope, direction, Long.toString(before), Long.toString(before), Integer.toString(limit)})) {
            while (rows.moveToNext()) messages.add(new JSONObject(rows.getString(0)));
        }
        return messages;
    }

    List<JSONObject> unread(String scope) throws JSONException {
        List<JSONObject> messages = new ArrayList<>();
        try (Cursor rows = getReadableDatabase().rawQuery(
                "SELECT m.body FROM unread u JOIN messages m ON m.scope=u.scope AND m.id=u.id AND m.direction='in' WHERE u.scope=?",
                new String[]{scope})) {
            while (rows.moveToNext()) messages.add(new JSONObject(rows.getString(0)));
        }
        return messages;
    }

    void markRead(String scope, List<JSONObject> messages) {
        if (messages.isEmpty()) return;
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            for (JSONObject message : messages) {
                db.delete("unread", "scope=? AND id=?", new String[]{scope, Long.toString(message.optLong("id"))});
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    String pendingIds(String scope) throws JSONException {
        StringBuilder ids = new StringBuilder();
        try (Cursor rows = getReadableDatabase().rawQuery("SELECT body FROM messages WHERE scope=? AND direction='out' ORDER BY id DESC", new String[]{scope})) {
            int pending = 0;
            while (rows.moveToNext() && pending < 100) {
                JSONObject message = new JSONObject(rows.getString(0));
                String status = message.getString("status");
                if (status.equals("queued") || status.equals("sending") || status.equals("awaiting ACK")) {
                    if (pending++ > 0) ids.append(',');
                    ids.append(message.getLong("id"));
                }
            }
        }
        return ids.toString();
    }

    void applyPreview(String scope, JSONObject response) throws JSONException {
        apply(scope, response, false, true);
    }

    List<JSONObject> apply(String scope, JSONObject response, boolean forward) throws JSONException {
        return apply(scope, response, forward, false);
    }

    private List<JSONObject> apply(String scope, JSONObject response, boolean forward, boolean preview) throws JSONException {
        List<JSONObject> notices = new ArrayList<>();
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            long previous = cursor(scope);
            long next = Math.max(0, previous);
            JSONArray events = response.getJSONArray("events");
            for (int i = 0; i < events.length(); i++) {
                JSONObject event = events.getJSONObject(i);
                long id = event.getLong("id");
                if (forward) next = Math.max(next, id);
                if (!preview) {
                    boolean inserted = put(db, scope, "in", event, SQLiteDatabase.CONFLICT_IGNORE);
                    if (forward && HubClient.shouldNotify(previous, id, inserted)) {
                        ContentValues unread = new ContentValues();
                        unread.put("scope", scope);
                        unread.put("id", id);
                        db.insertWithOnConflict("unread", null, unread, SQLiteDatabase.CONFLICT_IGNORE);
                        notices.add(event);
                    }
                }
            }
            for (String array : new String[]{"outgoing", "pending"}) {
                JSONArray outgoing = response.getJSONArray(array);
                for (int i = 0; i < outgoing.length(); i++) {
                    put(db, scope, "out", outgoing.getJSONObject(i), SQLiteDatabase.CONFLICT_REPLACE);
                }
            }
            if (forward || preview) {
                if(response.optJSONArray("channels")!=null)saveChannels(scope,response.getJSONArray("channels"));
                ContentValues sync = new ContentValues();
                sync.put("scope", scope);
                sync.put("cursor", preview ? previous : next);
                sync.put("checked", System.currentTimeMillis());
                sync.put("online", response.getBoolean("online"));
                sync.put("contacts", response.getJSONArray("contacts").toString());
                db.insertWithOnConflict("sync", null, sync, SQLiteDatabase.CONFLICT_REPLACE);
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        return notices;
    }

    private boolean put(SQLiteDatabase db, String scope, String direction, JSONObject message, int conflict) throws JSONException {
        ContentValues values = new ContentValues();
        values.put("scope", scope);
        values.put("direction", direction);
        values.put("id", message.getLong("id"));
        values.put("body", message.toString());
        return db.insertWithOnConflict("messages", null, values, conflict) != -1;
    }
}
