package com.dualmesh.hub;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.inputmethod.InputMethodManager;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

public final class MainActivity extends Activity {
    private enum Tab {
        MESSAGES("Messages", "messages"), CONTACTS("Contacts", "person"), MAP("Map", "map"),
        BOTS("Bots", "bot"), SETTINGS("Settings", "settings");
        final String title, icon;
        Tab(String title, String icon) { this.title = title; this.icon = icon; }
    }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private SharedPreferences prefs;
    private HubStore store;
    private HubUi ui;
    private LinearLayout root, screen, top, nav, rows;
    private FrameLayout content;
    private TextView usaDot, phillyDot, status, gpsStatus, counter;
    private EditText composer;
    private View sendButton;
    private ScrollView chatScroll;
    private WebView web;
    private Tab tab = Tab.MESSAGES, threadReturn = Tab.MESSAGES;
    private String radio = "USA", thread, query = "";
    private boolean dashboard, favoritesOnly, paging, moreHistory = true, sending, active, showAllChannels;
    private boolean mapUsa = true, mapPhilly = true;
    private int historyLimit = 100;
    private int chatRevision;
    private String displayedMessages;
    private Conversations catalog;
    private String catalogSignature;
    private boolean refreshing;
    private long refreshAt;
    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            paintStatus();
            if (!prefs.getBoolean("mesh_enabled", true) && !dashboard &&
                    (tab == Tab.MESSAGES || tab == Tab.CONTACTS) &&
                    android.os.SystemClock.elapsedRealtime() >= refreshAt) refresh(false);
            handler.postDelayed(this, 2000);
        }
    };
    private final BroadcastReceiver changes = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            paintStatus();
            if (!dashboard && (tab == Tab.MESSAGES || tab == Tab.CONTACTS)) updateCatalog();
        }
    };

    @Override public void onCreate(Bundle state) {
        prefs = getSharedPreferences("hub", MODE_PRIVATE);
        boolean systemDark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        String theme = prefs.getString("theme", "System");
        boolean dark = theme.equals("Dark") || (theme.equals("System") && systemDark);
        setTheme(dark ? R.style.HubDark : R.style.HubLight);
        super.onCreate(state);
        ui = new HubUi(this, dark);
        store = HubStore.get(this);
        radio = prefs.getString("radio", "USA");
        if (state != null) {
            tab = Tab.valueOf(state.getString("tab", Tab.MESSAGES.name()));
            thread = state.getString("thread");
            threadReturn = Tab.valueOf(state.getString("threadReturn", Tab.MESSAGES.name()));
            showAllChannels = state.getBoolean("allChannels");
            dashboard = state.getBoolean("dashboard");
            query = state.getString("query", "");
            historyLimit = state.getInt("history", 100);
            moreHistory = state.getBoolean("more", true);
            favoritesOnly = state.getBoolean("favorites");
            mapUsa = state.getBoolean("mapUsa", true);
            mapPhilly = state.getBoolean("mapPhilly", true);
        }
        root = ui.column();
        root.setBackgroundColor(ui.background);
        root.setFocusableInTouchMode(true);
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            int left, right, topInset, bottom;
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets safe = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                left = safe.left;
                right = safe.right;
                topInset = safe.top;
                bottom = Math.max(safe.bottom, insets.getInsets(WindowInsets.Type.ime()).bottom);
            } else {
                left = insets.getSystemWindowInsetLeft();
                right = insets.getSystemWindowInsetRight();
                topInset = insets.getSystemWindowInsetTop();
                bottom = insets.getSystemWindowInsetBottom();
            }
            view.setPadding(left, topInset, right, bottom);
            return insets;
        });
        getWindow().getDecorView().setSystemUiVisibility(dark ? 0 : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        top = ui.column();
        root.addView(top);
        content = new FrameLayout(this);
        root.addView(content, new LinearLayout.LayoutParams(-1,0,1));
        nav = ui.row();
        root.addView(nav, new LinearLayout.LayoutParams(-1,-2));
        setContentView(root);
        show(false);
        startMesh();
        if (!prefs.getBoolean("asked_notifications", false) && prefs.getBoolean("mesh_enabled", true)) {
            prefs.edit().putBoolean("asked_notifications", true).apply();
            askNotifications();
        }
    }

    @Override protected void onStart() {
        super.onStart();
        IntentFilter filter = new IntentFilter(MeshService.ACTION_SYNC);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(changes, filter, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(changes, filter);
        active = true;
        handler.post(ticker);
        if (!dashboard && (tab == Tab.MESSAGES || tab == Tab.CONTACTS)) updateCatalog();
    }

    @Override protected void onStop() {
        active = false;
        unregisterReceiver(changes);
        handler.removeCallbacks(ticker);
        super.onStop();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putString("tab", tab.name());
        state.putString("thread", thread);
        state.putString("threadReturn", threadReturn.name());
        state.putBoolean("allChannels", showAllChannels);
        state.putString("query", query);
        state.putBoolean("dashboard", dashboard);
        state.putBoolean("favorites", favoritesOnly);
        state.putInt("history", historyLimit);
        state.putBoolean("more", moreHistory);
        state.putBoolean("mapUsa", mapUsa);
        state.putBoolean("mapPhilly", mapPhilly);
        super.onSaveInstanceState(state);
    }

    @Override protected void onDestroy() {
        destroyWeb();
        worker.shutdownNow();
        super.onDestroy();
    }

    @Override public void onBackPressed() {
        if (dashboard) {
            if (web != null && web.canGoBack()) web.goBack();
            else selectTab(Tab.SETTINGS);
        } else if (thread != null) {
            hideKeyboard();
            thread = null;
            tab = threadReturn;
            show(true);
        } else if (tab == Tab.MAP && web != null && web.canGoBack()) {
            web.goBack();
        } else if (tab != Tab.MESSAGES) {
            selectTab(Tab.MESSAGES);
        } else if (!query.isEmpty()) {
            query = "";
            show(false);
        } else {
            super.onBackPressed();
        }
    }

    private String origin() { return prefs.getString("url", HubClient.DEFAULT_ORIGIN); }
    private String scope() { return origin() + "|" + radio; }
    private int dp(int size) { return ui.dp(size); }

    private void selectTab(Tab next) {
        if (!dashboard && tab == next && thread == null) return;
        hideKeyboard();
        dashboard = false;
        tab = next;
        query = "";
        thread = null;
        show(true);
        if (next == Tab.CONTACTS) loadNodeTypes();
    }

    private void chooseRadio(String next) {
        if (next.equals(radio)) return;
        hideKeyboard();
        radio = next;
        prefs.edit().putString("radio", next).apply();
        historyLimit = 100;
        moreHistory = true;
        paging = false;
        thread = null;
        show(true);
        if (tab == Tab.CONTACTS) loadNodeTypes();
        refresh(false);
    }

    private void show(boolean animate) {
        destroyWeb();
        content.removeAllViews();
        rows = null;
        status = null;
        gpsStatus = null;
        composer = null;
        chatScroll = null;
        displayedMessages = null;
        catalogSignature = null;
        chatRevision++;
        header();
        navigation();
        screen = ui.column();
        if (tab == Tab.MAP && !dashboard) {
            buildMap();
            return;
        }
        FrameLayout.LayoutParams bounds = new FrameLayout.LayoutParams(
                Math.min(dp(760), getResources().getDisplayMetrics().widthPixels), -1, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        content.addView(screen, bounds);
        if (dashboard) {
            addWeb(screen, "/");
        } else {
            switch (tab) {
                case MESSAGES:
                    if (thread == null) inbox(); else chat();
                    break;
                case CONTACTS: contacts(); break;
                case BOTS: bots(); break;
                case SETTINGS: settings(); break;
                default: break;
            }
        }
        if (animate && android.animation.ValueAnimator.areAnimatorsEnabled()) {
            screen.setAlpha(.65f);
            screen.animate().alpha(1).setDuration(160).start();
        }
        paintStatus();
    }

    private void header() {
        top.removeAllViews();
        top.setVisibility(tab == Tab.MAP && !dashboard ? View.GONE : View.VISIBLE);
        top.setBackgroundColor(ui.background);
        if (top.getVisibility() == View.GONE) return;
        LinearLayout bar = ui.row();
        bar.setPadding(dp(16), dp(6), dp(16), dp(5));
        if (thread != null || dashboard) {
            bar.addView(ui.iconButton("back", "Back", Color.TRANSPARENT, ui.text, this::onBackPressed), lp(44,48));
            String name = dashboard ? "Pi dashboard" : currentThreadTitle();
            TextView title = ui.strong(name, 21);
            ui.single(title);
            bar.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
            TextView network = ui.label(radio, 13, ui.accent);
            network.setPadding(dp(7), 0, 0, 0);
            bar.addView(network);
        } else {
            ImageView logo = new ImageView(this);
            logo.setImageResource(R.drawable.ic_hub);
            bar.addView(logo, lp(34,34));
            TextView wordmark = ui.strong("DualMesh HUB", 15);
            wordmark.setPadding(dp(8), 0, dp(4), 0);
            ui.single(wordmark);
            bar.addView(wordmark, new LinearLayout.LayoutParams(0, -2, 1));
            bar.addView(radios());
        }
        top.addView(bar);
    }

    private LinearLayout radios() {
        LinearLayout controls = ui.row();
        for (String network : HubClient.NETWORKS) {
            boolean selected = radio.equals(network);
            LinearLayout chip = ui.row();
            chip.setPadding(dp(8), 0, dp(8), 0);
            TextView dot = ui.label("●", 9, ui.muted);
            dot.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            chip.addView(dot);
            TextView name = ui.label(network, 12, selected ? ui.accent : ui.text);
            name.setPadding(dp(4), 0, 0, 0);
            name.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            chip.addView(name);
            ui.action(chip, selected ? ui.tint : ui.surface, 22, selected ? Color.TRANSPARENT : ui.stroke, () -> chooseRadio(network));
            chip.setSelected(selected);
            LinearLayout.LayoutParams placement = lp(-2,44);
            placement.setMarginStart(dp(5));
            controls.addView(chip, placement);
            if (network.equals("USA")) usaDot = dot; else phillyDot = dot;
        }
        paintStatus();
        return controls;
    }

    private void paintStatus() {
        if (usaDot != null && phillyDot != null) {
            radioDot(usaDot, "USA");
            radioDot(phillyDot, "Philly");
        }
        if (status != null) status.setText(prefs.getString("mesh_status", "Waiting for Pi"));
        if (gpsStatus != null) gpsStatus.setText(prefs.getString("status", "Tracking stopped"));
    }

    private void radioDot(TextView dot, String network) {
        boolean up = store.online(origin() + "|" + network);
        dot.setTextColor(up ? ui.accent : ui.muted);
        dot.setText(up ? "●" : "○");
        ((View) dot.getParent()).setContentDescription(network + (network.equals(radio) ? " selected, " : ", ") + (up ? "online" : "offline"));
    }

    private void navigation() {
        nav.removeAllViews();
        nav.setBackgroundColor(ui.surface);
        nav.setPadding(dp(3), dp(3), dp(3), dp(4));
        nav.setVisibility(thread != null || dashboard ? View.GONE : View.VISIBLE);
        for (Tab option : Tab.values()) {
            boolean selected = tab == option;
            LinearLayout button = ui.column();
            button.setMinimumHeight(dp(63));
            button.setGravity(Gravity.CENTER);
            button.setPadding(dp(1), dp(4), dp(1), dp(4));
            View icon = ui.icon(option.icon, selected ? ui.accent : ui.muted, 21);
            if (selected) icon.setBackground(ui.shape(ui.tint, 16, Color.TRANSPARENT));
            button.addView(icon, lp(46,29));
            TextView caption = ui.label(option.title, 10, selected ? ui.accent : ui.muted);
            caption.setGravity(Gravity.CENTER);
            caption.setPadding(0, dp(3), 0, 0);
            caption.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            button.addView(caption);
            button.setContentDescription(option.title);
            button.setSelected(selected);
            ui.action(button, Color.TRANSPARENT, 16, Color.TRANSPARENT, () -> selectTab(option));
            nav.addView(button, new LinearLayout.LayoutParams(0,-1,1));
        }
    }

    private void title(String caption, String action, String a11y, Runnable onClick) {
        LinearLayout row = ui.row();
        row.setPadding(dp(18), dp(8), dp(14), dp(6));
        TextView title = ui.strong(caption, 29);
        row.addView(title, new LinearLayout.LayoutParams(0,-2,1));
        if (caption.equals("Messages")) {
            row.addView(ui.iconButton("refresh","Refresh messages",Color.TRANSPARENT,ui.muted,() -> refresh(true)),lp(44,48));
        }
        if (action != null) row.addView(ui.iconButton(action, a11y, ui.tint, ui.accent, onClick), lp(48,48));
        screen.addView(row);
    }

    private void search(String hint) {
        LinearLayout bar = ui.row();
        bar.setBackground(ui.shape(ui.surface, 16, ui.stroke));
        bar.setPadding(dp(10),0,dp(12),0);
        bar.addView(ui.icon("search",ui.muted,19),lp(28,42));
        EditText input = field(hint, query, true);
        input.setBackgroundColor(Color.TRANSPARENT);
        input.setPadding(dp(5),dp(10),0,dp(10));
        input.setMinHeight(dp(48));
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        bar.addView(input, new LinearLayout.LayoutParams(0,-2,1));
        TextView clear = ui.label("×", 23, ui.muted);
        clear.setGravity(Gravity.CENTER);
        clear.setContentDescription("Clear search");
        ui.action(clear, Color.TRANSPARENT, 16, Color.TRANSPARENT, () -> input.setText(""));
        clear.setVisibility(query.isEmpty() ? View.GONE : View.VISIBLE);
        bar.addView(clear,lp(44,44));
        watch(input, value -> {
            query = value;
            clear.setVisibility(value.isEmpty() ? View.GONE : View.VISIBLE);
            renderCatalog();
        });
        screen.addView(bar, margins(-1,-2,16,4,16,9));
    }

    private LinearLayout pageScroll() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(false);
        scroll.setClipToPadding(false);
        LinearLayout list = ui.column();
        list.setPadding(dp(16), 0, dp(16), dp(12));
        scroll.addView(list,new ScrollView.LayoutParams(-1,-2));
        screen.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        return list;
    }

    private void inbox() {
        title("Messages", "plus", "New conversation", this::newConversation);
        search("Search conversations");
        rows = pageScroll();
        updateCatalog();
    }

    private void contacts() {
        title("Contacts", "refresh", "Refresh contacts", () -> { refresh(true); loadNodeTypes(); });
        search("Search contacts");
        screen.addView(ui.pill(favoritesOnly ? "★  Favorites only" : "☆  Favorites", favoritesOnly, () -> {
            favoritesOnly = !favoritesOnly;
            show(false);
        }), margins(-2,-2,16,0,16,4));
        rows = pageScroll();
        updateCatalog();
    }

    private void updateCatalog() {
        try {
            String key = scope();
            JSONArray contacts = store.contacts(key);
            List<JSONObject> in = store.messages(key,"in",0,historyLimit);
            List<JSONObject> out = store.messages(key,"out",0,historyLimit);
            List<JSONObject> unread = store.unread(key);
            String signature = key + contacts + in + out + unread;
            if (signature.equals(catalogSignature)) {
                if (thread != null) renderChat(false);
                return;
            }
            catalog = new Conversations(contacts,in,out,unread);
            catalogSignature = signature;
        } catch (Exception error) {
            android.util.Log.w("DualMesh", "Could not read history", error);
            catalog = null;
        }
        if (thread == null) renderCatalog();
        else renderChat(false);
    }

    private void renderCatalog() {
        if (rows == null || thread != null) return;
        rows.removeAllViews();
        if (catalog == null) {
            empty(rows, "History unavailable", "Refresh to reconnect to the Pi.");
            return;
        }
        if (tab == Tab.CONTACTS) renderContacts();
        else renderInbox();
    }

    private void renderInbox() {
        String filter = query.trim().toLowerCase(Locale.ROOT);
        ArrayList<Conversations.Thread> channels = new ArrayList<>(), direct = new ArrayList<>();
        for (Conversations.Thread entry : catalog.threads.values()) {
            Conversations.Message latest = entry.latest();
            boolean matches = Conversations.matches(filter, entry.title, entry.address,
                    entry.channel ? "channel " + entry.address : "private", latest == null ? "" : latest.body)
                    || entry.messages.stream().anyMatch(message -> Conversations.matches(filter, message.body));
            if (matches) (entry.channel ? channels : direct).add(entry);
        }
        direct.sort((a,b) -> Long.compare(b.latest() == null ? 0 : b.latest().time, a.latest() == null ? 0 : a.latest().time));
        if (!channels.isEmpty()) {
            section(rows,"Channels");
            boolean canExpand = false;
            for (Conversations.Thread entry : channels) {
                boolean inactive = entry.latest() == null && entry.unread.isEmpty() && !entry.address.equals("0");
                if (inactive) canExpand = true;
                if (!inactive || showAllChannels || !filter.isEmpty()) conversationRow(rows,entry);
            }
            if (filter.isEmpty() && canExpand) {
                rows.addView(ui.pill(showAllChannels ? "Show active channels" : "Show all channels",false,() -> {
                    showAllChannels = !showAllChannels;
                    renderCatalog();
                }),margins(-2,-2,0,2,0,4));
            }
        }
        if (!direct.isEmpty() || filter.isEmpty()) {
            section(rows,"Private conversations");
            for (Conversations.Thread entry : direct) conversationRow(rows,entry);
            if (direct.isEmpty()) empty(rows,"No private conversations","Open a contact or enter a public key to start one.");
        }
        if (!filter.isEmpty() && direct.isEmpty() && channels.isEmpty()) empty(rows,"No matching conversations","Try a name, channel, or message.");
        if (moreHistory && (catalog.incoming.size() >= historyLimit || catalog.outgoing.size() >= historyLimit)) {
            rows.addView(ui.pill("Load older conversations",false,this::older),margins(-2,-2,0,8,0,8));
        }
    }

    private void conversationRow(LinearLayout parent, Conversations.Thread entry) {
        Conversations.Message latest = entry.latest();
        String description = latest == null ? entry.channel ? "Channel " + entry.address : "Private message" : latest.body;
        String trailing = latest == null ? "" : shortTime(latest.time);
        LinearLayout row = item(parent, entry.channel ? "channel" : "person", entry.title, description,
                trailing, () -> openThread(entry.key()));
        if (!entry.unread.isEmpty()) {
            TextView badge = ui.label(Integer.toString(entry.unread.size()),12,ui.onAccent);
            badge.setGravity(Gravity.CENTER);
            badge.setPadding(dp(6),dp(3),dp(6),dp(3));
            badge.setBackground(ui.shape(ui.accent,15,Color.TRANSPARENT));
            badge.setContentDescription(entry.unread.size() + " unread");
            row.addView(badge, margins(-2,-2,8,0,0,0));
        }
    }

    private void openThread(String key) {
        hideKeyboard();
        threadReturn = tab;
        tab = Tab.MESSAGES;
        dashboard = false;
        thread = key;
        displayedMessages = null;
        show(true);
    }

    private String currentThreadTitle() {
        if (catalog != null) return catalog.thread(thread).title;
        String key = thread.substring(thread.indexOf(':') + 1);
        return thread.startsWith("channel:") ? Conversations.channelName(key) : Conversations.shortKey(key);
    }

    private void newConversation() {
        if (catalog == null) return;
        ArrayList<String> names = new ArrayList<>(), keys = new ArrayList<>();
        names.add("Enter a public key");
        for (int i = 0; i < catalog.contacts.length(); i++) {
            JSONObject contact = catalog.contacts.optJSONObject(i);
            if (contact == null || contact.optInt("hidden") != 0) continue;
            names.add(Conversations.contactName(contact));
            keys.add(contact.optString("key"));
        }
        new AlertDialog.Builder(this).setTitle("New private conversation")
                .setItems(names.toArray(new String[0]), (dialog,index) -> {
                    if (index == 0) manualKey(); else openThread("direct:" + keys.get(index-1));
                }).setNegativeButton("Cancel",null).show();
    }

    private void manualKey() {
        LinearLayout fields = dialogFields();
        EditText key = field("64-character public key","",true);
        fields.addView(key);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Public key").setView(fields)
                .setNegativeButton("Cancel",null).setPositiveButton("Open",null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String value = key.getText().toString().trim().toLowerCase(Locale.ROOT);
            if (!value.matches("[a-f0-9]{64}")) { key.setError("Enter a full MeshCore public key."); return; }
            dialog.dismiss();
            openThread("direct:" + value);
        }));
        dialog.show();
    }

    private String draftKey() { return "draft:" + scope() + "|" + thread; }

    private void chat() {
        chatScroll = new ScrollView(this);
        chatScroll.setFillViewport(true);
        chatScroll.setClipToPadding(false);
        chatScroll.setContentDescription("Message history");
        rows = ui.column();
        rows.setGravity(Gravity.BOTTOM);
        rows.setPadding(dp(15),dp(10),dp(15),dp(10));
        chatScroll.addView(rows,new ScrollView.LayoutParams(-1,-2));
        screen.addView(chatScroll,new LinearLayout.LayoutParams(-1,0,1));
        chatScroll.addOnLayoutChangeListener((view,l,t,r,b,oldL,oldT,oldR,oldB) -> {
            if (b-t < oldB-oldT && composer != null && composer.hasFocus()) scrollBottom();
        });
        LinearLayout footer = ui.column();
        footer.setBackgroundColor(ui.surface);
        footer.setPadding(dp(14),dp(7),dp(14),dp(7));
        LinearLayout line = ui.row();
        line.setGravity(Gravity.BOTTOM);
        String key = draftKey();
        composer = field("Message",prefs.getString(key,""),false);
        composer.setMinLines(1);
        composer.setMaxLines(4);
        composer.setMinHeight(dp(48));
        composer.setContentDescription("Message composer");
        line.addView(composer,new LinearLayout.LayoutParams(0,-2,1));
        sendButton = ui.iconButton("send","Send message",ui.accent,ui.onAccent,this::send);
        line.addView(sendButton,margins(48,48,8,0,0,0));
        footer.addView(line);
        counter = ui.label("",11,ui.muted);
        counter.setGravity(Gravity.END);
        counter.setPadding(0,dp(6),0,0);
        footer.addView(counter);
        screen.addView(footer);
        watch(composer, value -> {
            prefs.edit().putString(key,value).apply();
            updateComposer();
        });
        updateComposer();
        updateCatalog();
    }

    private void updateComposer() {
        if (composer == null) return;
        String body = composer.getText().toString().trim();
        int size = body.getBytes(StandardCharsets.UTF_8).length;
        boolean resolved = !thread.startsWith("direct:") || thread.matches("direct:[0-9a-f]{64}");
        counter.setText(resolved ? body.codePointCount(0,body.length()) + " chars · " + size + "/120 bytes" :
                "Full public key required to reply");
        counter.setTextColor(size > 120 || !resolved ? ui.danger : ui.muted);
        boolean enabled = size > 0 && size <= 120 && !sending && resolved;
        sendButton.setEnabled(enabled);
        sendButton.setAlpha(enabled ? 1f : .48f);
    }

    private void renderChat(boolean older) {
        if (catalog == null || chatScroll == null || thread == null) return;
        Conversations.Thread entry = catalog.thread(thread);
        if (active) store.markRead(scope(),entry.unread);
        StringBuilder fingerprint = new StringBuilder().append(moreHistory).append(paging);
        for (Conversations.Message message : entry.messages) {
            fingerprint.append('|').append(message.id).append(':').append(message.outgoing).append(':').append(message.status);
        }
        String next = fingerprint.toString();
        if (!older && next.equals(displayedMessages)) return;
        boolean first = displayedMessages == null;
        displayedMessages = next;
        ScrollView scroll = chatScroll;
        int previousHeight = rows.getHeight(), position = scroll.getScrollY();
        boolean nearBottom = previousHeight - position - scroll.getHeight() < dp(90);
        rows.removeAllViews();
        if (moreHistory && (catalog.incoming.size() >= historyLimit || catalog.outgoing.size() >= historyLimit)) {
            rows.addView(ui.pill(paging ? "Loading history…" : "Load older messages",false,this::older),margins(-2,-2,0,0,0,10));
        }
        if (entry.messages.isEmpty()) empty(rows,"No messages yet","New messages will appear here.");
        String currentDay = "";
        for (Conversations.Message message : entry.messages) {
            if (message.time > 0) {
                String day = DateFormat.getDateInstance(DateFormat.MEDIUM).format(new Date(message.time));
                if (!day.equals(currentDay)) {
                    TextView divider = ui.label(day,12,ui.muted);
                    divider.setGravity(Gravity.CENTER);
                    rows.addView(divider,margins(-1,-2,0,13,0,8));
                    currentDay = day;
                }
            }
            bubble(message);
        }
        if (older) scroll.post(() -> {
            if (scroll == chatScroll) scroll.scrollTo(0,Math.max(0,position + rows.getHeight() - previousHeight));
        });
        else if (first || nearBottom) scrollBottom();
    }

    private void bubble(Conversations.Message message) {
        LinearLayout bubble = ui.column();
        int fill = message.outgoing ? ui.tint : ui.surface;
        bubble.setBackground(ui.shape(fill, 18, message.outgoing ? Color.TRANSPARENT : ui.stroke));
        bubble.setPadding(dp(13),dp(10),dp(13),dp(8));
        TextView body = ui.label(message.body,16,ui.text);
        body.setMaxWidth(Math.min(dp(480),getResources().getDisplayMetrics().widthPixels - dp(106)));
        body.setTextIsSelectable(true);
        bubble.addView(body);
        LinearLayout meta = ui.row();
        meta.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        int color = message.icon().equals("warning") ? ui.danger : message.icon().equals("clock") ? ui.pending : ui.muted;
        String note = shortTime(message.time);
        if (message.outgoing) {
            if (!message.status.isEmpty()) note += (note.isEmpty() ? "" : " · ") + message.status;
            meta.addView(ui.icon(message.icon(),color,15),lp(22,17));
        }
        if (!note.isEmpty()) meta.addView(ui.label(note,11,color));
        bubble.addView(meta,margins(-1,-2,0,4,0,0));
        LinearLayout.LayoutParams placement = margins(-2,-2,message.outgoing ? 55 : 0,3,message.outgoing ? 0 : 55,3);
        placement.gravity = message.outgoing ? Gravity.END : Gravity.START;
        rows.addView(bubble,placement);
    }

    private void scrollBottom() {
        ScrollView scroll = chatScroll;
        if (scroll != null) scroll.post(() -> {
            if (scroll == chatScroll) scroll.scrollTo(0, Math.max(0,rows.getHeight()-scroll.getHeight()));
        });
    }

    private void older() {
        if (paging || catalog == null || !moreHistory) return;
        paging = true;
        long before = catalog.incoming.isEmpty() ? 0 : catalog.incoming.get(catalog.incoming.size()-1).optLong("id");
        long outBefore = catalog.outgoing.isEmpty() ? 0 : catalog.outgoing.get(catalog.outgoing.size()-1).optLong("id");
        String endpoint = origin(), network = radio, key = scope();
        submit(() -> {
            JSONObject result = HubClient.request(endpoint,"/api/sync/" + network + "?before=" + before + "&out_before=" + outBefore,"GET",null);
            store.apply(key,result,false);
            return result;
        }, result -> {
            if (!scope().equals(key)) return;
            paging = false;
            historyLimit += 100;
            moreHistory = result.optBoolean("more") || result.optBoolean("more_outgoing");
            if (tab != Tab.MESSAGES || dashboard) return;
            try {
                catalog = new Conversations(store.contacts(key),store.messages(key,"in",0,historyLimit),
                        store.messages(key,"out",0,historyLimit),store.unread(key));
                if (thread == null) renderCatalog(); else renderChat(true);
            } catch (Exception error) { toast("Could not read older history"); }
        }, () -> { if (scope().equals(key)) paging = false; }, true);
    }

    private void send() {
        if (sending || composer == null || !sendButton.isEnabled()) return;
        String selected = thread, endpoint = origin(), network = radio, key = draftKey();
        String body = composer.getText().toString().trim();
        String storedBody = prefs.getString(key + ":sent", "");
        String id = storedBody.equals(body) ? prefs.getString(key + ":request", UUID.randomUUID().toString()) :
                UUID.randomUUID().toString();
        prefs.edit().putString(key + ":sent",body).putString(key + ":request",id).apply();
        String[] parts = selected.split(":",2);
        sending = true;
        int revision = chatRevision;
        updateComposer();
        submit(() -> HubClient.request(endpoint,"/api/messages/" + network,"POST",new JSONObject()
                .put("kind",parts[0]).put("target",parts[1]).put("body",body).put("request_id",id)), result -> {
            sending = false;
            if (prefs.getString(key,"").trim().equals(body)) {
                prefs.edit().remove(key).remove(key + ":sent").remove(key + ":request").apply();
                if (composer != null && key.equals(draftKey()) && composer.getText().toString().trim().equals(body)) composer.setText("");
            }
            updateComposer();
            if (revision == chatRevision) scrollBottom();
            refresh(true);
        }, () -> { sending = false; updateComposer(); }, true);
    }

    private void renderContacts() {
        String needle = query.trim().toLowerCase(Locale.ROOT);
        ArrayList<JSONObject> list = new ArrayList<>();
        for (int i = 0; i < catalog.contacts.length(); i++) {
            JSONObject node = catalog.contacts.optJSONObject(i);
            if (node != null && (!favoritesOnly || favorite(node.optString("key"))) &&
                    Conversations.matches(needle,Conversations.contactName(node),node.optString("name"),
                            node.optString("key"),nodeType(node.optString("key")))) list.add(node);
        }
        list.sort((a,b) -> {
            int favorites = Boolean.compare(favorite(b.optString("key")),favorite(a.optString("key")));
            return favorites != 0 ? favorites : Conversations.contactName(a).compareToIgnoreCase(Conversations.contactName(b));
        });
        if (list.isEmpty()) {
            empty(rows, "No contacts found", needle.isEmpty() && !favoritesOnly ?
                    "Contacts will appear when " + radio + " discovers them." : "Try another search or change the favorites filter.");
            return;
        }
        section(rows, list.size() + (list.size() == 1 ? " node" : " nodes"));
        for (JSONObject node : list) {
            String key = node.optString("key");
            String role = nodeType(key);
            String glyph;
            switch (role) {
                case "Repeater": glyph = "tower"; break;
                case "Room server": glyph = "room"; break;
                case "Sensor": glyph = "sensor"; break;
                case "Companion": glyph = "person"; break;
                default: glyph = "brand";
            }
            LinearLayout line = item(rows,glyph,Conversations.contactName(node),
                    role + "  ·  " + Conversations.shortKey(key) + (node.optInt("hidden") != 0 ? "  ·  Hidden" : ""),
                    "", () -> contactDialog(node));
            TextView star = ui.label(favorite(key) ? "★" : "☆",21,ui.accent);
            star.setGravity(Gravity.CENTER);
            star.setContentDescription((favorite(key) ? "Remove favorite " : "Favorite ") + Conversations.contactName(node));
            ui.action(star,Color.TRANSPARENT,14,Color.TRANSPARENT,() -> {
                prefs.edit().putBoolean("favorite:" + scope() + "|" + key,!favorite(key)).apply();
                renderCatalog();
            });
            line.addView(star,lp(44,44));
        }
    }

    private boolean favorite(String key) { return prefs.getBoolean("favorite:" + scope() + "|" + key,false); }

    private String nodeType(String key) {
        switch (prefs.getInt("node:" + scope() + "|" + key,0)) {
            case 1: return "Companion";
            case 2: return "Repeater";
            case 3: return "Room server";
            case 4: return "Sensor";
            default: return "Mesh node";
        }
    }

    private void loadNodeTypes() {
        String endpoint = origin(), network = radio, key = scope();
        submit(() -> HubClient.request(endpoint,"/api/messages/" + network,"GET",null), response -> {
            JSONArray events = response.optJSONArray("events");
            if (events == null) return;
            SharedPreferences.Editor edit = prefs.edit();
            java.util.Set<String> seen = new java.util.HashSet<>();
            for (int i = 0; i < events.length(); i++) {
                JSONObject event = events.optJSONObject(i);
                if (event == null || !"new_contact".equals(event.optString("event_type"))) continue;
                try {
                    JSONObject info = new JSONObject(event.optString("payload"));
                    String address = info.optString("public_key");
                    int type = info.optInt("type",0);
                    if (type > 0 && address.matches("[a-f0-9]{64}") && seen.add(address)) edit.putInt("node:" + key + "|" + address,type);
                } catch (org.json.JSONException ignored) {
                    // Old event could lack the full contact payload.
                }
            }
            edit.apply();
            if (scope().equals(key) && tab == Tab.CONTACTS) renderCatalog();
        },null,false);
    }

    private void contactDialog(JSONObject contact) {
        String endpoint = origin(), network = radio, key = contact.optString("key");
        LinearLayout form = dialogFields();
        TextView address = ui.label(key,13,ui.muted);
        address.setTextIsSelectable(true);
        form.addView(address,margins(-1,-2,0,0,0,12));
        form.addView(ui.label("Contact alias",13,ui.muted));
        EditText alias = field("Alias",contact.optString("alias"),true);
        form.addView(alias,margins(-1,-2,0,5,0,8));
        Switch hidden = toggle("Hide from new conversation picker",contact.optInt("hidden") != 0);
        form.addView(hidden);
        new AlertDialog.Builder(this).setTitle(Conversations.contactName(contact)).setView(form)
                .setNeutralButton("Message",(dialog,id) -> openThread("direct:" + key))
                .setNegativeButton("Cancel",null).setPositiveButton("Save",(dialog,id) -> {
                    String value = alias.getText().toString();
                    boolean hide = hidden.isChecked();
                    submit(() -> HubClient.request(endpoint,"/api/contacts/" + network + "/" + key,"POST",
                            new JSONObject().put("alias",value).put("hidden",hide)),
                            result -> refresh(false),null,true);
                }).show();
    }

    private void bots() {
        title("Bots",null,"",null);
        LinearLayout body = pageScroll();
        body.addView(ui.label("Automatic replies run on the Pi for " + radio + ".",14,ui.muted),
                margins(-1,-2,2,3,0,13));
        TextView progress = ui.label("Loading rules…",14,ui.muted);
        body.addView(progress);
        String endpoint = origin(), network = radio;
        submit(() -> HubClient.request(endpoint,"/api/rules/" + network,"GET",null), response -> {
            if (!isVisible(body) || tab != Tab.BOTS || !radio.equals(network) || !origin().equals(endpoint)) return;
            body.removeView(progress);
            LinearLayout editors = ui.column();
            body.addView(editors);
            JSONArray rules = response.optJSONArray("rules");
            if (rules != null) for (int i = 0; i < rules.length(); i++) {
                JSONObject rule = rules.optJSONObject(i);
                if (rule != null) ruleEditor(editors,rule);
            }
            LinearLayout actions = ui.row();
            TextView add = ui.pill("＋  Add rule",false,() -> {
                if (editors.getChildCount() < 30) ruleEditor(editors,new JSONObject());
            });
            actions.addView(add, new LinearLayout.LayoutParams(0,-2,1));
            TextView save = ui.pill("Save rules",true,() -> saveRules(editors,endpoint,network));
            LinearLayout.LayoutParams position = new LinearLayout.LayoutParams(0,-2,1);
            position.setMarginStart(dp(10));
            actions.addView(save,position);
            body.addView(actions,margins(-1,-2,0,8,0,12));
        }, () -> {
            if (!isVisible(body)) return;
            progress.setText("Could not load rules");
            body.addView(ui.pill("Retry",false,() -> show(false)),margins(-2,-2,0,10,0,0));
        },true);
    }

    private void ruleEditor(LinearLayout editors, JSONObject rule) {
        LinearLayout card = card(editors);
        Switch enabled = toggle("Rule enabled", !rule.has("enabled") || rule.optInt("enabled") != 0);
        EditText trigger = field("!command",rule.optString("trigger"),true);
        EditText reply = field("Reply message",rule.optString("reply"),false);
        reply.setMaxLines(3);
        EditText channel = field("Any channel · optional 0–7",rule.isNull("channel") ? "" : rule.optString("channel"),true);
        channel.setInputType(InputType.TYPE_CLASS_NUMBER);
        card.addView(enabled);
        card.addView(trigger,margins(-1,-2,0,6,0,5));
        card.addView(reply,margins(-1,-2,0,0,0,5));
        card.addView(channel);
        card.setTag(new RuleFields(enabled,trigger,reply,channel));
        card.addView(ui.pill("Remove rule",false,() -> editors.removeView(card)),margins(-2,-2,0,9,0,0));
    }

    private void saveRules(LinearLayout editors, String endpoint, String network) {
        JSONArray rules = new JSONArray();
        try {
            for (int i = 0; i < editors.getChildCount(); i++) {
                RuleFields fields = (RuleFields) editors.getChildAt(i).getTag();
                String channel = fields.channel.getText().toString().trim();
                rules.put(new JSONObject().put("enabled",fields.enabled.isChecked())
                        .put("trigger",fields.trigger.getText().toString())
                        .put("reply",fields.reply.getText().toString())
                        .put("channel",channel.isEmpty() ? JSONObject.NULL : Integer.valueOf(channel)));
            }
        } catch (Exception error) {
            toast("Enter a channel from 0 to 7 or leave it empty.");
            return;
        }
        hideKeyboard();
        submit(() -> HubClient.request(endpoint,"/api/rules/" + network,"POST",new JSONObject().put("rules",rules)),
                response -> toast(network + " rules saved"),null,true);
    }

    private static final class RuleFields {
        final Switch enabled;
        final EditText trigger, reply, channel;
        RuleFields(Switch enabled, EditText trigger, EditText reply, EditText channel) {
            this.enabled = enabled;
            this.trigger = trigger;
            this.reply = reply;
            this.channel = channel;
        }
    }

    private void settings() {
        title("Settings",null,"",null);
        LinearLayout body = pageScroll();
        section(body,"Appearance");
        LinearLayout look = card(body);
        String theme = prefs.getString("theme","System");
        item(look,"settings","Theme",theme,"",() -> new AlertDialog.Builder(this).setTitle("Theme")
                .setSingleChoiceItems(new String[]{"System","Light","Dark"},
                        theme.equals("Light") ? 1 : theme.equals("Dark") ? 2 : 0,(dialog,index) -> {
                            prefs.edit().putString("theme",new String[]{"System","Light","Dark"}[index]).apply();
                            dialog.dismiss();
                            recreate();
                        }).setNegativeButton("Cancel",null).show());
        section(body,"Raspberry Pi");
        LinearLayout pi = card(body);
        status = ui.label("",13,ui.muted);
        pi.addView(status,margins(-1,-2,0,0,0,9));
        EditText address = field("Pi HTTPS address",origin(),true);
        address.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        pi.addView(address);
        pi.addView(ui.pill("Save Pi address",true,() -> {
            try {
                String endpoint = HubClient.origin(address.getText().toString());
                if (!endpoint.equals(origin())) {
                    stopService(new Intent(this,TrackingService.class));
                    prefs.edit().putString("url",endpoint).apply();
                    historyLimit = 100;
                    moreHistory = true;
                }
                hideKeyboard();
                startMesh();
                refresh(true);
            } catch (IllegalArgumentException error) { address.setError("Enter the Pi HTTPS address."); }
        }),margins(-2,-2,0,9,0,4));
        Switch background = toggle("Background messaging",prefs.getBoolean("mesh_enabled",true));
        background.setOnCheckedChangeListener((view,checked) -> {
            prefs.edit().putBoolean("mesh_enabled",checked).apply();
            if (checked) { startMesh(); askNotifications(); }
            else stopService(new Intent(this,MeshService.class));
        });
        pi.addView(background);
        pi.addView(ui.pill("Notification permissions",false,this::notificationSettings),margins(-2,-2,0,4,0,0));
        section(body,"Location");
        LinearLayout gps = card(body);
        gpsStatus = ui.label("",13,ui.muted);
        gps.addView(gpsStatus,margins(-1,-2,0,0,0,8));
        LinearLayout actions = ui.row();
        actions.addView(ui.pill("Start GPS",true,this::startGps),new LinearLayout.LayoutParams(0,-2,1));
        LinearLayout.LayoutParams right = new LinearLayout.LayoutParams(0,-2,1);
        right.setMarginStart(dp(8));
        actions.addView(ui.pill("Stop GPS",false,() -> stopService(new Intent(this,TrackingService.class))),right);
        gps.addView(actions);
        section(body,"Diagnostics");
        item(body,"tower","Pi dashboard","Collector status and recent packets","",() -> {
            dashboard = true;
            show(true);
        });
    }

    private void buildMap() {
        FrameLayout map = new FrameLayout(this);
        map.setBackgroundColor(ui.raised);
        content.addView(map,new FrameLayout.LayoutParams(-1,-1));
        addWeb(map,"/map");
        LinearLayout status = radios();
        FrameLayout.LayoutParams radioPlacement = new FrameLayout.LayoutParams(-2,-2,Gravity.TOP | Gravity.END);
        radioPlacement.setMargins(dp(10),dp(9),dp(12),0);
        map.addView(status,radioPlacement);
        LinearLayout actions = ui.column();
        floating(actions,"pin","Center phone GPS",() -> mapAction("centerGPS()"));
        floating(actions,"settings","Map layers",this::mapFilters);
        floating(actions,"refresh","Reload map",() -> { if (web != null) web.reload(); });
        FrameLayout.LayoutParams placement = new FrameLayout.LayoutParams(-2,-2,Gravity.END | Gravity.BOTTOM);
        placement.setMargins(0,0,dp(12),dp(43));
        map.addView(actions,placement);
        LinearLayout legend = ui.row();
        legend.setPadding(dp(11),dp(6),dp(11),dp(6));
        legend.setBackground(ui.shape(ui.surface,18,ui.stroke));
        legend.addView(ui.label("Live map",12,ui.text));
        FrameLayout.LayoutParams legendPosition = new FrameLayout.LayoutParams(-2,-2,Gravity.START | Gravity.BOTTOM);
        legendPosition.setMargins(dp(12),0,0,dp(9));
        map.addView(legend,legendPosition);
    }

    private void floating(LinearLayout actions,String icon,String description,Runnable action) {
        View control = ui.iconButton(icon,description,ui.surface,ui.accent,action);
        control.setElevation(dp(4));
        actions.addView(control,margins(48,48,0,6,0,0));
    }

    private void mapFilters() {
        boolean[] choices = {mapUsa,mapPhilly};
        new AlertDialog.Builder(this).setTitle("Map layers")
                .setMultiChoiceItems(HubClient.NETWORKS,choices,(dialog,index,checked) -> {
                    if (index == 0) mapUsa = checked; else mapPhilly = checked;
                    applyMapLayers();
                }).setPositiveButton("Done",null).show();
    }

    private void applyMapLayers() {
        mapAction("(function(){var u=document.getElementById('usa'),p=document.getElementById('philly');"
                + "if(u&&p){u.checked=" + mapUsa + ";p.checked=" + mapPhilly + ";refresh();}})()");
    }

    private void mapAction(String script) {
        if (web != null && sameOrigin(web.getUrl(),origin()) && web.getUrl().endsWith("/map")) {
            web.evaluateJavascript(script,null);
        }
    }

    private void addWeb(android.view.ViewGroup parent,String destination) {
        String endpoint = origin();
        web = new WebView(this);
        web.setBackgroundColor(ui.surface);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.getSettings().setAllowFileAccess(false);
        web.getSettings().setAllowContentAccess(false);
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return request.isForMainFrame() && !sameOrigin(request.getUrl().toString(),endpoint);
            }

            @Override public void onPageFinished(WebView view,String url) {
                if (view != web || !destination.equals("/map") || !url.equals(endpoint + "/map")) return;
                view.evaluateJavascript("(function(){if(!document.getElementById('map')||document.getElementById('dualmesh-native'))return false;"
                        + "var s=document.createElement('style');s.id='dualmesh-native';"
                        + "s.textContent='html,body{height:100%;overflow:hidden}header{display:none}#map{height:100dvh!important}#status{"
                        + "position:absolute;z-index:600;top:62px;left:50%;transform:translateX(-50%);font-size:12px;"
                        + "border-radius:14px;background:#173138;color:white;max-width:68vw;padding:6px 9px;pointer-events:none}';"
                        + "document.head.appendChild(s);if(typeof map!=='undefined')setTimeout(function(){map.invalidateSize()},60);return true;})()",
                        result -> {
                            if (view == web && !"true".equals(result)) {
                                // Build 2 page may already have the native style after returning from history.
                                mapAction("if(typeof map!=='undefined')map.invalidateSize()");
                            }
                        });
                applyMapLayers();
            }
        });
        parent.addView(web,new android.view.ViewGroup.LayoutParams(-1,-1));
        web.loadUrl(endpoint + destination);
    }

    private boolean sameOrigin(String url,String endpoint) {
        if (url == null) return false;
        try {
            java.net.URI uri = java.net.URI.create(url);
            return uri.getRawAuthority() != null && ("https://" + uri.getRawAuthority()).equalsIgnoreCase(endpoint) &&
                    "https".equalsIgnoreCase(uri.getScheme());
        } catch (IllegalArgumentException error) { return false; }
    }

    private void destroyWeb() {
        if (web == null) return;
        if (web.getParent() instanceof android.view.ViewGroup) ((android.view.ViewGroup)web.getParent()).removeView(web);
        web.destroy();
        web = null;
    }

    private void startMesh() {
        if (prefs.getBoolean("mesh_enabled",true)) startForegroundService(new Intent(this,MeshService.class));
    }

    private void askNotifications() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},2);
        }
    }

    private void notificationSettings() {
        startActivity(new Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE,getPackageName()));
    }

    private void startGps() {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION},1);
            return;
        }
        startForegroundService(new Intent(this,TrackingService.class));
    }

    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] grants) {
        super.onRequestPermissionsResult(code,permissions,grants);
        if (code == 1 && checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) startGps();
    }

    private void refresh(boolean reportError) {
        if (refreshing && !reportError) return;
        refreshing = true;
        refreshAt = android.os.SystemClock.elapsedRealtime() + 6_000;
        String endpoint = origin(), network = radio, key = scope();
        boolean forward = !prefs.getBoolean("mesh_enabled",true);
        submit(() -> {
            JSONObject data = null;
            for (int page = 0; page < 5; page++) {
                long cursor = store.cursor(key);
                String path = "/api/sync/" + network + "?watch=" + store.pendingIds(key);
                if (forward && cursor >= 0) path += "&after=" + cursor;
                data = HubClient.request(endpoint,path,"GET",null);
                if (forward) store.apply(key,data,true);
                else store.applyPreview(key,data);
                if (!forward || cursor < 0 || !data.optBoolean("more")) break;
            }
            return data;
        }, result -> {
            refreshing = false;
            paintStatus();
            if (scope().equals(key) && !dashboard && (tab == Tab.MESSAGES || tab == Tab.CONTACTS)) updateCatalog();
        },() -> refreshing = false,reportError);
    }

    private boolean isVisible(View view) { return view.isAttachedToWindow() && !isFinishing(); }

    private void hideKeyboard() {
        if (getCurrentFocus() != null) {
            getSystemService(InputMethodManager.class).hideSoftInputFromWindow(getCurrentFocus().getWindowToken(),0);
            root.requestFocus();
        }
    }

    private void toast(String value) { Toast.makeText(this,value,Toast.LENGTH_LONG).show(); }

    private LinearLayout.LayoutParams lp(int width,int height) {
        return new LinearLayout.LayoutParams(width < 0 ? width : dp(width),height < 0 ? height : dp(height));
    }

    private LinearLayout.LayoutParams margins(int width,int height,int left,int top,int right,int bottom) {
        LinearLayout.LayoutParams params = lp(width,height);
        params.setMargins(dp(left),dp(top),dp(right),dp(bottom));
        return params;
    }

    private void section(LinearLayout parent,String title) {
        TextView text = ui.strong(title,13);
        text.setTextColor(ui.muted);
        parent.addView(text,margins(-1,-2,2,13,0,8));
    }

    private LinearLayout card(LinearLayout parent) {
        LinearLayout card = ui.column();
        card.setBackground(ui.shape(ui.surface,18,ui.stroke));
        card.setPadding(dp(13),dp(11),dp(13),dp(11));
        parent.addView(card,margins(-1,-2,0,0,0,8));
        return card;
    }

    private void empty(LinearLayout parent,String title,String detail) {
        LinearLayout empty = card(parent);
        empty.addView(ui.strong(title,15));
        empty.addView(ui.label(detail,13,ui.muted),margins(-1,-2,0,5,0,0));
    }

    private LinearLayout item(LinearLayout parent,String glyph,String name,String subtitle,String trailing,Runnable action) {
        LinearLayout row = ui.row();
        row.setPadding(dp(9),dp(9),dp(9),dp(9));
        row.setMinimumHeight(dp(65));
        View icon = ui.icon(glyph,ui.accent,20);
        icon.setBackground(ui.shape(ui.tint,13,Color.TRANSPARENT));
        row.addView(icon,lp(42,42));
        LinearLayout text = ui.column();
        text.setPadding(dp(11),0,0,0);
        TextView header = ui.strong(name,15);
        ui.single(header);
        TextView detail = ui.label(subtitle,13,ui.muted);
        ui.single(detail);
        text.addView(header);
        text.addView(detail,margins(-1,-2,0,5,0,0));
        row.addView(text,new LinearLayout.LayoutParams(0,-2,1));
        if (!trailing.isEmpty()) row.addView(ui.label(trailing,11,ui.muted),margins(-2,-2,8,0,0,0));
        ui.action(row,ui.surface,16,ui.stroke,action);
        row.setContentDescription(name + ", " + subtitle);
        parent.addView(row,margins(-1,-2,0,0,0,6));
        return row;
    }

    private String shortTime(long time) { return time <= 0 ? "" : DateFormat.getTimeInstance(DateFormat.SHORT).format(new Date(time)); }

    private EditText field(String hint,String value,boolean singleLine) {
        EditText field = new EditText(this);
        field.setTextSize(15);
        field.setTextColor(ui.text);
        field.setHintTextColor(ui.muted);
        field.setHint(hint);
        field.setSingleLine(singleLine);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES |
                (singleLine ? 0 : InputType.TYPE_TEXT_FLAG_MULTI_LINE));
        field.setText(value);
        field.setSelection(field.length());
        field.setBackground(ui.shape(ui.background,14,ui.stroke));
        field.setPadding(dp(12),dp(10),dp(12),dp(10));
        field.setMinHeight(dp(48));
        return field;
    }

    private Switch toggle(String label,boolean active) {
        Switch control = new Switch(this);
        control.setText(label);
        control.setTextSize(15);
        control.setTextColor(ui.text);
        control.setSwitchPadding(dp(10));
        control.setMinHeight(dp(48));
        control.setChecked(active);
        control.setThumbTintList(new ColorStateList(new int[][]{{android.R.attr.state_checked},{}},
                new int[]{ui.accent,ui.muted}));
        return control;
    }

    private LinearLayout dialogFields() {
        LinearLayout fields = ui.column();
        fields.setPadding(dp(22),dp(10),dp(22),dp(10));
        return fields;
    }

    private void watch(EditText input,Consumer<String> callback) {
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s,int start,int count,int after) {}
            @Override public void onTextChanged(CharSequence s,int start,int before,int count) { callback.accept(s.toString()); }
            @Override public void afterTextChanged(Editable text) {}
        });
    }

    private interface Request { JSONObject run() throws Exception; }

    private void submit(Request request,Consumer<JSONObject> success,Runnable failure,boolean reportError) {
        worker.execute(() -> {
            try {
                JSONObject data = request.run();
                handler.post(() -> { if (!isDestroyed()) success.accept(data); });
            } catch (Exception error) {
                handler.post(() -> {
                    if (isDestroyed()) return;
                    if (reportError) toast(error.getMessage() == null ? "Could not reach the Pi." : error.getMessage());
                    if (failure != null) failure.run();
                });
            }
        });
    }
}
