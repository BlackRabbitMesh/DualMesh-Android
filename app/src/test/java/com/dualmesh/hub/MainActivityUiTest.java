package com.dualmesh.hub;

import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.shadows.ShadowDialog;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class MainActivityUiTest {
    private static final String ENDPOINT = "https://127.0.0.1:1";
    private static final String USA = ENDPOINT + "|USA";
    private static final String KEY = "0123456789ab" + "c".repeat(52);
    private SharedPreferences prefs;

    @Before public void seedHistory() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        prefs = context.getSharedPreferences("hub", 0);
        prefs.edit().clear().putString("url", ENDPOINT).putBoolean("asked_notifications", true)
                .putInt("node:" + USA + "|" + KEY, 2).apply();
        HubStore store = HubStore.get(context);
        store.getWritableDatabase().delete("sync", null, null);
        store.getWritableDatabase().delete("messages", null, null);
        store.getWritableDatabase().delete("unread", null, null);
        store.apply(USA, response(new JSONArray().put(message(1,"Before the new interface"))), true);
        store.apply(USA, response(new JSONArray().put(message(2,"New field report"))), true);
    }

    private JSONObject response(JSONArray events) throws Exception {
        JSONObject node = new JSONObject().put("key", KEY).put("name", "Ridge Relay").put("hidden", 0).put("alias", "");
        JSONObject out = new JSONObject().put("id",1).put("kind","channel").put("target","0").put("body","On the mesh")
                .put("status","submitted").put("created",1767434520);
        return new JSONObject().put("events",events).put("outgoing",new JSONArray().put(out))
                .put("pending",new JSONArray()).put("contacts",new JSONArray().put(node)).put("online",true);
    }

    private JSONObject message(long id,String text) throws Exception {
        return new JSONObject().put("id",id).put("event_type","channel_message")
                .put("timestamp","2026-01-03T10:0" + id + ":00Z")
                .put("payload",new JSONObject().put("channel_idx",0).put("text",text).toString());
    }

    @Test @Config(qualifiers = "w320dp-h568dp")
    public void compactInboxChatUnreadAndComposer() {
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class,new Intent()).setup()) {
            MainActivity activity = controller.get();
            View root = activity.findViewById(android.R.id.content);
            layout(root,320,568);
            assertTrue(withDescription(root,"My Nodes").performClick());
            assertNotNull(withText(root,"Packets RX / TX"));
            assertTrue(withDescription(root,"Reception · open packet monitor").performClick());
            assertNotNull(withText(root,"Live Traffic"));
            assertNotNull(withHint(root,"Search packets"));
            assertTrue(withDescription(root,"Chats").performClick());
            layout(root,320,568);
            assertNotNull(withDescription(root,"1 unread"));
            assertTrue(withDescription(root,"Public, New field report").performClick());
            layout(root,320,568);
            EditText composer = (EditText)withDescription(root,"Message composer");
            View send = withDescription(root,"Send message");
            assertTrue(composer.getBottom()>composer.getTop());
            assertTrue(send.getRight() <= ((View)send.getParent()).getWidth());
            assertFalse(send.isEnabled());
            composer.setText("é".repeat(61));
            assertNotNull(withText(root,"61 chars · 122/120 bytes"));
            assertFalse(send.isEnabled());
            composer.setText("Updates");
            assertTrue(send.isEnabled());
            assertNotNull(withText(root,"New field report"));
            assertTrue(y(withText(root,"Before the new interface")) < y(withText(root,"New field report")));
            assertTrue(y(composer)>y(withText(root,"New field report")));
            layout(root,320,335);
            assertTrue(composer.getHeight() > 0);
            assertTrue(y(composer) + composer.getHeight() <= root.getHeight());
            activity.onBackPressed();
            assertNotNull(withText(root,"Private conversations"));
            assertNull(withDescription(root,"1 unread"));
            assertNotNull(withText(root,"Show all channels"));
            assertTrue(withText(root,"Show all channels").performClick());
            assertNotNull(withText(root,"Channel 7"));
            assertTrue(withDescription(root,"Search conversations").performClick());
            EditText search = withHint(root,"Search conversations");
            search.setText("field report");
            assertNull(withText(root,"Channel 7"));
            assertTrue(withDescription(root,"Public, New field report").performClick());
            assertEquals("Updates",((EditText)withDescription(root,"Message composer")).getText().toString());
        }
    }

    @Test @Config(qualifiers = "w400dp-h780dp-night")
    public void darkPhoneCanSearchAndFavoriteContactsAndPersistRadio() {
        prefs.edit().putString("theme","Dark").apply();
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class,new Intent()).setup()) {
            View root = controller.get().findViewById(android.R.id.content);
            layout(root,400,780);
            assertTrue(withDescription(root,"Nodes").performClick());
            assertNotNull(withText(root,"Ridge Relay"));
            assertNotNull(withText(root,"Repeater  ·  0123456789ab"));
            EditText search = withHint(root,"Search contacts");
            search.setText("unknown");
            assertNull(withText(root,"Ridge Relay"));
            assertTrue(withDescription(root,"Clear search").performClick());
            assertEquals("",search.getText().toString());
            assertNotNull(withText(root,"Ridge Relay"));
            search.setText("ridge");
            assertTrue(withDescription(root,"Favorite Ridge Relay").performClick());
            assertTrue(prefs.getBoolean("favorite:" + USA + "|" + KEY,false));
            assertTrue(withDescription(root,"My Nodes").performClick());
            assertTrue(withText(root,"Philly").performClick());
            assertEquals("Philly",prefs.getString("radio",""));
            assertNotNull(withDescription(root,"Philly network · switch radio"));
        }
    }

    @Test @Config(qualifiers = "w720dp-h900dp")
    public void wideLayoutHasFloatingMapControlsAndAppearanceSettings() {
        prefs.edit().putString("theme","Light").apply();
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class,new Intent()).setup()) {
            View root = controller.get().findViewById(android.R.id.content);
            layout(root,720,900);
            assertTrue(withDescription(root,"Map").performClick());
            layout(root,720,900);
            assertNotNull(withDescription(root,"Center phone GPS"));
            assertTrue(withDescription(root,"Map layers").performClick());
            AlertDialog layers = ShadowAlertDialog.getLatestAlertDialog();
            assertTrue(layers.isShowing());
            layers.dismiss();
            assertTrue(withDescription(root,"Settings").performClick());
            assertNotNull(withText(root,"Radio configuration"));
            assertTrue(withDescription(root,"Appearance, Light, dark and system theme").performClick());
            assertNotNull(withText(root,"Light"));
            controller.get().onBackPressed();
            assertTrue(withDescription(root,"Map and GPS, Location tracking and diagnostics").performClick());
            assertNotNull(withText(root,"Start GPS"));
            assertNotNull(withText(root,"Pi dashboard"));
        }
    }

    @Test public void forwardingPreservesExistingDraftAndPlacesNewDraftWithoutSending() {
        String target="draft:"+USA+"|direct:"+KEY;
        prefs.edit().putString(target,"Existing draft").apply();
        try(ActivityController<MainActivity> controller=Robolectric.buildActivity(MainActivity.class,new Intent()).setup()){
            View root=controller.get().findViewById(android.R.id.content);
            withDescription(root,"Chats").performClick();
            withDescription(root,"Public, New field report").performClick();
            withText(root,"New field report").performLongClick();
            android.widget.ListView choices=ShadowAlertDialog.getLatestAlertDialog().getListView();
            assertEquals("Forward",choices.getAdapter().getItem(3).toString());
            choices.performItemClick(null,3,3);
            android.app.Dialog picker=ShadowDialog.getLatestDialog();
            View destination=withDescription(picker.getWindow().getDecorView(),"Ridge Relay, USA");
            assertNotNull(destination);
            destination.performClick();
            assertEquals("Existing draft",prefs.getString(target,""));
            assertTrue(picker.isShowing());
            prefs.edit().remove(target).apply();
            destination.performClick();
            assertFalse(picker.isShowing());
            assertEquals("New field report",prefs.getString(target,""));
            assertEquals("New field report",((EditText)withDescription(root,"Message composer")).getText().toString());
        }
    }

    private void layout(View root,int width,int height) {
        float density = root.getResources().getDisplayMetrics().density;
        int w = Math.round(density * width), h = Math.round(density * height);
        root.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));
        root.layout(0,0,w,h);
    }

    private int y(View view) {
        int[] position = new int[2];
        view.getLocationOnScreen(position);
        return position[1];
    }

    private View withDescription(View root,String description) {
        return find(root,view -> description.contentEquals(view.getContentDescription() == null ? "" : view.getContentDescription()));
    }

    private View withText(View root,String value) {
        return find(root,view -> view instanceof TextView && value.contentEquals(((TextView)view).getText()));
    }

    private EditText withHint(View root,String hint) {
        return (EditText)find(root,view -> view instanceof EditText && hint.contentEquals(((EditText)view).getHint() == null ? "" : ((EditText)view).getHint()));
    }

    private View find(View root,java.util.function.Predicate<View> matches) {
        if (matches.test(root)) return root;
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup)root;
            for (int i = 0; i < group.getChildCount(); i++) {
                View match = find(group.getChildAt(i),matches);
                if (match != null) return match;
            }
        }
        return null;
    }
}
