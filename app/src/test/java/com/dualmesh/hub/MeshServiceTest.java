package com.dualmesh.hub;

import android.app.Application;
import android.content.ContentValues;
import android.database.sqlite.SQLiteDatabase;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class MeshServiceTest {
    public static final class OriginChangingService extends MeshService {
        int requests;

        @Override
        JSONObject request(String origin, String path) throws org.json.JSONException {
            requests++;
            if (requests == 1) {
                getSharedPreferences("hub", 0).edit()
                        .putString("url", "https://changed-origin.example").apply();
            }
            return new JSONObject()
                    .put("events", new JSONArray().put(new JSONObject()
                            .put("id", 7).put("event_type", "text").put("payload", "{}")))
                    .put("outgoing", new JSONArray())
                    .put("pending", new JSONArray())
                    .put("online", true)
                    .put("contacts", new JSONArray())
                    .put("more", false);
        }
    }

    @Test
    public void originChangeAbortsPollBeforeApplyingStaleResponse() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        String origin = "https://stale-origin.example";
        app.getSharedPreferences("hub", 0).edit()
                .putString("url", origin)
                .putString("mesh_status", "unchanged")
                .apply();

        String scope = origin + "|USA";
        ContentValues cursor = new ContentValues();
        cursor.put("scope", scope);
        cursor.put("cursor", 6);
        cursor.put("online", 1);
        cursor.put("checked", System.currentTimeMillis());
        cursor.put("contacts", "[]");
        HubStore store = HubStore.get(app);
        store.getWritableDatabase().insertWithOnConflict(
                "sync", null, cursor, SQLiteDatabase.CONFLICT_REPLACE);

        OriginChangingService service = Robolectric.buildService(OriginChangingService.class).create().get();
        service.pollOnceForTest();

        assertEquals(1, service.requests);
        assertTrue(store.messages(scope, "in", 0, 100).isEmpty());
        assertEquals("unchanged", app.getSharedPreferences("hub", 0).getString("mesh_status", null));
    }
}
