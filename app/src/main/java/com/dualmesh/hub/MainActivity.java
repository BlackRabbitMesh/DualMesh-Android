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
        HOME("Home","brand"), MESSAGES("Chats", "messages"), CONTACTS("Nodes", "person"), MAP("Map", "map"), MORE("More","settings"),
        RADIO("Radio configuration","tower"),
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
    private Tab tab = Tab.HOME, threadReturn = Tab.MESSAGES;
    private String radio = "USA", thread, query = "";
    private boolean dashboard, favoritesOnly, paging, moreHistory = true, sending, active, showAllChannels;
    private boolean mapUsa = true, mapPhilly = true;
    private int historyLimit = 100;
    private int chatRevision;
    private String displayedMessages;
    private Conversations catalog;
    private JSONObject telemetry = new JSONObject(), phoneFix;
    private String telemetryOrigin = "";
    private boolean combined, followMap, darkMap, showTraffic = true;
    private String mapNode = "", mapSearch = "", nodeRole = "All types", nodeSort = "Name";
    private LinearLayout homeContent;
    private String catalogSignature;
    private boolean refreshing;
    private long refreshAt;
    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            paintStatus();
            if (tab == Tab.HOME) updateHome();
            if (!prefs.getBoolean("mesh_enabled", true) && !dashboard &&
                    (tab == Tab.MESSAGES || tab == Tab.CONTACTS) &&
                    android.os.SystemClock.elapsedRealtime() >= refreshAt) refresh(false);
            handler.postDelayed(this, 2000);
        }
    };
    private final BroadcastReceiver changes = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            paintStatus();
            if (tab == Tab.HOME) updateHome();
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
        combined = prefs.getBoolean("combined_inbox",false);
        darkMap = prefs.getBoolean("dark_map",dark);
        if (state != null) {
            tab = Tab.valueOf(state.getString("tab", Tab.HOME.name()));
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
        } else if (tab == Tab.BOTS || tab == Tab.SETTINGS || tab == Tab.RADIO) {
            selectTab(Tab.MORE);
        } else if (tab != Tab.HOME && query.isEmpty()) {
            selectTab(Tab.HOME);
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
        homeContent = null;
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
                case HOME: home(); break;
                case MORE: more(); break;
                case RADIO: radioSettings(); break;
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
        for (Tab option : new Tab[]{Tab.HOME,Tab.MESSAGES,Tab.CONTACTS,Tab.MAP,Tab.MORE}) {
            boolean selected = tab == option || option == Tab.MORE && (tab == Tab.BOTS || tab == Tab.SETTINGS || tab == Tab.RADIO);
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
        if (caption.equals("Chats")) {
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
        title("Chats", "plus", "New conversation", this::newConversation);
        LinearLayout options = ui.row();
        options.addView(ui.pill(combined ? "Both networks" : radio + " inbox",combined,() -> {
            combined = !combined;
            prefs.edit().putBoolean("combined_inbox",combined).apply();
            show(false);
            if (combined && !prefs.getBoolean("mesh_enabled",true)) refreshOtherNetwork();
        }),margins(-2,-2,0,0,8,0));
        options.addView(ui.pill("Channels",false,() -> channelList(radio)),lp(-2,-2));
        screen.addView(options,margins(-1,-2,16,4,16,0));
        search("Search conversations");
        rows = pageScroll();
        updateCatalog();
    }

    private void contacts() {
        title("Nodes", "refresh", "Refresh contacts", () -> { refresh(true); loadNodeTypes(); });
        search("Search contacts");
        LinearLayout filters = ui.row();
        filters.addView(ui.pill(favoritesOnly ? "★ Favorites" : "☆ Favorites", favoritesOnly, () -> {
            favoritesOnly = !favoritesOnly;
            contactsRerender();
        }),margins(-2,-2,0,0,5,0));
        filters.addView(ui.pill("Filter / Sort",false,this::nodeFilters),lp(-2,-2));
        screen.addView(filters,margins(-1,-2,16,0,16,4));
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
                else if (combined && tab == Tab.MESSAGES) renderCatalog();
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
        else if (combined) {
            for (String network : HubClient.NETWORKS) {
                section(rows,network);
                try { renderInbox(network.equals(radio) ? catalog : readCatalog(network),network); }
                catch (Exception error) { empty(rows,"History unavailable",network); }
            }
        } else renderInbox(catalog,radio);
    }

    private void renderInbox(Conversations data,String network) {
        String filter = query.trim().toLowerCase(Locale.ROOT);
        ArrayList<Conversations.Thread> channels = new ArrayList<>(), direct = new ArrayList<>();
        for (Conversations.Thread entry : data.threads.values()) {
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
                if (!inactive || showAllChannels || !filter.isEmpty()) conversationRow(rows,entry,network);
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
            for (Conversations.Thread entry : direct) conversationRow(rows,entry,network);
            if (direct.isEmpty()) empty(rows,"No private conversations","Open a contact or enter a public key to start one.");
        }
        if (!filter.isEmpty() && direct.isEmpty() && channels.isEmpty()) empty(rows,"No matching conversations","Try a name, channel, or message.");
        if (network.equals(radio) && moreHistory && (data.incoming.size() >= historyLimit || data.outgoing.size() >= historyLimit)) {
            rows.addView(ui.pill("Load older conversations",false,this::older),margins(-2,-2,0,8,0,8));
        }
    }

    private void conversationRow(LinearLayout parent, Conversations.Thread entry,String network) {
        Conversations.Message latest = entry.latest();
        String description = latest == null ? entry.channel ? "Channel " + entry.address : "Private message" : latest.body;
        String trailing = latest == null ? "" : shortTime(latest.time);
        LinearLayout row = item(parent, entry.channel ? "channel" : "person", entry.title, description,
                trailing, () -> { switchForThread(network); openThread(entry.key()); });
        if (combined) {
            TextView tag = ui.label(network,11,ui.accent);
            tag.setPadding(dp(6),0,0,0);
            row.addView(tag);
        }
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
        rows.setPadding(dp(12),dp(7),dp(12),dp(7));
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
        bubble.setPadding(dp(10),dp(7),dp(10),dp(5));
        String sender = !message.bot.isEmpty() ? "Bot · " + message.bot : message.sender;
        if (!sender.isEmpty()) bubble.addView(ui.label(sender,12,ui.accent),margins(-1,-2,0,0,0,3));
        bubble.setOnLongClickListener(view -> { messageOptions(message); return true; });
        TextView body = ui.label(message.body,16,ui.text);
        body.setMaxWidth(Math.min(dp(480),getResources().getDisplayMetrics().widthPixels - dp(106)));
        body.setOnLongClickListener(view -> { messageOptions(message); return true; });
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
        LinearLayout.LayoutParams placement = margins(-2,-2,message.outgoing ? 48 : 0,2,message.outgoing ? 0 : 48,2);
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
            if (node != null && (!favoritesOnly || favorite(node.optString("key"))) && (nodeRole.equals("All types") || nodeRole.equals(nodeType(node.optString("key")))) &&
                    Conversations.matches(needle,Conversations.contactName(node),node.optString("name"),
                            node.optString("key"),nodeType(node.optString("key")))) list.add(node);
        }
        list.sort((a,b) -> {
            int favorites = Boolean.compare(favorite(b.optString("key")),favorite(a.optString("key")));
            if (favorites != 0) return favorites;
            if (nodeSort.equals("Last heard")) {
                int newest = Long.compare(lastHeard(b),lastHeard(a));
                if (newest != 0) return newest;
            } else if (nodeSort.equals("Distance")) {
                double da=distanceKm(a),db=distanceKm(b);
                int nearest=Double.compare(Double.isNaN(da)?Double.POSITIVE_INFINITY:da,
                        Double.isNaN(db)?Double.POSITIVE_INFINITY:db);
                if (nearest!=0) return nearest;
            }
            return Conversations.contactName(a).compareToIgnoreCase(Conversations.contactName(b));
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
                    role + "  ·  " + (lastHeard(node)>0 ? shortTime(lastHeard(node)*1000) : Conversations.shortKey(key)) + (node.optInt("hidden") != 0 ? "  ·  Hidden" : ""),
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
        int type = prefs.getInt("node:" + scope() + "|" + key,0);
        if (catalog != null) for (int i=0;i<catalog.contacts.length();i++) {
            JSONObject entry = catalog.contacts.optJSONObject(i);
            if (entry != null && key.equals(entry.optString("key"))) type = entry.optInt("type",type);
        }
        switch (type) {
            case 1: return "Companion";
            case 2: return "Repeater";
            case 3: return "Room server";
            case 4: return "Sensor";
            default: return "Mesh node";
        }
    }

    private void loadNodeTypes() {
        String endpoint = origin(), network = radio, key = scope();
        submit(() -> {
            JSONObject response=HubClient.request(endpoint,"/api/messages/" + network,"GET",null);
            try { response.put("phone_fix",HubClient.request(endpoint,"/api/map","GET",null).optJSONObject("gps")); }
            catch (Exception missing) { /* Position is optional. */ }
            return response;
        }, response -> {
            if (scope().equals(key)) phoneFix=response.optJSONObject("phone_fix");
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
        form.addView(address,margins(-1,-2,0,0,0,8));
        form.addView(ui.label(nodeSummary(contact),13,ui.muted),margins(-1,-2,0,0,0,8));
        AlertDialog[] detailDialog = new AlertDialog[1];
        if (hasNodeLocation(contact)) form.addView(ui.pill("Show on map",false,() -> {
            detailDialog[0].dismiss();
            mapNode = key;
            followMap = false;
            if (radio.equals("USA")) mapUsa = true; else mapPhilly = true;
            selectTab(Tab.MAP);
        }),margins(-2,-2,0,0,0,8));
        form.addView(ui.label("Contact alias",13,ui.muted));
        EditText alias = field("Alias",contact.optString("alias"),true);
        form.addView(alias,margins(-1,-2,0,5,0,8));
        Switch hidden = toggle("Hide from new conversation picker",contact.optInt("hidden") != 0);
        form.addView(hidden);
        detailDialog[0] = new AlertDialog.Builder(this).setTitle(Conversations.contactName(contact)).setView(form)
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
        LinearLayout body=pageScroll();
        section(body,radio+" automatic replies");
        TextView status=ui.label("Loading rules…",14,ui.muted);
        body.addView(status);
        String endpoint=origin(),network=radio;
        submit(() -> {
            JSONObject data=HubClient.request(endpoint,"/api/rules/"+network,"GET",null);
            try { data.put("activity",HubClient.request(endpoint,"/api/bot-activity/"+network,"GET",null)); }
            catch (Exception noActivity) { /* Build 2 continues to support rule editing. */ }
            return data;
        },data -> {
            if (!isVisible(body)||tab!=Tab.BOTS||!radio.equals(network)||!origin().equals(endpoint)) return;
            body.removeView(status);
            JSONArray rules=data.optJSONArray("rules");
            JSONObject activity=object(data,"activity");
            JSONArray totals=activity.optJSONArray("totals"), recent=activity.optJSONArray("recent");
            if (rules==null) return;
            for (int i=0;i<rules.length();i++) {
                JSONObject rule=rules.optJSONObject(i);
                if (rule==null) continue;
                int index=i;
                String trigger=rule.optString("trigger");
                String caption="Activity unavailable";
                if (totals!=null) {
                    caption="0 responses";
                    for(int j=0;j<totals.length();j++) {
                        JSONObject total=totals.optJSONObject(j);
                        if (total==null||!trigger.equals(total.optString("trigger"))) continue;
                        caption=total.optInt("count")+" responses · last "+shortTime(Math.round(total.optDouble("last",0)*1000));
                    }
                }
                LinearLayout line=item(body,"bot",trigger,caption,"",() -> editBot(endpoint,network,rules,index));
                Switch enabled=toggle("",rule.optInt("enabled")!=0);
                enabled.setContentDescription("Enable "+trigger);
                enabled.setOnCheckedChangeListener((view,checked) -> {
                    try {
                        rule.put("enabled",checked?1:0);
                        persistBots(endpoint,network,rules);
                    } catch (org.json.JSONException error) { toast("Unable to change rule"); }
                });
                line.addView(enabled,lp(-2,44));
            }
            body.addView(ui.pill("Add rule",true,() -> editBot(endpoint,network,rules,-1)),margins(-2,-2,0,4,0,8));
            section(body,"Recent activity");
            if (recent==null || recent.length()==0) empty(body,"No recorded activity",
                    recent==null?"This Pi does not report bot history.":"Triggered responses will appear here.");
            else for(int i=0;i<Math.min(15,recent.length());i++) {
                JSONObject event=recent.optJSONObject(i);
                if (event==null) continue;
                TextView row=ui.label(shortTime(Math.round(event.optDouble("at",0)*1000))+" · "+event.optString("trigger")+
                        " · Channel "+event.optInt("channel")+" · "+event.optString("status"),13,ui.muted);
                body.addView(row,margins(-1,-2,4,5,0,6));
            }
        },() -> { if (isVisible(body)) {
            status.setText("Could not load rules");
            body.addView(ui.pill("Retry",false,() -> show(false)),margins(-2,-2,0,10,0,0));
        }},false);
    }

    private void editBot(String endpoint,String network,JSONArray rules,int index) {
        if (index<0&&rules.length()>=30) { toast("Up to 30 rules per network."); return; }
        JSONObject rule=index<0?new JSONObject():rules.optJSONObject(index);
        LinearLayout form=dialogFields();
        Switch enabled=toggle("Rule enabled",index<0||rule.optInt("enabled")!=0);
        EditText trigger=field("!command",rule.optString("trigger"),true);
        EditText reply=field("Reply message",rule.optString("reply"),false);
        EditText channel=field("Optional channel 0–7",rule.isNull("channel")?"":rule.optString("channel"),true);
        channel.setInputType(InputType.TYPE_CLASS_NUMBER);
        form.addView(enabled);
        for(EditText input:new EditText[]{trigger,reply,channel}) form.addView(input,margins(-1,-2,0,4,0,5));
        AlertDialog.Builder builder=new AlertDialog.Builder(this).setTitle(index<0?"New "+network+" rule":"Edit "+network+" rule")
                .setView(form).setNegativeButton("Cancel",null).setPositiveButton("Save",null);
        if(index>=0) builder.setNeutralButton("Remove",(dialog,id) -> {rules.remove(index);persistBots(endpoint,network,rules);});
        AlertDialog editor=builder.create();
        editor.setOnShowListener(ignored -> editor.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String command=trigger.getText().toString().trim(),text=reply.getText().toString().trim(),slot=channel.getText().toString();
            if (!command.matches("![\\p{L}\\p{N}_-]{1,40}")||text.isEmpty()||text.startsWith("!")||
                    text.getBytes(StandardCharsets.UTF_8).length>120||(!slot.isEmpty()&&!slot.matches("[0-7]"))) {
                toast("Enter a !command, a non-command reply of up to 120 bytes, and an optional channel 0–7.");
                return;
            }
            try {
                rules.put(index<0?rules.length():index,new JSONObject().put("trigger",command).put("reply",text)
                        .put("enabled",enabled.isChecked()?1:0).put("channel",slot.isEmpty()?JSONObject.NULL:Integer.valueOf(slot)));
                editor.dismiss(); persistBots(endpoint,network,rules);
            } catch (org.json.JSONException error) { toast("Invalid rule"); }
        }));
        editor.show();
    }

    private void persistBots(String endpoint,String network,JSONArray rules) {
        JSONArray payload=new JSONArray();
        try {
            for(int i=0;i<rules.length();i++) {
                JSONObject rule=rules.getJSONObject(i);
                payload.put(new JSONObject().put("trigger",rule.getString("trigger")).put("reply",rule.getString("reply"))
                    .put("enabled",rule.optInt("enabled")!=0).put("channel",rule.opt("channel")));
            }
        } catch (org.json.JSONException error) { toast("Invalid rule"); return; }
        submit(() -> HubClient.request(endpoint,"/api/rules/"+network,"POST",new JSONObject().put("rules",payload)),
                result -> {if (tab==Tab.BOTS&&radio.equals(network)&&origin().equals(endpoint))show(false);},
                () -> {if (tab==Tab.BOTS&&radio.equals(network)&&origin().equals(endpoint))show(false);},true);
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
                    phoneFix = null;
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
        floating(actions,"search","Find map node",this::mapNodeSearch);
        floating(actions,"map","Fit all markers",() -> mapAction("if(typeof fitMesh==='function')fitMesh()"));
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
        boolean[] choices = {mapUsa,mapPhilly,showTraffic,followMap,darkMap};
        new AlertDialog.Builder(this).setTitle("Map layers")
                .setMultiChoiceItems(new String[]{"USA","Philly","Observed packet traffic","Follow phone","Dark basemap"},choices,(dialog,index,checked) -> {
                    switch(index) {
                        case 0: mapUsa=checked; break;
                        case 1: mapPhilly=checked; break;
                        case 2: showTraffic=checked; break;
                        case 3: followMap=checked; break;
                        default: darkMap=checked; prefs.edit().putBoolean("dark_map",checked).apply();
                    }
                    applyMapLayers();
                }).setPositiveButton("Done",null).show();
    }

    private void applyMapLayers() {
        mapAction("(function(){var u=document.getElementById('usa'),p=document.getElementById('philly');"
                + "if(u&&p){u.checked=" + mapUsa + ";p.checked=" + mapPhilly + ";refresh();}"
                + "if(typeof setMapDark==='function')setMapDark(" + darkMap + ");"
                + "if(typeof showTraffic==='function')showTraffic(" + showTraffic + ");"
                + "if(typeof followGPS==='function')followGPS(" + followMap + ");})()");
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
                if (!mapSearch.isEmpty()) mapAction("if(typeof findNodes==='function')findNodes(" + JSONObject.quote(mapSearch) + ")");
                if (!mapNode.isEmpty()) {
                    mapAction("if(typeof locateNode==='function')locateNode(" + JSONObject.quote(mapNode) + "," + JSONObject.quote(radio) + ")");
                    mapNode = "";
                }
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

    private void home() {
        title("Home","refresh","Refresh radio status",this::updateHome);
        homeContent = pageScroll();
        paintHome();
        updateHome();
    }

    private void updateHome() {
        if (homeContent == null || loadingHome || android.os.SystemClock.elapsedRealtime() < nextHomeUpdate) return;
        loadingHome = true;
        nextHomeUpdate = android.os.SystemClock.elapsedRealtime()+5000;
        String endpoint = origin();
        submit(() -> {
            try { return HubClient.request(endpoint,"/api/monitor","GET",null).getJSONObject("radios"); }
            catch (Exception missing) { return HubClient.request(endpoint,"/api/status","GET",null).getJSONObject("radios"); }
        },data -> {
            loadingHome = false;
            if (!origin().equals(endpoint) || homeContent == null) return;
            telemetry = data;
            telemetryOrigin = endpoint;
            paintHome();
        }, () -> { loadingHome = false; if (homeContent != null) paintHome(); },false);
    }

    private boolean loadingHome;
    private long nextHomeUpdate;

    private void paintHome() {
        if (homeContent == null) return;
        homeContent.removeAllViews();
        if (!origin().equals(telemetryOrigin)) telemetry = new JSONObject();
        section(homeContent,"Radios");
        for (String network : HubClient.NETWORKS) {
            JSONObject data = object(telemetry,network);
            JSONObject identity = object(data,"info"), core = object(data,"core"),
                    signal = object(data,"signal"), packets = object(data,"packets");
            LinearLayout radioCard = card(homeContent);
            boolean online = data.has("online") ? data.optBoolean("online") : store.online(origin()+"|"+network);
            String name = identity.optString("name","");
            LinearLayout header = ui.row();
            TextView main = ui.strong(name.isEmpty() ? network : name,17);
            header.addView(main,new LinearLayout.LayoutParams(0,-2,1));
            header.addView(ui.label(network + " · " + (online ? "Online" : "Offline"),12,online ? ui.accent : ui.muted));
            radioCard.addView(header);
            metricRow(radioCard,"Frequency",value(identity,"radio_freq"," MHz"),"Bandwidth",value(identity,"radio_bw"," kHz"));
            metricRow(radioCard,"Spreading factor",value(identity,"radio_sf",""),"Coding rate",
                    identity.has("radio_cr") ? "4/" + identity.optInt("radio_cr") : "—");
            metricRow(radioCard,"Battery",online && core.optInt("battery_mv")>0 ?
                            String.format(Locale.US,"%.2f V",core.optInt("battery_mv")/1000d) : "—",
                    "Noise floor",online ? value(signal,"noise_floor"," dBm") : "—");
            metricRow(radioCard,"RSSI",online && signal.optInt("last_rssi")!=0 ? value(signal,"last_rssi"," dBm") : "—",
                    "SNR",online ? value(signal,"last_snr"," dB") : "—");
            metricRow(radioCard,"Packets RX / TX",online && packets.has("recv") ?
                            value(packets,"recv","") + " / " + value(packets,"sent","") : "—",
                    "Uptime",online ? value(core,"uptime_secs"," s") : "—");
            metricRow(radioCard,"Known nodes",value(data,"nodes",""),"Link",online ? "USB online" : "Unavailable");
        }
        section(homeContent,"Quick access");
        item(homeContent,"messages","Open chats","Channels and private messages","",() -> selectTab(Tab.MESSAGES));
        item(homeContent,"bot","Bot activity","Automatic replies and history","",() -> selectTab(Tab.BOTS));
        item(homeContent,"map","Network traffic","Live map and observed packet paths","",() -> selectTab(Tab.MAP));
        item(homeContent,"pin","GPS tracking",prefs.getString("status","Tracking stopped"),"",() -> selectTab(Tab.SETTINGS));
    }

    private JSONObject object(JSONObject object,String field) {
        JSONObject value = object.optJSONObject(field);
        return value == null ? new JSONObject() : value;
    }

    private String value(JSONObject data,String name,String unit) {
        Object result = data.opt(name);
        return result instanceof Number && Double.isFinite(((Number)result).doubleValue()) ? result + unit : "—";
    }

    private void metricRow(LinearLayout card,String left,String first,String right,String second) {
        LinearLayout row = ui.row();
        for (String[] pair : new String[][]{{left,first},{right,second}}) {
            LinearLayout metric = ui.column();
            metric.addView(ui.label(pair[0],11,ui.muted));
            metric.addView(ui.strong(pair[1],14),margins(-1,-2,0,3,0,0));
            row.addView(metric,new LinearLayout.LayoutParams(0,-2,1));
        }
        card.addView(row,margins(-1,-2,0,7,0,0));
    }

    private void more() {
        title("More",null,"",null);
        LinearLayout body = pageScroll();
        section(body,"Tools");
        item(body,"bot","Bots","Manage automatic replies for " + radio,"",() -> selectTab(Tab.BOTS));
        item(body,"tower","Radio configuration","Inspect both USB companions or change one network","",() -> selectTab(Tab.RADIO));
        item(body,"settings","Settings","Appearance, Pi connection, notifications and GPS","",() -> selectTab(Tab.SETTINGS));
        item(body,"sensor","Diagnostics","Pi dashboard and recent collector events","",() -> { dashboard=true; show(true); });
    }

    private Conversations readCatalog(String network) throws Exception {
        String key = origin()+"|"+network;
        return new Conversations(store.contacts(key),store.messages(key,"in",0,historyLimit),
                store.messages(key,"out",0,historyLimit),store.unread(key));
    }

    private void switchForThread(String network) {
        if (radio.equals(network)) return;
        radio=network;
        prefs.edit().putString("radio",network).apply();
        catalog=null;
        historyLimit=100;
        moreHistory=true;
    }

    private void refreshOtherNetwork() {
        String endpoint=origin(), network=radio.equals("USA")?"Philly":"USA", key=endpoint+"|"+network;
        submit(() -> {
            long cursor=store.cursor(key);
            JSONObject result=HubClient.request(endpoint,"/api/sync/"+network+(cursor<0?"":"?after="+cursor),"GET",null);
            store.apply(key,result,true);
            return result;
        },result -> { if (tab==Tab.MESSAGES && combined && thread==null) renderCatalog(); },null,false);
    }

    private void messageOptions(Conversations.Message message) {
        boolean resend = message.outgoing && java.util.Arrays.asList("failed","unconfirmed","ACK timed out").contains(message.status);
        String[] actions = resend ? new String[]{"Details","Copy","Reply","Resend"} : new String[]{"Details","Copy","Reply"};
        new AlertDialog.Builder(this).setTitle("Message options").setItems(actions,(dialog,index) -> {
            if (index==0) {
                String detail=radio+" · "+currentThreadTitle()+"\n"+DateFormat.getDateTimeInstance().format(new Date(message.time))
                    +"\n"+(message.outgoing?message.status:message.sender.isEmpty()?"Incoming":message.sender)
                    +(message.bot.isEmpty()?"":"\nBot trigger: "+message.bot);
                new AlertDialog.Builder(this).setTitle("Message details").setMessage(detail).setPositiveButton("Done",null).show();
            } else if (index==1) {
                getSystemService(android.content.ClipboardManager.class).setPrimaryClip(
                        android.content.ClipData.newPlainText("Mesh message",message.body));
            } else if (composer!=null) {
                if (index==3) {
                    new AlertDialog.Builder(this).setTitle("Resend message?")
                            .setMessage("The original may already have reached the mesh. This sends a new copy.")
                            .setNegativeButton("Cancel",null).setPositiveButton("Resend",(confirm,which) -> retryMessage(message.body)).show();
                } else {
                    String quote=message.body.length()<=35?message.body:message.body.substring(0,35)+"…";
                    composer.getText().insert(composer.getSelectionStart(),"> "+quote.replace('\n',' ')+"\n");
                    composer.requestFocus();
                    getSystemService(InputMethodManager.class).showSoftInput(composer,InputMethodManager.SHOW_IMPLICIT);
                }
            }
        }).show();
    }

    private void retryMessage(String body) {
        if (thread==null || !thread.matches("(channel:[0-7]|direct:[a-f0-9]{64})")) return;
        String endpoint=origin(), network=radio;
        String[] destination=thread.split(":",2);
        submit(() -> HubClient.request(endpoint,"/api/messages/"+network,"POST",new JSONObject().put("kind",destination[0])
                .put("target",destination[1]).put("body",body).put("request_id",UUID.randomUUID().toString())),
                result -> refresh(true),null,true);
    }

    private void contactsRerender() { show(false); }

    private void nodeFilters() {
        String[] roles={"All types","Companion","Repeater","Room server","Sensor","Mesh node"};
        LinearLayout fields=dialogFields();
        android.widget.Spinner role=new android.widget.Spinner(this), sort=new android.widget.Spinner(this);
        android.widget.ArrayAdapter<String> roleAdapter=new android.widget.ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,roles);
        role.setAdapter(roleAdapter);
        role.setSelection(Math.max(0,java.util.Arrays.asList(roles).indexOf(nodeRole)));
        sort.setAdapter(new android.widget.ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"Name","Last heard","Distance"}));
        sort.setSelection(nodeSort.equals("Name")?0:nodeSort.equals("Last heard")?1:2);
        fields.addView(ui.label("Node type",13,ui.muted)); fields.addView(role,lp(-1,48));
        fields.addView(ui.label("Sort",13,ui.muted)); fields.addView(sort,lp(-1,48));
        new AlertDialog.Builder(this).setTitle("Filter nodes").setView(fields).setNegativeButton("Cancel",null)
                .setPositiveButton("Apply",(dialog,which) -> {
                    nodeRole=(String)role.getSelectedItem(); nodeSort=(String)sort.getSelectedItem(); renderCatalog();
                }).show();
    }

    private long lastHeard(JSONObject node) {
        return Math.max(node.optLong("last_advert",0),node.optLong("observed_at",0));
    }

    private boolean hasNodeLocation(JSONObject node) {
        double lat=node.optDouble("adv_lat"),lon=node.optDouble("adv_lon");
        return Math.abs(lat)<=90 && Math.abs(lon)<=180 && (lat!=0 || lon!=0);
    }

    private String nodeSummary(JSONObject node) {
        return nodeType(node.optString("key"))+"\nLast heard: "+(lastHeard(node)==0?"Unavailable":
                DateFormat.getDateTimeInstance().format(new Date(lastHeard(node)*1000)))
                +"\nObserved hops: "+value(node,"observed_hops","")
                +"  ·  SNR: "+value(node,"observed_snr"," dB")
                +"\nDistance from phone: "+(Double.isFinite(distanceKm(node))?String.format(Locale.US,"%.2f km",distanceKm(node)):"Unavailable")
                +"\nAdvertised position: "+(hasNodeLocation(node)?String.format(Locale.US,"%.5f, %.5f",node.optDouble("adv_lat"),node.optDouble("adv_lon")):"Unavailable");
    }

    private double distanceKm(JSONObject node) {
        if (!hasNodeLocation(node)||phoneFix==null||HubClient.staleFix(Math.round(phoneFix.optDouble("timestamp",0)*1000),System.currentTimeMillis()))
            return Double.NaN;
        double lat=Math.toRadians(phoneFix.optDouble("latitude")), target=Math.toRadians(node.optDouble("adv_lat"));
        double dlat=(target-lat)/2, dlon=Math.toRadians(node.optDouble("adv_lon")-phoneFix.optDouble("longitude"))/2;
        double a=Math.pow(Math.sin(dlat),2)+Math.cos(lat)*Math.cos(target)*Math.pow(Math.sin(dlon),2);
        return 6371.0088*2*Math.asin(Math.sqrt(Math.max(0,Math.min(1,a))));
    }

    private void mapNodeSearch() {
        LinearLayout fields=dialogFields();
        EditText input=field("Node name or public key",mapSearch,true);
        fields.addView(input);
        new AlertDialog.Builder(this).setTitle("Find map nodes").setView(fields).setNegativeButton("Cancel",null)
                .setNeutralButton("Clear",(dialog,which) -> {mapSearch=""; mapAction("if(typeof findNodes==='function')findNodes('')");})
                .setPositiveButton("Find",(dialog,which) -> {
                    mapSearch=input.getText().toString();
                    mapAction("if(typeof findNodes==='function'){findNodes("+JSONObject.quote(mapSearch)+");}");
                }).show();
    }

    private void radioSettings() {
        title("Radio configuration","refresh","Refresh radio information",() -> show(false));
        LinearLayout body=pageScroll();
        for (String network : HubClient.NETWORKS) {
            section(body,network);
            item(body,"tower","Radio information",network+" USB companion","",() -> radioDetail(network));
            item(body,"channel","Channel management","View and edit channel slots","",() -> channelList(network));
        }
    }

    private void radioDetail(String network) {
        String endpoint=origin();
        submit(() -> HubClient.request(endpoint,"/api/monitor","GET",null),data -> {
            JSONObject info=object(object(object(data,"radios"),network),"info");
            new AlertDialog.Builder(this).setTitle(network+" · "+info.optString("name","Radio"))
                    .setMessage("Frequency: "+value(info,"radio_freq"," MHz")+"\nBandwidth: "+value(info,"radio_bw"," kHz")
                            +"\nSpreading factor: "+value(info,"radio_sf","")+"\nCoding rate: "+value(info,"radio_cr",""))
                    .setPositiveButton("Done",null).setNeutralButton("Configure",(dialog,id) -> radioEditor(network,info)).show();
        },null,true);
    }

    private void radioEditor(String network,JSONObject info) {
        LinearLayout fields=dialogFields();
        EditText frequency=field("Frequency (MHz)",info.optString("radio_freq",""),true);
        EditText bandwidth=field("Bandwidth (kHz)",info.optString("radio_bw",""),true);
        EditText spreading=field("Spreading factor",info.optString("radio_sf",""),true);
        EditText coding=field("Coding rate",info.optString("radio_cr",""),true);
        for (EditText input : new EditText[]{frequency,bandwidth,spreading,coding}) {
            input.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL);
            fields.addView(input,margins(-1,-2,0,0,0,5));
        }
        new AlertDialog.Builder(this).setTitle("Configure "+network).setView(fields).setNegativeButton("Cancel",null)
                .setPositiveButton("Review",(dialog,id) -> {
                    try {
                        double freq=Double.parseDouble(frequency.getText().toString()),bw=Double.parseDouble(bandwidth.getText().toString());
                        int sf=Integer.parseInt(spreading.getText().toString()),cr=Integer.parseInt(coding.getText().toString());
                        if (!Double.isFinite(freq)||freq<902||freq>928||!(bw==62.5||bw==125||bw==250||bw==500)||sf<7||sf>12||cr<5||cr>8)
                            throw new IllegalArgumentException();
                        confirmCommand(network,"Applying these settings may interrupt communication on "+network+".",
                                new JSONObject().put("action","radio").put("freq",freq).put("bw",bw).put("sf",sf).put("cr",cr));
                    } catch (Exception error) { toast("Use 902–928 MHz, bandwidth 62.5/125/250/500, SF 7–12 and CR 5–8."); }
                }).show();
    }

    private void channelList(String network) {
        String endpoint=origin();
        submit(() -> HubClient.request(endpoint,"/api/radio/"+network,"GET",null),data -> {
            JSONArray channels=data.optJSONArray("channels");
            String[] slots=new String[8],names=new String[8];
            for (int i=0;i<slots.length;i++) { names[i]=""; slots[i]="Slot "+i+" · Unavailable"; }
            if (channels!=null) for (int i=0;i<channels.length();i++) {
                JSONObject channel=channels.optJSONObject(i);
                if (channel==null) continue;
                int slot=channel.optInt("slot",-1);
                if (slot<0||slot>=slots.length) continue;
                names[slot]=channel.optString("name","");
                slots[slot]="Slot "+slot+" · "+(names[slot].isEmpty()?"Empty":names[slot]);
            }
            JSONArray commands=data.optJSONArray("commands");
            String last=commands!=null && commands.length()>0 ? " · "+commands.optJSONObject(0).optString("state") : "";
            new AlertDialog.Builder(this).setTitle(network+" channels"+last)
                    .setItems(slots,(dialog,slot) -> channelEditor(network,slot,names[slot])).setNegativeButton("Done",null).show();
        },null,true);
    }

    private void channelEditor(String network,int slot,String existing) {
        LinearLayout fields=dialogFields();
        EditText name=field("#Public or private name",existing,true);
        EditText key=field("Private key · 32 hex characters","",true);
        key.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        fields.addView(name); fields.addView(key,margins(-1,-2,0,7,0,0));
        new AlertDialog.Builder(this).setTitle(network+" · Slot "+slot).setView(fields).setNegativeButton("Cancel",null)
                .setPositiveButton("Review",(dialog,id) -> {
                    String label=name.getText().toString().trim(),secret=key.getText().toString().trim();
                    if (label.isEmpty() || label.getBytes(StandardCharsets.UTF_8).length>31 ||
                            (label.startsWith("#") ? label.length()==1 || !secret.isEmpty() : !secret.matches("[a-fA-F0-9]{32}"))) {
                        toast("Use a #name with no key, or a private name with a 32-character hexadecimal key.");
                        return;
                    }
                    try {
                        confirmCommand(network,"Replacing slot "+slot+" may prevent peers using the old channel from hearing you.",
                                new JSONObject().put("action","channel").put("slot",slot).put("name",label).put("secret",secret));
                    } catch (org.json.JSONException error) { toast("Invalid channel"); }
                }).show();
    }

    private void confirmCommand(String network,String warning,JSONObject command) {
        LinearLayout fields=dialogFields();
        fields.addView(ui.label(warning,14,ui.text));
        EditText token=field("Pi radio admin token","",true);
        token.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        fields.addView(token,margins(-1,-2,0,8,0,0));
        String endpoint=origin();
        new AlertDialog.Builder(this).setTitle("Confirm "+network+" change").setView(fields).setNegativeButton("Cancel",null)
                .setPositiveButton("Apply",(dialog,id) -> {
                    String access=token.getText().toString().trim();
                    if (access.length()<32) { toast("Enter the radio admin token from the Pi."); return; }
                    submit(() -> HubClient.request(endpoint,"/api/radio/"+network,"POST",command.put("confirm",true),access),
                            result -> pollRadioCommand(endpoint,network,result.optLong("id"),0),null,true);
                }).show();
    }

    private void pollRadioCommand(String endpoint,String network,long command,int attempt) {
        if (isDestroyed() || !origin().equals(endpoint)) return;
        submit(() -> HubClient.request(endpoint,"/api/radio/"+network,"GET",null),data -> {
            JSONArray commands=data.optJSONArray("commands");
            if (commands!=null) for (int i=0;i<commands.length();i++) {
                JSONObject candidate=commands.optJSONObject(i);
                if (candidate==null||candidate.optLong("id")!=command) continue;
                String state=candidate.optString("state");
                if (!state.equals("queued")&&!state.equals("applying")) { toast(network+" command "+state); return; }
            }
            if (attempt<18) handler.postDelayed(() -> pollRadioCommand(endpoint,network,command,attempt+1),2000);
            else toast(network+" command status unavailable");
        },null,true);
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
