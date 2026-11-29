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
        HOME("My Nodes","brand"), MESSAGES("Chats", "messages"), CONTACTS("Nodes", "person"), MAP("Map", "map"), MORE("Settings","settings"),
        RADIO("Radio configuration","tower"), TRAFFIC("Packet monitor","tower"),
        DISCOVERY("Discovered channels","channel"), PRESETS("Radio presets","tower"),
        BOTS("Bots", "bot"), SETTINGS("Settings", "settings");
        final String title, icon;
        Tab(String title, String icon) { this.title = title; this.icon = icon; }
    }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private SharedPreferences prefs;
    private HubStore store;
    private PiCredentials piCredentials;
    private String unlockedPiOrigin="",unlockedPiToken="";
    private String chatFilter="All";
    private HubUi ui;
    private HubPresentation presentation;
    private boolean inboxSearch;
    private String settingsScope="All";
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
            if (tab == Tab.TRAFFIC) updateTraffic(false);
            paintReception();updateReception();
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
        presentation = new HubPresentation(ui);
        store = HubStore.get(this);
        piCredentials=new PiCredentials(getSharedPreferences("pi-admin-encrypted",MODE_PRIVATE));
        radio = prefs.getString("radio", "USA");
        combined = prefs.getBoolean("combined_inbox",false);
        darkMap = prefs.getBoolean("dark_map",dark);
        basemap=prefs.getString("basemap",dark?"Dark":"Street");
        if (state != null) {
            tab = Tab.valueOf(state.getString("tab", Tab.HOME.name()));
            thread = state.getString("thread");
            threadReturn = Tab.valueOf(state.getString("threadReturn", Tab.MESSAGES.name()));
            showAllChannels = state.getBoolean("allChannels");
            dashboard = state.getBoolean("dashboard");
            query = state.getString("query", "");
            settingsScope = state.getString("settingsScope", "All");
            inboxSearch = state.getBoolean("inboxSearch");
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
        state.putString("settingsScope", settingsScope);
        state.putBoolean("inboxSearch", inboxSearch);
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
        } else if (tab == Tab.BOTS || tab == Tab.SETTINGS || tab == Tab.RADIO || tab == Tab.TRAFFIC || tab == Tab.DISCOVERY || tab == Tab.PRESETS) {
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
        if(next!=Tab.SETTINGS)settingsScope="All";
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
        trafficContent = null;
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
                case TRAFFIC: trafficView(); break;
                case DISCOVERY: discovery(); break;
                case PRESETS: openPresets(); break;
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
        if (top.getVisibility() == View.GONE) {receptionIndicators.clear();return;}
        LinearLayout bar = ui.row();
        bar.setPadding(dp(12), 0, dp(12), 0);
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
            boolean chats=tab==Tab.MESSAGES;
            if(!chats){
                ImageView logo = new ImageView(this);
                logo.setImageResource(R.drawable.ic_hub);
                logo.setContentDescription("Reception · open packet monitor");
                ui.action(logo,Color.TRANSPARENT,12,Color.TRANSPARENT,()->selectTab(Tab.TRAFFIC));
                bar.addView(logo,lp(40,48));
            }
            receptionBar(bar);
            TextView switcher=ui.strong(radio+" ▾",11);
            switcher.setGravity(Gravity.CENTER);
            switcher.setTextColor(ui.accent);
            switcher.setContentDescription(radio+" network · switch radio");
            ui.action(switcher,ui.tint,24,Color.TRANSPARENT,()->{
                android.widget.PopupMenu networks=new android.widget.PopupMenu(this,switcher);
                for(String option:HubClient.NETWORKS)networks.getMenu().add(option).setOnMenuItemClickListener(item->{
                    chooseRadio(option);return true;
                });
                networks.show();
            });
            bar.addView(switcher,margins(54,48,3,0,0,0));
            if(chats){
                bar.addView(ui.iconButton("search","Search conversations",Color.TRANSPARENT,ui.text,()->{
                    inboxSearch=!inboxSearch;
                    if(!inboxSearch){query="";hideKeyboard();}
                    show(false);
                }),lp(48,48));
                View overflow=ui.iconButton("overflow","Chat options",Color.TRANSPARENT,ui.text,()->{});
                overflow.setOnClickListener(this::chatMenu);
                bar.addView(overflow,lp(48,48));
            }
        }
        top.addView(bar);
        if(thread!=null||dashboard)receptionIndicators.clear();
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
        for (Tab option : new Tab[]{Tab.MESSAGES,Tab.CONTACTS,Tab.MAP,Tab.HOME,Tab.MORE}) {
            boolean selected = tab == option || option == Tab.MORE && (tab == Tab.BOTS || tab == Tab.SETTINGS || tab == Tab.RADIO || tab == Tab.TRAFFIC || tab == Tab.DISCOVERY || tab == Tab.PRESETS);
            LinearLayout button = ui.column();
            button.setMinimumHeight(dp(54));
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
        LinearLayout bar = presentation.toolbar(caption);
        if (action != null) bar.addView(ui.iconButton(action, a11y, Color.TRANSPARENT, ui.accent, onClick), lp(48,48));
        screen.addView(bar);
    }

    private void search(String hint) {
        EditText input=field(hint,query,true);
        watch(input,value->{
            query=value;
            if(tab==Tab.TRAFFIC)updateTraffic(true);else renderCatalog();
        });
        screen.addView(ui.searchBar(input),margins(-1,-2,16,4,16,9));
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
        if(inboxSearch || !query.isEmpty()) search("Search conversations");
        screen.addView(presentation.segments(new String[]{"All","Channels","Direct","Rooms"},chatFilter,choice->{
            chatFilter=choice;
            show(false);
        }),margins(-1,-2,14,0,14,6));
        rows = pageScroll();
        updateCatalog();
    }

    private void chatMenu(View anchor) {
        android.widget.PopupMenu menu = new android.widget.PopupMenu(this,anchor);
        menu.getMenu().add("New conversation").setOnMenuItemClickListener(item->{newConversation();return true;});
        menu.getMenu().add("Live Traffic").setOnMenuItemClickListener(item->{selectTab(Tab.TRAFFIC);return true;});
        menu.getMenu().add(combined ? "Switch to "+radio+" inbox" : "Show both networks").setOnMenuItemClickListener(item->{
            combined=!combined;
            prefs.edit().putBoolean("combined_inbox",combined).apply();
            show(false);
            if(combined && !prefs.getBoolean("mesh_enabled",true)) refreshOtherNetwork();
            return true;
        });
        menu.getMenu().add("Channel management").setOnMenuItemClickListener(item->{channelList(radio);return true;});
        menu.getMenu().add("Discover channels").setOnMenuItemClickListener(item->{selectTab(Tab.DISCOVERY);return true;});
        menu.getMenu().add("Refresh messages").setOnMenuItemClickListener(item->{refresh(true);return true;});
        menu.show();
    }

    private void contacts() {
        title("Nodes", "refresh", "Refresh contacts", () -> { refresh(true); loadNodeTypes(); });
        search("Search contacts");
        String selectedRole=nodeRole.equals("Companion")?"Chats":nodeRole.equals("Repeater")?"Repeaters":
                nodeRole.equals("Room server")?"Rooms":nodeRole.equals("Sensor")?"Sensors":"All";
        screen.addView(presentation.segments(new String[]{"All","Chats","Repeaters","Rooms","Sensors"},selectedRole,choice->{
            switch(choice){
                case "Chats": nodeRole="Companion";break;
                case "Repeaters": nodeRole="Repeater";break;
                case "Rooms": nodeRole="Room server";break;
                case "Sensors": nodeRole="Sensor";break;
                default: nodeRole="All types";break;
            }
            show(false);
        }),margins(-1,-2,14,0,14,4));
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
            JSONArray channels=store.channels(key);
            String signature = key + contacts + in + out + unread + channels;
            if (signature.equals(catalogSignature)) {
                if (thread != null) renderChat(false);
                else if (combined && tab == Tab.MESSAGES) renderCatalog();
                return;
            }
            catalog = new Conversations(contacts,in,out,unread,channels);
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
        ArrayList<Conversations.Thread> entries = new ArrayList<>();
        boolean hiddenChannels = false;
        for (Conversations.Thread entry : data.threads.values()) {
            if(chatFilter.equals("Channels")&&!entry.channel || chatFilter.equals("Direct")&&(entry.channel||data.isRoom(entry.address)) ||
                    chatFilter.equals("Rooms")&&(entry.channel||!data.isRoom(entry.address)))continue;
            Conversations.Message latest = entry.latest();
            boolean matches = Conversations.matches(filter, entry.title, entry.address,
                    entry.channel ? "channel " + entry.address : "private", latest == null ? "" : latest.body)
                    || entry.messages.stream().anyMatch(message -> Conversations.matches(filter, message.body));
            if(!matches)continue;
            boolean inactive = entry.channel && !data.configured(entry.address) && latest == null &&
                    entry.unread.isEmpty() && !entry.address.equals("0");
            if(inactive)hiddenChannels=true;
            if(!inactive||showAllChannels||!filter.isEmpty())entries.add(entry);
        }
        entries.sort((first,second)->{
            boolean firstPinned=first.channel&&prefs.getBoolean(channelPreference(network,first.address,"pin"),false);
            boolean secondPinned=second.channel&&prefs.getBoolean(channelPreference(network,second.address,"pin"),false);
            if(firstPinned!=secondPinned)return Boolean.compare(secondPinned,firstPinned);
            return Long.compare(second.latest()==null?0:second.latest().time,first.latest()==null?0:first.latest().time);
        });
        for(Conversations.Thread entry:entries)conversationRow(rows,entry,network,!entry.channel&&data.isRoom(entry.address));
        if(filter.isEmpty()&&hiddenChannels){
            rows.addView(ui.pill(showAllChannels?"Show active channels":"Show all channels",false,()->{
                showAllChannels=!showAllChannels;
                renderCatalog();
            }),margins(-2,-2,0,4,0,4));
        }
        if(entries.isEmpty()){
            String name=filter.isEmpty()?"No "+chatFilter.toLowerCase(Locale.ROOT)+" conversations":"No matching conversations";
            if(filter.isEmpty()&&chatFilter.equals("All"))name="No conversations yet";
            empty(rows,name,filter.isEmpty()?"Start a chat or select another filter.":"Try a name, channel, or message.");
        }
        if (network.equals(radio) && moreHistory && (data.incoming.size() >= historyLimit || data.outgoing.size() >= historyLimit)) {
            rows.addView(ui.pill("Load older conversations",false,this::older),margins(-2,-2,0,8,0,8));
        }
    }

    private void conversationRow(LinearLayout parent, Conversations.Thread entry,String network,boolean room) {
        Conversations.Message latest = entry.latest();
        String description = latest == null ? entry.channel ? "Channel " + entry.address : "Private message" : latest.body;
        String trailing = latest == null ? "" : shortTime(latest.time);
        String icon=entry.channel?"channel":room?"room":"person";
        LinearLayout row = presentation.listEntry(icon,entry.title,description,trailing,network,entry.unread.size(),
                () -> { switchForThread(network); openThread(entry.key()); });
        parent.addView(row);
        if(entry.channel) row.setOnLongClickListener(view->{channelOptions(network,entry);return true;});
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
        composer.setBackground(ui.shape(ui.raised,24,Color.TRANSPARENT));
        composer.setMinLines(1);
        composer.setMaxLines(4);
        composer.setMinHeight(dp(48));
        composer.setContentDescription("Message composer");
        line.addView(ui.iconButton("bot","Bot command library",ui.surface,ui.accent,this::commandLibrary),margins(43,48,0,0,4,0));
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
        boolean resolved = thread.startsWith("channel:") ?
                catalog==null || catalog.canSend(thread.substring(8)) : thread.matches("direct:[0-9a-f]{64}");
        counter.setText(resolved ? body.codePointCount(0,body.length()) + " chars · " + size + "/120 bytes" :
                "Conversation is read-only");
        counter.setTextColor(size > 120 || !resolved ? ui.danger : ui.muted);
        boolean enabled = size > 0 && size <= 120 && !sending && resolved;
        sendButton.setEnabled(enabled);
        sendButton.setAlpha(enabled ? 1f : .48f);
    }

    private void renderChat(boolean older) {
        if (catalog == null || chatScroll == null || thread == null) return;
        Conversations.Thread entry = catalog.thread(thread);
        if (active) store.markRead(scope(),entry.unread);
        updateComposer();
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
        LinearLayout messageRow=ui.column();
        LinearLayout bubble = ui.column();
        int fill = message.outgoing ? ui.tint : ui.surface;
        bubble.setBackground(ui.shape(message.outgoing ? fill : ui.raised, 18, Color.TRANSPARENT));
        bubble.setPadding(dp(10),dp(5),dp(10),dp(5));
        String sender = !message.bot.isEmpty() ? "Bot · " + message.bot : message.sender;
        if (!sender.isEmpty()) messageRow.addView(ui.label(sender,12,ui.accent),margins(-1,-2,0,0,0,3));
        bubble.setOnLongClickListener(view -> { messageOptions(message); return true; });
        TextView body = ui.label(message.body,14,ui.text);
        body.setMaxWidth(Math.min(dp(480),getResources().getDisplayMetrics().widthPixels - dp(106)));
        body.setOnLongClickListener(view -> { messageOptions(message); return true; });
        bubble.addView(body);
        messageRow.addView(bubble,new LinearLayout.LayoutParams(-2,-2));
        LinearLayout meta = ui.row();
        meta.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        int color = message.icon().equals("warning") ? ui.danger : message.icon().equals("clock") ? ui.pending : ui.muted;
        String note = shortTime(message.time);
        if (message.outgoing) {
            if (!message.status.isEmpty()) note += (note.isEmpty() ? "" : " · ") + message.status;
            meta.addView(ui.icon(message.icon(),color,15),lp(22,17));
        }
        if (!note.isEmpty()) meta.addView(ui.label(note,11,color));
        messageRow.addView(meta,margins(-1,-2,2,3,2,0));
        LinearLayout.LayoutParams placement = margins(-2,-2,message.outgoing ? 48 : 0,2,message.outgoing ? 0 : 48,2);
        placement.gravity = message.outgoing ? Gravity.END : Gravity.START;
        rows.addView(messageRow,placement);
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
                        store.messages(key,"out",0,historyLimit),store.unread(key),store.channels(key));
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
                .put("kind",parts[0]).put("target",Conversations.slot(parts[1])).put("channel_generation",Conversations.generation(parts[1])).put("body",body).put("request_id",id)), result -> {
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
        java.util.Map<String,LinearLayout> activityGroups=new java.util.LinkedHashMap<>();
        for(String name:new String[]{"Live · last 15 minutes","Recently heard · last day","Older or unknown"}){
            LinearLayout group=ui.column();group.setVisibility(View.GONE);rows.addView(group);activityGroups.put(name,group);
        }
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
            long elapsed=System.currentTimeMillis()/1000-lastHeard(node);
            String groupName=elapsed<900?"Live · last 15 minutes":elapsed<86400?"Recently heard · last day":"Older or unknown";
            LinearLayout group=activityGroups.get(groupName);
            if(group.getVisibility()!=View.VISIBLE){group.setVisibility(View.VISIBLE);section(group,groupName);}
            String hops=node.has("observed_hops")?(node.optInt("observed_hops")==0?" · Direct":" · "+node.optInt("observed_hops")+" hops"):"";
            LinearLayout line = presentation.listEntry(glyph,Conversations.contactName(node),
                    role + hops + "  ·  " + (lastHeard(node)>0 ? shortTime(lastHeard(node)*1000) : Conversations.shortKey(key)) + (node.optInt("hidden") != 0 ? "  ·  Hidden" : ""),
                    prettySignal(node,"observed_snr"," dB"),radio,0, () -> contactDialog(node));
            group.addView(line);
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
        if(nodeType(key).equals("Repeater"))form.addView(ui.pill("Repeater administration",false,()->repeaterDialog(contact)),margins(-2,-2,0,0,0,7));
        ScrollView scroll=new ScrollView(this);scroll.addView(form);
        android.app.Dialog detail=fullScreenPage(network+" · "+Conversations.contactName(contact),scroll);
        form.addView(ui.pill("Copy public key",false,()->copyText("Mesh public key",key)));
        form.addView(ui.pill("Message",false,()->{
            if(!endpoint.equals(origin())||!network.equals(radio)){toast("The active network changed.");return;}
            detail.dismiss();openThread("direct:"+key);
        }));
        if(hasNodeLocation(contact))form.addView(ui.pill("Show on map",false,()->{
            if(!endpoint.equals(origin())||!network.equals(radio)){toast("The active network changed.");return;}
            detail.dismiss();mapNode=key;followMap=false;
            if(network.equals("USA"))mapUsa=true;else mapPhilly=true;
            selectTab(Tab.MAP);
        }));
        section(form,"Contact settings");
        EditText alias=field("Alias",contact.optString("alias"),true);
        form.addView(alias,margins(-1,-2,0,5,0,8));
        Switch hidden=toggle("Hide from new conversation picker",contact.optInt("hidden")!=0);
        form.addView(hidden);
        form.addView(ui.pill("Save contact",true,()->{
            if(!endpoint.equals(origin())||!network.equals(radio)){toast("The active network changed.");return;}
            String name=alias.getText().toString();boolean hide=hidden.isChecked();
            submit(()->HubClient.request(endpoint,"/api/contacts/"+network+"/"+key,"POST",
                    new JSONObject().put("alias",name).put("hidden",hide)),
                    result->{detail.dismiss();refresh(false);},null,true);
        }));
    }

    private void bots() {
        title("Bots","settings","Response limits",()->botPolicy(origin(),radio));
        LinearLayout body=pageScroll();
        section(body,radio+" automatic replies");
        body.addView(ui.pill("Command library and templates",false,this::commandLibrary),margins(-2,-2,0,4,0,8));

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
            LinearLayout ruleGroup=card(body);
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
                LinearLayout line=item(ruleGroup,"bot",trigger,caption,"",() -> editBot(endpoint,network,rules,index));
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
                        " · "+(event.isNull("channel")?"Direct":"Channel "+event.optInt("channel"))+" · "+event.optString("status"),13,ui.muted);
                body.addView(row,margins(-1,-2,4,5,0,6));
            }
        },() -> { if (isVisible(body)) {
            status.setText("Could not load rules");
            body.addView(ui.pill("Retry",false,() -> show(false)),margins(-2,-2,0,10,0,0));
        }},false);
    }

    private void botPolicy(String endpoint,String network){
        submit(()->HubClient.request(endpoint,"/api/bot-policy/"+network,"GET",null),data->{
            LinearLayout form=dialogFields();
            ScrollView scroll=new ScrollView(this);scroll.addView(form);
            EditText cooldown=field("Cooldown (seconds)",data.optString("cooldown"),true);
            EditText burst=field("Replies per ten minutes",data.optString("burst"),true);
            form.addView(ui.label("Cooldown (seconds) · 30–600",13,ui.muted));
            form.addView(cooldown);
            form.addView(ui.label("Replies per ten minutes · 1–8",13,ui.muted),margins(-1,-2,0,10,0,0));
            form.addView(burst);
            Switch direct=toggle("Reply to direct commands",data.optBoolean("direct"));
            form.addView(direct);
            for(EditText control:new EditText[]{cooldown,burst})control.setInputType(InputType.TYPE_CLASS_NUMBER);
            android.app.Dialog page=fullScreenPage(network+" bot limits",scroll);
            form.addView(ui.pill("Save limits",true,()->{
                try{
                    int seconds=Integer.parseInt(cooldown.getText().toString());
                    int count=Integer.parseInt(burst.getText().toString());
                    if(seconds<30||seconds>600||count<1||count>8){toast("Use the limits shown above.");return;}
                    JSONObject update=new JSONObject().put("cooldown",seconds).put("burst",count).put("direct",direct.isChecked());
                    withAdmin(endpoint,token->submit(()->HubClient.request(endpoint,"/api/bot-policy/"+network,"POST",update,token),
                            saved->{page.dismiss();toast(network+" limits saved");},null,true));
                }catch(NumberFormatException|org.json.JSONException invalid){toast("Enter numeric limits.");}
            }),margins(-2,-2,0,10,0,0));
        },null,true);
    }

    private void editBot(String endpoint,String network,JSONArray rules,int index) {
        if (index<0&&rules.length()>=30) { toast("Up to 30 rules per network."); return; }
        JSONObject rule=index<0?new JSONObject():rules.optJSONObject(index);
        LinearLayout form=dialogFields();
        ScrollView scroll=new ScrollView(this);scroll.addView(form);
        Switch enabled=toggle("Rule enabled",index>=0&&rule.optInt("enabled")!=0);
        EditText trigger=field("!command",rule.optString("trigger"),true);
        EditText reply=field("Reply message",rule.optString("reply"),false);
        form.addView(enabled);
        form.addView(trigger,margins(-1,-2,0,4,0,8));
        form.addView(reply,margins(-1,-2,0,4,0,8));
        TextView scopeLabel=ui.label("Channel",13,ui.muted);
        form.addView(scopeLabel);
        String[] channelNames=new String[9];channelNames[0]="Any channel";
        for(int i=1;i<channelNames.length;i++)channelNames[i]="Channel "+(i-1);
        try{
            JSONArray cached=store.channels(endpoint+"|"+network);
            for(int i=0;cached!=null&&i<cached.length();i++){
                JSONObject row=cached.optJSONObject(i);if(row==null)continue;
                int slot=row.optInt("slot",-1);String name=row.optString("name");
                if(slot>=0&&slot<8&&!name.isEmpty())channelNames[slot+1]=name+" · "+slot;
            }
        }catch(Exception unavailable){ /* Uncached channels retain their slot labels. */ }
        android.widget.Spinner channel=new android.widget.Spinner(this);
        android.widget.ArrayAdapter<String> adapter=new android.widget.ArrayAdapter<>(this,android.R.layout.simple_spinner_item,channelNames);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        channel.setAdapter(adapter);channel.setSelection(Math.max(0,Math.min(8,rule.optInt("channel",-1)+1)));
        channel.setContentDescription("Bot channel");
        form.addView(channel,margins(-1,48,0,0,0,8));
        EditText argument=field("Preview argument, e.g. Airport","",true);
        form.addView(argument,margins(-1,-2,0,8,0,4));
        TextView result=ui.label("",14,ui.muted);
        android.app.Dialog editor=fullScreenPage(index<0?"New "+network+" rule":"Edit "+network+" rule",scroll);
        Consumer<Boolean> submitRule=preview->{
            if(!endpoint.equals(origin())){toast("The Pi address changed. Reopen the editor.");return;}
            String command=trigger.getText().toString().trim(),text=reply.getText().toString().trim();
            int slot=channel.getSelectedItemPosition()-1;
            if (!command.matches("![\\p{L}\\p{N}_-]{1,40}")||text.isEmpty()||text.startsWith("!")||
                    text.getBytes(StandardCharsets.UTF_8).length>120) {
                result.setText("Enter a !command and a reply of up to 120 bytes. Replies cannot begin with !.");
                return;
            }
            try {
                JSONObject payload=new JSONObject().put("trigger",command).put("reply",text)
                        .put("enabled",enabled.isChecked()?1:0).put("channel",slot<0?JSONObject.NULL:slot);
                if(preview){
                    payload.put("argument",argument.getText().toString().trim());
                    result.setText("Generating preview without transmitting…");
                    withAdmin(endpoint,access->submit(()->HubClient.request(endpoint,"/api/bot-preview/"+network,"POST",payload,access),
                            data->result.setText(data.optString("reply")),()->result.setText("Preview unavailable."),false));
                    return;
                }
                rules.put(index<0?rules.length():index,payload);
                editor.dismiss();persistBots(endpoint,network,rules);
            } catch(org.json.JSONException invalid){result.setText("Invalid rule.");}
        };
        LinearLayout actions=ui.row();
        actions.addView(ui.pill("Preview",false,()->submitRule.accept(true)));
        actions.addView(ui.pill("Save",true,()->submitRule.accept(false)));
        form.addView(actions);
        form.addView(result,margins(-1,-2,0,8,0,4));
        if(index>=0)form.addView(ui.pill("Remove rule",false,()->new AlertDialog.Builder(this).setTitle("Remove this rule?")
                .setNegativeButton("Cancel",null).setPositiveButton("Remove",(dialog,id)->{
                    rules.remove(index);editor.dismiss();persistBots(endpoint,network,rules);
                }).show()));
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
        title(settingsScope.equals("All")?"Settings":settingsScope,null,"",null);
        LinearLayout body = pageScroll();
        if(settingsScope.equals("All")||settingsScope.equals("Appearance")) {
            section(body,"Appearance");
            LinearLayout look = card(body);
            String theme = prefs.getString("theme","System");
            for(String choice:new String[]{"System","Light","Dark"}){
                item(look,theme.equals(choice)?"check":"settings",choice,
                        theme.equals(choice)?"Selected":"", "",()->{
                            if(theme.equals(choice))return;
                            prefs.edit().putString("theme",choice).apply();
                            recreate();
                        });
            }
        }
        if(settingsScope.equals("All")||settingsScope.equals("Pi connection")||settingsScope.equals("Notifications")) {
            section(body,settingsScope.equals("Notifications")?"Delivery":"Raspberry Pi");
            LinearLayout pi = card(body);
            if(!settingsScope.equals("Notifications")) {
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
                            unlockedPiOrigin="";unlockedPiToken="";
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
            }
            if(!settingsScope.equals("Pi connection")) {
                Switch background = toggle("Background messaging",prefs.getBoolean("mesh_enabled",true));
                background.setOnCheckedChangeListener((view,checked) -> {
                    prefs.edit().putBoolean("mesh_enabled",checked).apply();
                    if (checked) { startMesh(); askNotifications(); }
                    else stopService(new Intent(this,MeshService.class));
                });
                pi.addView(background);
                pi.addView(ui.pill("Notification permissions",false,this::notificationSettings),margins(-2,-2,0,4,0,0));
            }
        }
        if(settingsScope.equals("All")||settingsScope.equals("Map and GPS")) {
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
            item(body,"map","Map diagnostics","Basemap, GPS and upload support","",this::mapDiagnostics);
            item(body,"tower","Pi dashboard","Collector status and recent packets","",() -> {
                dashboard = true;
                show(true);
            });
        }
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
        LinearLayout layerActions=ui.column();
        floating(layerActions,"settings","Map layers",this::mapFilters);
        floating(layerActions,"room","Choose basemap",this::basemapChoice);
        FrameLayout.LayoutParams layers=new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.END);
        layers.setMargins(0,dp(52),dp(12),0);
        map.addView(layerActions,layers);
        FrameLayout.LayoutParams placement = new FrameLayout.LayoutParams(-2,-2,Gravity.END | Gravity.BOTTOM);
        placement.setMargins(0,0,dp(12),dp(43));
        map.addView(actions,placement);
    }

    private void floating(LinearLayout actions,String icon,String description,Runnable action) {
        View control = ui.iconButton(icon,description,ui.surface,ui.accent,action);
        control.setElevation(dp(4));
        actions.addView(control,margins(48,48,0,6,0,0));
    }

    private void mapFilters() {
        boolean[] choices = {mapUsa,mapPhilly,showTraffic,followMap,mapNodeTypes[1],mapNodeTypes[2],mapNodeTypes[3],mapNodeTypes[4],mapNodeTypes[0]};
        new AlertDialog.Builder(this).setTitle("Map layers")
                .setMultiChoiceItems(new String[]{"USA","Philly","Observed packet traffic","Follow phone","Companions","Repeaters","Rooms","Sensors","Unknown types"},choices,(dialog,index,checked) -> {
                    switch(index) {
                        case 0: mapUsa=checked; break;
                        case 1: mapPhilly=checked; break;
                        case 2: showTraffic=checked; break;
                        case 3: followMap=checked; break;
                        default: mapNodeTypes[index==8?0:index-3]=checked;
                    }
                    applyMapLayers();
                }).setPositiveButton("Done",null).show();
    }

    private final boolean[] mapNodeTypes={true,true,true,true,true};
    private void applyMapLayers() {
        JSONArray types=new JSONArray();
        for(int i=0;i<mapNodeTypes.length;i++)if(mapNodeTypes[i])types.put(i);
        mapAction("(function(){var u=document.getElementById('usa'),p=document.getElementById('philly');"
                + "if(u&&p){u.checked=" + mapUsa + ";p.checked=" + mapPhilly + ";refresh();}"
                + "if(typeof showTraffic==='function')showTraffic(" + showTraffic + ");"
                + "if(typeof followGPS==='function')followGPS(" + followMap + ");"
                + "if(typeof setNodeTypes==='function')setNodeTypes("+types+");})()");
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
                android.net.Uri uri=request.getUrl();
                if(request.isForMainFrame() && request.hasGesture() && sameOrigin(view.getUrl(),endpoint)
                        && "dualmesh".equals(uri.getScheme()) && "repeater".equals(uri.getHost())){
                    String network=uri.getQueryParameter("radio"),key=uri.getQueryParameter("key");
                    if(("USA".equals(network)||"Philly".equals(network))&&key!=null&&key.matches("[a-f0-9]{64}")){
                        try{
                            JSONArray contacts=store.contacts(endpoint+"|"+network);
                            for(int i=0;i<contacts.length();i++){
                                JSONObject contact=contacts.optJSONObject(i);
                                if(contact!=null&&key.equals(contact.optString("key"))&&contact.optInt("type")==2){
                                    repeaterDialog(contact,network);return true;
                                }
                            }
                        }catch(org.json.JSONException ignored){}
                        toast("Sync this discovered repeater before opening administration.");
                    }
                    return true;
                }
                return request.isForMainFrame() && !sameOrigin(uri.toString(),endpoint);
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
                applyBasemap();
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
        title("My Nodes","refresh","Refresh radio status",this::updateHome);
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
        homeContent.addView(presentation.segments(HubClient.NETWORKS,radio,this::chooseRadio),
                margins(-1,-2,0,0,0,10));
        for (String network : new String[]{radio}) {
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
            JSONObject device=object(data,"device"),battery=object(data,"battery");
            TextView identityLine=ui.label(identity.optString("public_key","Public key unavailable"),11,ui.muted);
            identityLine.setTextIsSelectable(true);
            radioCard.addView(identityLine,margins(-1,-2,0,4,0,0));
            radioCard.setBackground(ui.shape(online?ui.tint:ui.surface,18,Color.TRANSPARENT));
            metricRow(radioCard,"Frequency",value(identity,"radio_freq"," MHz"),"Battery",
                    online&&core.optInt("battery_mv")>0?String.format(Locale.US,"%.2f V",core.optInt("battery_mv")/1000d):"—");
            LinearLayout tools=card(homeContent);
            item(tools,"tower","Manage "+network,"Configuration, channels and radio operations","",()->manageLocalRadio(network));
            item(tools,"channel","Broadcast advert","Choose direct or flood advertisement","",()->advertChoices(network));
            section(homeContent,"Telemetry");
            if(hasNodeLocation(identity))metricRow(radioCard,"Latitude",value(identity,"adv_lat","°"),
                    "Longitude",value(identity,"adv_lon","°"));
            radioCard=card(homeContent);
            metricRow(radioCard,"Firmware",device.optString("ver",device.optString("fw ver","—")),
                    "Storage",value(battery,"used_kb"," KB")+" / "+value(battery,"total_kb"," KB"));
            metricRow(radioCard,"Temperature","Unavailable","Path mode",value(device,"path_hash_mode",""));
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
        item(homeContent,"map","Network traffic","Live packet monitor","",() -> selectTab(Tab.TRAFFIC));
        item(homeContent,"pin","GPS tracking",prefs.getString("status","Tracking stopped"),"",() -> selectTab(Tab.SETTINGS));
    }

    private void advertChoices(String network) {
        LinearLayout actions=ui.column();
        ScrollView scroll=new ScrollView(this);
        scroll.addView(actions);
        android.app.Dialog dialog=fullScreenPage(network+" · Advertise",scroll);
        item(actions,"tower","Direct advert","One-hop broadcast","",()->{
            dialog.dismiss();
            confirmCommand(network,"Broadcast a direct advert on "+network+"?",advertPayload(false));
        });
        item(actions,"tower","Flood advert","Allow mesh repeaters to forward the advert","",()->{
            dialog.dismiss();
            confirmCommand(network,"Broadcast a flood advert on "+network+"?",advertPayload(true));
        });
    }

    private JSONObject advertPayload(boolean flood) {
        JSONObject payload=new JSONObject();
        try{payload.put("action",flood?"local_flood_advert":"local_advert");}
        catch(org.json.JSONException impossible){throw new IllegalStateException(impossible);}
        return payload;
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

    private void openSettings(String group){
        settingsScope=group;
        selectTab(Tab.SETTINGS);
    }

    private void more() {
        title("Settings",null,"",null);
        LinearLayout body=pageScroll();
        section(body,"Connection & device");
        LinearLayout device=card(body);
        item(device,"tower","Radio configuration","USB companions and firmware settings","",()->selectTab(Tab.RADIO));
        item(device,"settings","Pi connection","HTTPS server address and connection status","",()->openSettings("Pi connection"));
        item(device,"settings","Pi credentials","Manage the saved administrator credential","",this::credentialSettings);
        section(body,"App preferences");
        LinearLayout app=card(body);
        item(app,"settings","Appearance","Light, dark and system theme","",()->openSettings("Appearance"));
        item(app,"warning","Notifications","Background delivery and Android permissions","",()->openSettings("Notifications"));
        item(app,"channel","Channels","Manage "+radio+" channel slots","",()->channelList(radio));
        section(body,"Mesh tools");
        LinearLayout mesh=card(body);
        item(mesh,"channel","Discovered channels","Passive hashtag detection","",()->selectTab(Tab.DISCOVERY));
        item(mesh,"tower","Radio presets","Regional and custom configurations","",()->selectTab(Tab.PRESETS));
        item(mesh,"bot","Bots","Rules and activity on "+radio,"",()->selectTab(Tab.BOTS));
        item(mesh,"sensor","Packet monitor","Live traffic from both networks","",()->selectTab(Tab.TRAFFIC));
        section(body,"Maps & coverage");
        LinearLayout maps=card(body);
        item(maps,"pin","Map and GPS","Location tracking and diagnostics","",()->openSettings("Map and GPS"));
        item(maps,"map","MeshMapper coverage","USA and Philly coverage feeds","",this::coveragePage);
        section(body,"Raspberry Pi");
        LinearLayout admin=card(body);
        item(admin,"settings","Pi terminal","Saved SSH connections and management","",this::openTerminal);
        item(admin,"sensor","Diagnostics","Pi dashboard and collector events","",()->{dashboard=true;show(true);});
        item(admin,"refresh","Updates and recovery","Verify official release downloads","",this::checkUpdates);
    }

    private Conversations readCatalog(String network) throws Exception {
        String key = origin()+"|"+network;
        return new Conversations(store.contacts(key),store.messages(key,"in",0,historyLimit),
                store.messages(key,"out",0,historyLimit),store.unread(key),store.channels(key));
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
        boolean canImport=!message.outgoing&&hasHelpCommands(message.body);
        String[] actions=resend?new String[]{"Details","Copy","Reply","Forward","Resend"}:
                canImport?new String[]{"Details","Copy","Reply","Forward","Import help commands"}:
                        new String[]{"Details","Copy","Reply","Forward"};
        new AlertDialog.Builder(this).setTitle("Message options").setItems(actions,(dialog,index) -> {
            if (index==0) {
                String detail=radio+" · "+currentThreadTitle()+"\n"+DateFormat.getDateTimeInstance().format(new Date(message.time))
                    +"\n"+(message.outgoing?message.status:message.sender.isEmpty()?"Incoming":message.sender)
                    +(message.bot.isEmpty()?"":"\nBot trigger: "+message.bot);
                new AlertDialog.Builder(this).setTitle("Message details").setMessage(detail).setPositiveButton("Done",null).show();
            } else if (index==1) {
                getSystemService(android.content.ClipboardManager.class).setPrimaryClip(
                        android.content.ClipData.newPlainText("Mesh message",message.body));
            } else if(index==3) {
                forwardMessage(message.body);
            } else if (composer!=null) {
                if (index==4 && !resend) {
                    importHelpCommands(message.body);
                } else if (index==4) {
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

    private void forwardMessage(String body){
        if(catalog==null){toast("Conversations are still loading.");return;}
        String endpoint=origin(),network=radio;
        java.util.Map<String,String> destinations=new java.util.LinkedHashMap<>();
        for(java.util.Map.Entry<String,Conversations.Thread> entry:catalog.threads.entrySet()){
            String target=entry.getKey();Conversations.Thread conversation=entry.getValue();
            if(conversation.channel&&catalog.configured(target.substring(8)))destinations.put(target,conversation.title);
        }
        for(int i=0;i<catalog.contacts.length();i++){
            JSONObject contact=catalog.contacts.optJSONObject(i);if(contact==null)continue;
            String key=contact.optString("key");
            if(key.matches("[0-9a-fA-F]{64}"))destinations.put("direct:"+key,Conversations.contactName(contact));
        }
        LinearLayout form=dialogFields();
        ScrollView scroll=new ScrollView(this);scroll.addView(form);
        android.app.Dialog picker=fullScreenPage("Forward on "+network,scroll);
        form.addView(ui.label("Choose a destination. Review the draft before sending.",14,ui.muted));
        if(destinations.isEmpty())empty(form,"No destinations","Connect to the Pi and sync channels and contacts.");
        for(java.util.Map.Entry<String,String> destination:destinations.entrySet()){
            String key=destination.getKey();
            item(form,key.startsWith("channel:")?"channel":"person",destination.getValue(),network,"",()->{
                if(!endpoint.equals(origin())||!network.equals(radio)){toast("The active Pi or network changed.");picker.dismiss();return;}
                String saved="draft:"+scope()+"|"+key;
                if(!prefs.getString(saved,"").isEmpty()){toast("This destination already has a draft. Clear it first.");return;}
                prefs.edit().putString(saved,body).apply();
                picker.dismiss();openThread(key);
            });
        }
    }

    private java.util.List<String> helpNames(String body){
        String prefix=commandPrefix();
        if(prefix.isEmpty())return java.util.Collections.emptyList();
        java.util.regex.Matcher matcher=java.util.regex.Pattern.compile("(?<![A-Za-z0-9])"+java.util.regex.Pattern.quote(prefix)
                +"([A-Za-z0-9_-]{1,40})").matcher(body);
        java.util.LinkedHashSet<String> names=new java.util.LinkedHashSet<>();
        while(matcher.find()&&names.size()<30)names.add(matcher.group(1));
        return new ArrayList<>(names);
    }
    private boolean hasHelpCommands(String body){return !helpNames(body).isEmpty();}
    private void importHelpCommands(String body){
        java.util.List<String> names=helpNames(body);
        String scoped=profileKey("custom_commands");
        new AlertDialog.Builder(this).setTitle("Add to this bot profile?")
                .setMessage(String.join(", ",names)+"\nDescriptions and parameters are unavailable in this response.")
                .setNegativeButton("Cancel",null).setPositiveButton("Add",(dialog,id)->{
                    JSONArray entries=localCommands();
                    java.util.Set<String> existing=new java.util.HashSet<>();
                    for(int i=0;i<entries.length();i++){
                        JSONObject entry=entries.optJSONObject(i);if(entry!=null)existing.add(entry.optString("command"));
                    }
                    try{
                        for(String name:names)if(entries.length()<100&&existing.add(name))
                            entries.put(new JSONObject().put("command",name).put("description","Imported from a received help response"));
                        prefs.edit().putString(scoped,entries.toString()).apply();
                        toast("Bot profile updated");
                    }catch(org.json.JSONException ignored){}
                }).show();
    }

    private void retryMessage(String body) {
        if (thread==null || !thread.matches("(channel:[0-7]|direct:[a-f0-9]{64})")) return;
        String endpoint=origin(), network=radio;
        String[] destination=thread.split(":",2);
        submit(() -> HubClient.request(endpoint,"/api/messages/"+network,"POST",new JSONObject().put("kind",destination[0])
                .put("target",Conversations.slot(destination[1])).put("channel_generation",Conversations.generation(destination[1])).put("body",body).put("request_id",UUID.randomUUID().toString())),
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
        ui.filterSheet("Filter nodes",fields,null,null,()->{
            nodeRole=(String)role.getSelectedItem();nodeSort=(String)sort.getSelectedItem();renderCatalog();
        });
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
            LinearLayout body=ui.column();
            ScrollView scroller=new ScrollView(this);
            scroller.addView(body);
            body.addView(ui.label("Frequency: "+value(info,"radio_freq"," MHz")+"\nBandwidth: "+value(info,"radio_bw"," kHz")
                    +"\nSpreading factor: "+value(info,"radio_sf","")+"\nCoding rate: "+value(info,"radio_cr",""),15,ui.text));
            TextView match=ui.label("Checking presets…",13,ui.muted);
            body.addView(match,margins(-1,-2,0,8,0,8));
            android.app.Dialog page=fullScreenPage(network+" · "+info.optString("name","Radio"),scroller);
            body.addView(ui.pill("Configure radio",true,()->{page.dismiss();radioEditor(network,info);}));
            presetMatches(endpoint,info,match::setText);
        },null,true);
    }

    private void presetMatches(String endpoint,JSONObject reading,Consumer<String> result){
        submit(()->HubClient.request(endpoint,"/api/presets","GET",null),catalog->{
            JSONArray presets=catalog.optJSONArray("presets");
            ArrayList<String> names=new ArrayList<>();
            if(presets!=null)for(int i=0;i<presets.length();i++){
                JSONObject preset=presets.optJSONObject(i);
                if(preset!=null&&matchesRadioPreset(reading,preset))names.add(preset.optString("name"));
            }
            result.accept(names.isEmpty()?"No saved preset matches these readings.":"Matching presets · "+String.join(", ",names));
        },()->result.accept("Preset catalog unavailable"),false);
    }

    static boolean matchesRadioPreset(JSONObject radio,JSONObject preset){
        String[] fields={"freq","bw","sf","cr"};
        for(String key:fields){
            double current=radio.optDouble("radio_"+key),expected=preset.optDouble(key);
            if(!Double.isFinite(current)||!Double.isFinite(expected))return false;
            double tolerance=key.equals("freq")||key.equals("bw")?0.0005:0;
            if(Math.abs(current-expected)>tolerance)return false;
        }
        return true;
    }

    private android.app.Dialog fullScreenPage(String title,View body){
        return ui.managementPage(title,body);
    }

    private void radioEditor(String network,JSONObject info) {
        radioForm("Configure "+network,info,settings->{
            try {
                confirmCommand(network,"Applying these settings may interrupt communication on "+network+".",
                        settings.put("action","radio"));
            } catch(org.json.JSONException invalid){toast("Could not prepare the radio change.");}
        });
    }

    private void radioForm(String heading,JSONObject values,Consumer<JSONObject> review){
        LinearLayout fields=dialogFields();
        ScrollView scroll=new ScrollView(this);
        scroll.addView(fields);
        fields.addView(ui.label("Current · "+value(values,"radio_freq"," MHz")+" · "+value(values,"radio_bw"," kHz")
                +" · SF "+value(values,"radio_sf","")+" · CR "+value(values,"radio_cr",""),13,ui.muted));
        TextView currentPreset=ui.label("Finding matching preset…",13,ui.muted);
        fields.addView(currentPreset,margins(-1,-2,0,7,0,0));
        LinearLayout presetActions=ui.column();
        fields.addView(presetActions,margins(-1,-2,0,5,0,0));
        section(fields,"Proposed settings");
        fields.addView(ui.label("Frequency (MHz)",13,ui.muted));
        EditText frequency=field("Frequency (MHz)",values.optString("radio_freq",""),true);
        frequency.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL);
        fields.addView(frequency,margins(-1,-2,0,0,0,8));
        String[][] choices={{"62.5","125","250","500"},{"7","8","9","10","11","12"},{"5","6","7","8"}};
        String[] keys={"bw","sf","cr"}, labels={"Bandwidth (kHz)","Spreading factor","Coding rate (4/x)"};
        android.widget.Spinner[] options=new android.widget.Spinner[keys.length];
        for(int i=0;i<keys.length;i++){
            android.widget.Spinner input=new android.widget.Spinner(this);
            android.widget.ArrayAdapter<String> adapter=new android.widget.ArrayAdapter<>(this,android.R.layout.simple_spinner_item,choices[i]);
            adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            input.setAdapter(adapter);
            input.setContentDescription(labels[i]);
            input.setBackgroundTintList(android.content.res.ColorStateList.valueOf(ui.muted));
            fields.addView(ui.label(labels[i],13,ui.muted));
            fields.addView(input,margins(-1,48,0,0,0,8));
            options[i]=input;
        }
        Consumer<JSONObject> select=reading->{
            for(int i=0;i<keys.length;i++)for(int j=0;j<choices[i].length;j++){
                if(Double.parseDouble(choices[i][j])==reading.optDouble(keys[i]))options[i].setSelection(j);
            }
        };
        JSONObject initial=new JSONObject();
        try{for(String key:keys)initial.put(key,values.opt("radio_"+key));}catch(org.json.JSONException ignored){}
        select.accept(initial);
        android.app.Dialog page=fullScreenPage(heading,scroll);
        String endpoint=origin();
        presetMatches(endpoint,values,currentPreset::setText);
        presetActions.addView(ui.pill("Choose preset",false,()->submit(()->HubClient.request(endpoint,"/api/presets","GET",null),data->{
            if(!page.isShowing())return;
            LinearLayout list=dialogFields();ScrollView pickerScroll=new ScrollView(this);pickerScroll.addView(list);
            EditText search=field("Search usable presets","",true);list.addView(ui.searchBar(search));
            LinearLayout results=ui.column();list.addView(results);
            android.app.Dialog picker=fullScreenPage("Radio presets",pickerScroll);
            Consumer<String> render=query->{
                results.removeAllViews();
                JSONArray presets=data.optJSONArray("presets");
                if(presets!=null)for(int i=0;i<presets.length();i++){
                    JSONObject preset=presets.optJSONObject(i);
                    if(preset==null||!preset.optBoolean("applicable"))continue;
                    String name=preset.optString("name");
                    if(!Conversations.matches(query.toLowerCase(java.util.Locale.ROOT),name,presetLine(preset)))continue;
                    item(results,"tower",name,presetLine(preset),"",()->{
                        frequency.setText(preset.optString("freq"));select.accept(preset);picker.dismiss();
                    });
                }
                if(results.getChildCount()==0)empty(results,"No usable presets","Try another search.");
            };
            watch(search,render);render.accept("");
        },null,true)));
        fields.addView(ui.pill("Review settings",true,()->{
            try {
                double freq=Double.parseDouble(frequency.getText().toString());
                double bw=Double.parseDouble(options[0].getSelectedItem().toString());
                int sf=Integer.parseInt(options[1].getSelectedItem().toString());
                int cr=Integer.parseInt(options[2].getSelectedItem().toString());
                if(!Double.isFinite(freq)||freq<902||freq>928||!(bw==62.5||bw==125||bw==250||bw==500)
                        ||sf<7||sf>12||cr<5||cr>8)throw new IllegalArgumentException();
                JSONObject settings=new JSONObject().put("freq",freq).put("bw",bw).put("sf",sf).put("cr",cr);
                page.dismiss();
                review.accept(settings);
            }catch(org.json.JSONException|IllegalArgumentException error){
                toast("Use 902–928 MHz, bandwidth 62.5/125/250/500, SF 7–12 and CR 5–8.");
            }
        }));
    }

    private void channelList(String network) {
        String endpoint=origin();
        submit(() -> HubClient.request(endpoint,"/api/radio/"+network,"GET",null),data -> {
            JSONArray channels=data.optJSONArray("channels");
            LinearLayout form=dialogFields();
            ScrollView scroll=new ScrollView(this);scroll.addView(form);
            android.app.Dialog page=fullScreenPage(network+" channels",scroll);
            JSONArray commands=data.optJSONArray("commands");
            JSONObject last=commands==null?null:commands.optJSONObject(0);
            if(last!=null)form.addView(ui.label("Last radio command · "+last.optString("state"),13,ui.muted));
            section(form,"Configured slots");
            int available=-1,configured=0;
            if(channels!=null)for(int i=0;i<channels.length();i++){
                JSONObject channel=channels.optJSONObject(i);if(channel==null||channel.isNull("name"))continue;
                int slot=channel.optInt("slot",-1);
                if(slot<0||slot>7)continue;
                String name=channel.optString("name");
                if(name.isEmpty()){
                    if(slot>0&&(available<0||slot<available))available=slot;
                    continue;
                }
                configured++;
                item(form,"channel",name,"Slot "+slot+(slot==0?" · Public":""),"",()->{
                    if(!endpoint.equals(origin())){toast("The Pi address changed.");return;}
                    channelEditor(network,slot,name);
                });
            }
            if(configured==0)empty(form,"No confirmed channels","Connect to the radio to read its firmware slots.");
            if(available>=0){
                int slot=available;
                form.addView(ui.pill("Add channel",true,()->{
                    if(!endpoint.equals(origin())){toast("The Pi address changed.");return;}
                    channelEditor(network,slot,"",true);
                }));
            }else form.addView(ui.label("No empty slot has been confirmed.",13,ui.muted));
            form.addView(ui.pill("Refresh channels",false,()->{page.dismiss();channelList(network); }));
        },null,true);
    }

    private String channelPreference(String network,String address,String field){
        return "channel:"+origin()+"|"+network+"|"+address+"|"+field;
    }
    private void channelOptions(String network,Conversations.Thread entry){
        String pin=channelPreference(network,entry.address,"pin");
        String mute=channelPreference(network,entry.address,"mute");
        String slot=Conversations.slot(entry.address);
        boolean current=false;
        try{current=readCatalog(network).canSend(entry.address);}catch(Exception ignored){}
        ArrayList<String> choices=new ArrayList<>();
        choices.add(prefs.getBoolean(pin,false)?"Unpin":"Pin");
        choices.add(prefs.getBoolean(mute,false)?"Unmute":"Mute");
        if(current){choices.add("Edit");if(!slot.equals("0")&&!entry.title.equals("Public"))choices.add("Remove");}
        new AlertDialog.Builder(this).setTitle(network+" · "+entry.title).setItems(choices.toArray(new String[0]),(dialog,index)->{
            if(index<2){
                String key=index==0?pin:mute;
                prefs.edit().putBoolean(key,!prefs.getBoolean(key,false)).apply();
                renderCatalog();
            }else if(index==2)channelEditor(network,Integer.parseInt(slot),entry.title);
            else try{confirmCommand(network,"Remove this channel from the radio? Archived messages will remain.",
                new JSONObject().put("action","remove_channel").put("slot",Integer.parseInt(slot)));}catch(org.json.JSONException ignored){}
        }).setNegativeButton("Done",null).show();
    }
    private void manageLocalRadio(String network){
        String endpoint=origin();
        submit(()->HubClient.request(endpoint,"/api/monitor","GET",null),data->{
            JSONObject info=object(object(object(data,"radios"),network),"info");
            LinearLayout form=dialogFields();
            ScrollView scroll=new ScrollView(this);scroll.addView(form);
            fullScreenPage(network+" USB radio",scroll);
            section(form,"Configuration");
            item(form,"tower","Radio settings","Readback and preset selection","",()->radioDetail(network));
            item(form,"channel","Channels","Manage firmware slots","",()->channelList(network));
            item(form,"person","Node name",info.optString("name","Unavailable"),"",()->localIdentityEditor(network,info,false));
            item(form,"map","Node coordinates","Set the position advertised by this radio","",()->localIdentityEditor(network,info,true));
            String[] actions={"local_path","local_location","local_power"};
            String[] labels={"Path hash size","Advertised location policy","Transmit power"};
            String[] hints={"Mode 0–2","Policy 0–2","Power 1–22 dBm"};
            for(int i=0;i<actions.length;i++){
                int index=i;
                item(form,"settings",labels[i],hints[i],"",()->{
                    EditText value=field(hints[index],"",true);
                    value.setInputType(InputType.TYPE_CLASS_NUMBER);
                    new AlertDialog.Builder(this).setTitle(labels[index]).setView(value).setNegativeButton("Cancel",null)
                        .setPositiveButton("Review",(view,id)->{
                            try{submitLocalAction(endpoint,network,labels[index],new JSONObject().put("action",actions[index])
                                    .put("value",Integer.parseInt(value.getText().toString().trim())));}
                            catch(Exception invalid){toast("Enter a supported numeric setting.");}
                        }).show();
                });
            }
            section(form,"Radio operations");
            String[] operation={"local_advert","local_flood_advert","local_restart"};
            String[] captions={"Broadcast direct advert","Broadcast flood advert","Restart radio"};
            for(int i=0;i<operation.length;i++){
                int index=i;
                item(form,"tower",captions[i],network,"",()->{
                    try{submitLocalAction(endpoint,network,captions[index],new JSONObject().put("action",operation[index]));}
                    catch(org.json.JSONException invalid){toast("Could not prepare radio command.");}
                });
            }
        },null,true);
    }

    private void submitLocalAction(String endpoint,String network,String label,JSONObject data){
        if(!endpoint.equals(origin())){toast("The Pi address changed. Reopen the radio.");return;}
        confirmCommand(network,label+" on "+network+"?",data);
    }

    private void localIdentityEditor(String network,JSONObject info,boolean position){
        String endpoint=origin(), title=position?"Node coordinates":"Node name";
        LinearLayout form=dialogFields();
        EditText first=field(position?"Latitude (°)":"Node name",info.optString(position?"adv_lat":"name",""),true);
        EditText second=field("Longitude (°)",info.optString("adv_lon",""),true);
        form.addView(first);
        if(position){
            for(EditText coordinate:new EditText[]{first,second})
                coordinate.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL|InputType.TYPE_NUMBER_FLAG_SIGNED);
            form.addView(second);
        }
        new AlertDialog.Builder(this).setTitle(title).setView(form).setNegativeButton("Cancel",null)
                .setPositiveButton("Review",(dialog,index)->{
                    try{
                        JSONObject command=new JSONObject().put("action",position?"local_position":"local_name");
                        if(position)command.put("lat",Double.parseDouble(first.getText().toString().trim()))
                                .put("lon",Double.parseDouble(second.getText().toString().trim()));
                        else command.put("name",first.getText().toString().trim());
                        submitLocalAction(endpoint,network,title,command);
                    }catch(org.json.JSONException|NumberFormatException invalid){toast("Enter valid coordinates.");}
                }).show();
    }

    private void channelEditor(String network,int slot,String existing) {
        channelEditor(network,slot,existing,false);
    }

    private void channelEditor(String network,int slot,String existing,boolean requireEmpty) {
        String endpoint=origin();
        LinearLayout fields=dialogFields();
        ScrollView scroll=new ScrollView(this);scroll.addView(fields);
        EditText name=field("Channel name",existing,true);
        EditText key=field("Private key · 32 hex characters","",true);
        key.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        fields.addView(ui.label("Use a #hashtag for a derived key. Private channels require a 16-byte hexadecimal key.",14,ui.muted));
        fields.addView(name,margins(-1,-2,0,8,0,0));fields.addView(key,margins(-1,-2,0,7,0,0));
        android.app.Dialog page=fullScreenPage(network+" · Channel slot "+slot,scroll);
        fields.addView(ui.pill("Review channel",true,()->{
            String label=name.getText().toString().trim(),secret=key.getText().toString().trim();
            if(label.isEmpty()||label.getBytes(StandardCharsets.UTF_8).length>31||
                    (label.startsWith("#")?label.length()==1||!secret.isEmpty():!secret.matches("[a-fA-F0-9]{32}"))){
                toast("Check the channel name and key above.");return;
            }
            if(!endpoint.equals(origin())){toast("The Pi address changed.");return;}
            try{
                JSONObject command=new JSONObject().put("action","channel").put("slot",slot).put("name",label)
                        .put("secret",secret).put("require_empty",requireEmpty);
                page.dismiss();
                confirmCommand(network,requireEmpty?"Install "+label+" in empty slot "+slot+"?":
                        "Replacing slot "+slot+" may prevent peers using the old channel from hearing you.",command);
            }catch(org.json.JSONException invalid){toast("Invalid channel.");}
        }),margins(-2,-2,0,10,0,0));
    }

    private void confirmCommand(String network,String warning,JSONObject command) {
        LinearLayout fields=dialogFields();
        fields.addView(ui.label(warning,14,ui.text));
        String endpoint=origin();
        ui.filterSheet("Confirm "+network+" change",fields,null,null,()->withAdmin(endpoint,access->submit(
                ()->HubClient.request(endpoint,"/api/radio/"+network,"POST",command.put("confirm",true),access),
                result->pollRadioCommand(endpoint,network,result.optLong("id"),0),null,true)));
    }

    private void pollRadioCommand(String endpoint,String network,long command,int attempt) {
        if (isDestroyed() || !origin().equals(endpoint)) return;
        submit(() -> HubClient.request(endpoint,"/api/radio/"+network,"GET",null),data -> {
            JSONArray commands=data.optJSONArray("commands");
            if (commands!=null) for (int i=0;i<commands.length();i++) {
                JSONObject candidate=commands.optJSONObject(i);
                if (candidate==null||candidate.optLong("id")!=command) continue;
                String state=candidate.optString("state");
                if (!state.equals("queued")&&!state.equals("applying")) {
                    JSONArray slots=data.optJSONArray("channels");
                    if(slots!=null)store.saveChannels(endpoint+"|"+network,slots);
                    if(tab==Tab.MESSAGES){catalogSignature=null;updateCatalog();}
                    toast(network+" command "+state);
                    return;
                }
            }
            if (attempt<18) handler.postDelayed(() -> pollRadioCommand(endpoint,network,command,attempt+1),2000);
            else toast(network+" command status unavailable");
        },null,true);
    }

    private LinearLayout trafficContent;
    private String trafficNet="All", trafficSort="latest", trafficKind="", trafficRoute="";
    private boolean uniquePackets, loadingTraffic, pausedTraffic;
    private long trafficUpdated;
    private int trafficLimit=120;
    private long trafficDisplaySince;
    private JSONObject pendingExport;
    private String importKind="";
    private static final int EXPORT_JSON=913, IMPORT_JSON=914;

    private void trafficView() {
        LinearLayout bar=presentation.toolbar("Live Traffic");
        bar.addView(ui.iconButton("share","Export observations",Color.TRANSPARENT,ui.text,this::exportTraffic),lp(48,48));
        bar.addView(ui.iconButton(pausedTraffic?"play":"pause",pausedTraffic?"Resume live traffic":"Pause live traffic",
                Color.TRANSPARENT,ui.text,()->{pausedTraffic=!pausedTraffic;show(false);}),lp(48,48));
        bar.addView(ui.iconButton("clear","Clear traffic display",Color.TRANSPARENT,ui.text,()->{
            LinearLayout warning=dialogFields();
            warning.addView(ui.label("Hide earlier packets on this screen. Export and Pi history remain available.",14,ui.text));
            ui.filterSheet("Clear traffic display",warning,"Show all again",()->{
                trafficDisplaySince=0;updateTraffic(true);
            },()->{
                trafficDisplaySince=System.currentTimeMillis()/1000;updateTraffic(true);
            });
        }),lp(48,48));
        bar.addView(ui.iconButton("settings","Packet monitor filters",Color.TRANSPARENT,ui.text,this::trafficFilters),lp(48,48));
        screen.addView(bar);
        screen.addView(presentation.segments(new String[]{"All","USA","Philly"},trafficNet,network->{
            trafficNet=network;show(false);
        }),margins(-1,-2,14,0,14,4));
        search("Search packets");
        trafficContent=pageScroll();
        empty(trafficContent,"Waiting for the Pi","Packet collection runs on the Pi.");
        updateTraffic(true);
    }

    private void updateTraffic(boolean force){
        if(tab!=Tab.TRAFFIC||trafficContent==null||loadingTraffic||pausedTraffic&&!force||
                !force&&android.os.SystemClock.elapsedRealtime()-trafficUpdated<3000)return;
        loadingTraffic=true;trafficUpdated=android.os.SystemClock.elapsedRealtime();
        LinearLayout content=trafficContent;
        String endpoint=origin(), path=trafficPath(trafficLimit);
        submit(()->HubClient.request(endpoint,path,"GET",null),data->{
            loadingTraffic=false;
            if(content!=trafficContent||!isVisible(content)||!path.equals(trafficPath(trafficLimit)))return;
            content.removeAllViews();
            JSONArray stats=data.optJSONArray("stats"), packets=data.optJSONArray("packets");
            if(stats!=null) for(int i=0;i<stats.length();i++){
                JSONObject group=stats.optJSONObject(i);
                if(group==null||!trafficNet.equals("All")&&!trafficNet.equals(group.optString("radio")))continue;
                LinearLayout summary=card(content);
                summary.addView(ui.strong(group.optString("radio")+" · "+group.optInt("count")+" retained",14));
                metricRow(summary,"Mean RSSI",prettySignal(group,"avg_rssi"," dBm"),"Mean SNR",prettySignal(group,"avg_snr"," dB"));
                metricRow(summary,"Duplicates",Integer.toString(group.optInt("duplicates")),"Collection",pausedTraffic?"Display paused":"Live");
            }
            if(packets==null||packets.length()==0){empty(content,"No observations","Wait for RF traffic or adjust your filters.");return;}
            int shown=0;
            for(int i=0;i<packets.length();i++){
                JSONObject packet=packets.optJSONObject(i);
                if(packet==null||packet.optLong("at")<trafficDisplaySince)continue;
                shown++;
                String scope=packet.optString("radio")+" · "+packet.optString("kind");
                String detail=packet.optString("route","Unavailable")+" · "+prettySignal(packet,"rssi"," dBm")+" · "+prettySignal(packet,"snr"," dB")
                        +" · "+value(packet,"hops"," hops")+(packet.optInt("duplicate")!=0?" · Duplicate":"");
                LinearLayout packetCard=card(content);
                packetCard.setBackground(ui.shape(packet.optInt("duplicate")!=0?ui.raised:
                        packet.optString("route").equals("DIRECT")?ui.tint:ui.surface,14,Color.TRANSPARENT));
                item(packetCard,"tower",scope,detail,shortTime(packet.optLong("at")*1000),()->packetDetails(packet));
                String decoded=packet.optString("decoded","");
                if(!decoded.isEmpty()&&!"null".equals(decoded))packetCard.addView(ui.label(decoded,12,ui.muted));
                JSONObject transmitter=packet.optJSONObject("transmitter"), advertiser=packet.optJSONObject("advertiser");
                if(transmitter!=null||advertiser!=null){
                    String identities=(advertiser==null?"":"Advertised by "+observedName(advertiser))
                            +(transmitter==null?"":(advertiser==null?"":" · ")+"Received from "+observedName(transmitter));
                    packetCard.addView(ui.label(identities,12,ui.muted));
                }
            }
            if(shown==0)empty(content,"No packets since clearing the display","Use Clear traffic display → Show all again to show history.");
            if(packets.length()>=trafficLimit&&trafficLimit<500){
                content.addView(ui.pill("Load older observations",false,()->{trafficLimit=Math.min(500,trafficLimit+120);updateTraffic(true);}));
            }
        },()->{
            loadingTraffic=false;
            if(content==trafficContent&&isVisible(content)){
                content.removeAllViews();empty(content,"Monitor unavailable","Check the Pi connection and install its Build 5 update.");
                content.addView(ui.pill("Retry",false,()->updateTraffic(true)));
            }
        },false);
    }

    private String trafficPath(int limit){
        return "/api/traffic?radio="+trafficNet+"&sort="+trafficSort+"&kind="+encoded(trafficKind)+"&route="+encoded(trafficRoute)
                +"&unique="+(uniquePackets?1:0)+"&q="+encoded(query.trim())+"&limit="+limit;
    }

    private String prettySignal(JSONObject data,String key,String unit){
        double value=data.optDouble(key);
        return Double.isFinite(value)?String.format(Locale.US,"%.1f%s",value,unit):"Unavailable";
    }

    private String encoded(String value){return android.net.Uri.encode(value);}

    private void packetDetails(JSONObject packet){
        LinearLayout body=dialogFields();
        ScrollView scroll=new ScrollView(this);scroll.addView(body);
        fullScreenPage(packet.optString("radio")+" · "+packet.optString("kind"),scroll);
        LinearLayout summary=card(body);
        summary.addView(ui.strong(DateFormat.getDateTimeInstance().format(new Date(packet.optLong("at")*1000)),15));
        summary.addView(ui.label(packet.optString("route","Unavailable")+" · "+value(packet,"hops"," hops")+
                " · "+packet.optInt("bytes")+" bytes",13,ui.muted));
        summary.addView(ui.label("RSSI "+prettySignal(packet,"rssi"," dBm")+" · SNR "+prettySignal(packet,"snr"," dB"),13,ui.muted));
        if(packet.optInt("duplicate")!=0)summary.addView(ui.label("Repeated observation",13,ui.pending));
        String packetId=packet.optString("signature");
        if(!packetId.isEmpty()){
            TextView id=ui.label("Packet ID · "+packetId,12,ui.muted);id.setTextIsSelectable(true);summary.addView(id);
        }
        JSONObject advertiser=packet.optJSONObject("advertiser");
        if(advertiser!=null){
            section(body,"Signed advertisement");
            body.addView(ui.strong(observedName(advertiser),15));
            TextView key=ui.label(advertiser.optString("identifier"),12,ui.muted);
            key.setTextIsSelectable(true);body.addView(key);
        }
        section(body,"Observed route");
        JSONArray hops=packet.optJSONArray("observed_path");
        if(hops!=null&&hops.length()>0){
            for(int i=0;i<hops.length();i++){
                JSONObject hop=hops.optJSONObject(i);if(hop==null)continue;
                LinearLayout line=ui.row();
                line.addView(ui.icon(i==hops.length()-1?"pin":"arrow",ui.accent,18),lp(32,40));
                LinearLayout labels=ui.column();
                labels.addView(ui.strong((i+1)+". "+observedName(hop),14));
                labels.addView(ui.label(hop.optString("identifier")+(i==hops.length()-1?" · Last observed transmitter":""),12,ui.muted));
                line.addView(labels,new LinearLayout.LayoutParams(0,-2,1));
                body.addView(line);
            }
        }else{
            JSONObject transmitter=packet.optJSONObject("transmitter");
            body.addView(ui.label(transmitter==null?"No ordered transmitter path was observed.":observedName(transmitter),14,ui.muted));
        }
        if(!packet.isNull("decoded")){
            section(body,"Decoded message");
            TextView transcript=ui.label(packet.optString("channel")+" · "+packet.optString("decoded"),15,ui.text);
            transcript.setTextIsSelectable(true);body.addView(transcript);
        }
        section(body,"Packet bytes");
        TextView hex=ui.label(packet.optString("raw"),13,ui.muted);
        hex.setTypeface(android.graphics.Typeface.MONOSPACE);hex.setTextIsSelectable(true);hex.setVisibility(View.GONE);
        body.addView(ui.pill("Show or hide hex",false,()->hex.setVisibility(hex.getVisibility()==View.VISIBLE?View.GONE:View.VISIBLE)));
        body.addView(ui.pill("Copy hex",false,()->copyText("MeshCore packet",packet.optString("raw"))));
        body.addView(hex,margins(-1,-2,0,8,0,0));
    }

    private void trafficFilters(){
        LinearLayout form=dialogFields();
        EditText type=field("Packet type, e.g. ADVERT",trafficKind,true),
                route=field("Route, e.g. DIRECT",trafficRoute,true);
        Switch duplicates=toggle("Hide duplicates",uniquePackets);
        android.widget.Spinner sorting=new android.widget.Spinner(this);
        String[] sorts={"latest","strongest","oldest"};
        sorting.setAdapter(new android.widget.ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,sorts));
        sorting.setSelection(java.util.Arrays.asList(sorts).indexOf(trafficSort));
        form.addView(type);form.addView(route);form.addView(duplicates);form.addView(sorting,lp(-1,48));
        ui.filterSheet("Packet filters",form,"Retention",this::retentionDialog,()->{
            trafficKind=type.getText().toString().trim().toUpperCase(Locale.ROOT);
            trafficRoute=route.getText().toString().trim().toUpperCase(Locale.ROOT);
            uniquePackets=duplicates.isChecked();trafficSort=(String)sorting.getSelectedItem();updateTraffic(true);
        });
    }

    private void retentionDialog(){
        LinearLayout form=dialogFields();
        EditText count=field("Observations per radio (100–50000)","5000",true);
        count.setInputType(InputType.TYPE_CLASS_NUMBER);
        form.addView(count);
        new AlertDialog.Builder(this).setTitle("Packet retention")
                .setMessage("Lowering the limit purges older observations from the packet monitor.")
                .setView(form).setNegativeButton("Cancel",null).setPositiveButton("Review",(dialog,id)->{
                    try{authorizedPost("/api/traffic/retention",new JSONObject().put("limit",Integer.parseInt(count.getText().toString())),
                            result->updateTraffic(true));}
                    catch(Exception e){toast("Enter a retention limit from 100 to 50000.");}
                }).show();
    }

    private void exportTraffic(){
        String endpoint=origin(), path=trafficPath(5000);
        submit(()->HubClient.request(endpoint,path,"GET",null),result->exportJson("dualmesh-packets.json",result),null,true);
    }

    private void discovery(){
        title("Discovered channels","plus","Add hashtag candidate",this::addCandidate);
        LinearLayout body=pageScroll();
        TextView hint=ui.label("Listening on "+radio,13,ui.muted);body.addView(hint);
        String endpoint=origin(),network=radio;
        submit(()->HubClient.request(endpoint,"/api/discovery/"+network,"GET",null),data->{
            if(!isVisible(body)||tab!=Tab.DISCOVERY||!radio.equals(network))return;
            JSONArray channels=data.optJSONArray("channels"), candidates=data.optJSONArray("candidates");
            EditText search=field("Search heard channels","",true);
            body.addView(ui.searchBar(search),margins(-1,-2,0,7,0,8));
            LinearLayout list=ui.column();body.addView(list);
            Consumer<String> draw=text->{
                list.removeAllViews();
                if(channels!=null)for(int i=0;i<channels.length();i++){
                    JSONObject channel=channels.optJSONObject(i);
                    if(channel==null||!Conversations.matches(text.toLowerCase(Locale.ROOT),channel.optString("name")))continue;
                    String name=channel.optString("name");
                    item(list,"channel",(channel.optInt("pinned")!=0?"★ ":"")+name,channel.optInt("messages")+" messages · "+
                            (channel.optInt("muted")!=0?"Muted":"Notifications on"),"",()->discoveryDetails(channel));
                }
                if(list.getChildCount()==0)empty(list,"No matching channels","The Pi activates a candidate after authenticating a valid message.");
            };
            draw.accept("");watch(search,draw);
            if(candidates!=null){
                body.addView(ui.label("Listening candidates",13,ui.muted),margins(-1,-2,0,10,0,6));
                StringBuilder names=new StringBuilder();
                for(int i=0;i<candidates.length();i++)names.append(i==0?"":" · ").append(candidates.optString(i));
                body.addView(ui.label(names,13,ui.muted));
            }
        },()->{if(isVisible(body))empty(body,"Discovery unavailable","Install the Pi Build 5 update and connect.");},false);
    }

    private void addCandidate(){
        LinearLayout form=dialogFields();
        EditText name=field("#channel","",true);form.addView(name);
        new AlertDialog.Builder(this).setTitle("Add hashtag candidate").setView(form).setNegativeButton("Cancel",null)
                .setPositiveButton("Add and reprocess",(dialog,id)->{
                    try{authorizedPost("/api/discovery/"+radio,new JSONObject().put("name",name.getText().toString().trim()),
                            result->{toast(result.optInt("observations")+" matched observations");show(false);});}
                    catch(org.json.JSONException e){toast("Invalid candidate");}
                }).show();
    }

    private void discoveryDetails(JSONObject channel){
        String name=channel.optString("name"),network=radio,endpoint=origin();
        submit(()->HubClient.request(endpoint,"/api/discovery/"+network+"/messages?channel="+encoded(name),"GET",null),data->{
            LinearLayout form=dialogFields();
            Switch pin=toggle("Pin channel",channel.optInt("pinned")!=0);
            Switch mute=toggle("Mute notifications",channel.optInt("muted")!=0);
            form.addView(pin);form.addView(mute);
            JSONArray history=data.optJSONArray("messages");
            StringBuilder text=new StringBuilder();
            if(history!=null) for(int i=0;i<Math.min(60,history.length());i++){
                JSONObject message=history.optJSONObject(i);
                if(message!=null)text.append(shortTime(message.optLong("at")*1000)).append(" · ").append(message.optString("body")).append("\n\n");
            }
            ScrollView scroll=new ScrollView(this);scroll.addView(form);
            android.app.Dialog page=fullScreenPage(network+" · "+name,scroll);
            form.addView(ui.pill("Save preferences",true,()->{
                if(!endpoint.equals(origin())||!network.equals(radio)){toast("The active network changed.");return;}
                try{authorizedPost("/api/discovery/"+network,new JSONObject().put("action","preferences").put("name",name)
                        .put("pinned",pin.isChecked()).put("muted",mute.isChecked()),result->{page.dismiss();show(false);});}
                catch(org.json.JSONException invalid){toast("Invalid channel preferences.");}
            }));
            if(name.startsWith("#"))form.addView(ui.pill("Configure an empty radio slot",false,()->{
                if(!endpoint.equals(origin())||!network.equals(radio)){toast("The active network changed.");return;}
                submit(()->HubClient.request(endpoint,"/api/radio/"+network,"GET",null),slots->{
                    JSONArray channels=slots.optJSONArray("channels");
                    if(channels!=null)for(int i=0;i<channels.length();i++){
                        JSONObject info=channels.optJSONObject(i);
                        if(info!=null&&"".equals(info.optString("name","?"))){
                            int slot=info.optInt("slot",-1);
                            if(slot<0||slot>7)continue;
                            channelEditor(network,slot,name,true);return;
                        }
                    }
                    toast("The Pi has not confirmed an empty slot.");
                },null,true);
            }));
            section(form,"Retained messages");
            TextView transcript=ui.label(text.length()==0?"No retained messages":text.toString(),14,ui.text);
            transcript.setTextIsSelectable(true);form.addView(transcript);
        },null,true);
    }

    private void openPresets(){
        title("Radio presets","plus","Create preset",()->presetEditor(new JSONObject(),false));
        LinearLayout body=pageScroll();
        String endpoint=origin();
        submit(()->HubClient.request(endpoint,"/api/presets","GET",null),data->{
            if(!isVisible(body)||tab!=Tab.PRESETS)return;
            LinearLayout actions=ui.row();
            actions.addView(ui.pill("Import",false,()->importJson("presets")));
            actions.addView(ui.pill("Export",false,()->exportJson("dualmesh-presets.json",data)),margins(-2,-2,6,0,0,0));
            actions.addView(ui.pill("Save "+radio,false,this::saveCurrentPreset),margins(-2,-2,6,0,0,0));
            body.addView(actions,margins(-1,-2,0,0,0,8));
            body.addView(ui.pill("Refresh published presets",false,()->authorizedPost("/api/presets/refresh",new JSONObject(),
                    result->{toast(result.optInt("count")+" presets available"+(result.optBoolean("offband_refreshed")?"":" · Offband cache retained"));show(false);})),margins(-2,-2,0,0,0,8));
            EditText search=field("Search presets","",true);body.addView(ui.searchBar(search),margins(-1,-2,0,0,0,8));
            LinearLayout list=ui.column();body.addView(list);
            Consumer<String> render=text->{
                list.removeAllViews();
                JSONArray presets=data.optJSONArray("presets");
                ArrayList<JSONObject> values=new ArrayList<>();
                if(presets!=null) for(int i=0;i<presets.length();i++){JSONObject it=presets.optJSONObject(i);if(it!=null)values.add(it);}
                values.sort((a,b)->Boolean.compare(b.optBoolean("favorite"),a.optBoolean("favorite")));
                java.util.Map<String,LinearLayout> groups=new java.util.LinkedHashMap<>();
                for(JSONObject preset:values){
                    String title=preset.optString("name");
                    if(!Conversations.matches(text.toLowerCase(Locale.ROOT),title,preset.optString("catalog"),presetLine(preset)))continue;
                    String groupName=preset.optBoolean("favorite")?"Favorites":preset.optBoolean("custom")?"Custom":
                            preset.optString("region",title.split("[ (:-]",2)[0]);
                    LinearLayout group=groups.get(groupName);
                    if(group==null){group=ui.column();list.addView(group);section(group,groupName);groups.put(groupName,group);}
                    item(group,"tower",(preset.optBoolean("favorite")?"★ ":"")+title,presetLine(preset),"",()->presetDetails(preset));
                }
                if(list.getChildCount()==0)empty(list,"No matching presets","Try another name or frequency.");
            };
            render.accept("");watch(search,render);
        },()->{if(isVisible(body))empty(body,"Presets unavailable","Connect to the Pi Build 5 service.");},false);
    }

    private String presetLine(JSONObject p){return p.optString("freq")+" MHz · "+p.optString("bw")+" kHz · SF"+p.optString("sf")+" · 4/"+p.optString("cr");}
    private void presetDetails(JSONObject preset){
        String[] actions=preset.optBoolean("custom")?new String[]{"Preview and apply","Favorite / unfavorite","Duplicate","Edit","Delete"}:
                new String[]{"Preview and apply","Favorite / unfavorite","Duplicate"};
        LinearLayout body=dialogFields();
        body.addView(ui.label(presetLine(preset),14,ui.text));
        if(preset.has("source")){
            TextView source=ui.label(preset.optString("source")+"\nRetrieved "+preset.optString("retrieved"),12,ui.muted);
            source.setTextIsSelectable(true);body.addView(source,margins(-1,-2,0,4,0,0));
        }
        if(preset.has("path_hash_size"))body.addView(ui.label("Published path hash size: "+preset.optInt("path_hash_size")+" bytes · configure separately.",12,ui.muted));
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(preset.optString("name")).setView(body).setNegativeButton("Done",null).create();
        for(int i=0;i<actions.length;i++){
            int action=i;body.addView(ui.pill(actions[i],false,()->{
                dialog.dismiss();
                try{
                    if(action==0)applyPreset(preset);
                    else if(action==1)authorizedPost("/api/presets",new JSONObject().put("action","favorite").put("id",preset.optString("id"))
                            .put("enabled",!preset.optBoolean("favorite")),result->show(false));
                    else if(action==2||action==3)presetEditor(preset,action==3);
                    else new AlertDialog.Builder(this).setTitle("Delete custom preset?").setNegativeButton("Cancel",null)
                        .setPositiveButton("Delete",(view,id)->{
                            try{authorizedPost("/api/presets",new JSONObject().put("action","delete").put("id",preset.optString("id")),result->show(false));}
                            catch(org.json.JSONException ignored){}
                        }).show();
                }catch(org.json.JSONException error){toast("Invalid preset");}
            }),margins(-2,-2,0,4,0,0));
        }
        dialog.show();
    }
    private void applyPreset(JSONObject preset){
        if(!preset.optBoolean("applicable")){toast("This published preset is outside this deployment’s supported US radio settings.");return;}
        new AlertDialog.Builder(this).setTitle("Apply preset to")
                .setItems(HubClient.NETWORKS,(dialog,index)->{
                    String network=HubClient.NETWORKS[index],endpoint=origin();
                    submit(()->HubClient.request(endpoint,"/api/monitor","GET",null),data->{
                        JSONObject info=object(object(object(data,"radios"),network),"info");
                        try{
                            JSONObject command=new JSONObject().put("action","radio").put("freq",preset.getDouble("freq"))
                                    .put("bw",preset.getDouble("bw")).put("sf",preset.getInt("sf")).put("cr",preset.getInt("cr"));
                            String before=info.optString("radio_freq","—")+" MHz · "+info.optString("radio_bw","—")+" kHz · SF"+info.optString("radio_sf","—")+" · 4/"+info.optString("radio_cr","—");
                            confirmCommand(network,"Current: "+before+"\nTarget: "+presetLine(preset)+"\nOther nodes must have matching settings.",command);
                        }catch(org.json.JSONException error){toast("Invalid preset");}
                    },null,true);
                }).show();
    }
    private void saveCurrentPreset(){
        String endpoint=origin(),network=radio;
        submit(()->HubClient.request(endpoint,"/api/monitor","GET",null),data->{
            JSONObject info=object(object(object(data,"radios"),network),"info");
            try{presetEditor(new JSONObject().put("name",network+" current").put("freq",info.opt("radio_freq"))
                    .put("bw",info.opt("radio_bw")).put("sf",info.opt("radio_sf")).put("cr",info.opt("radio_cr")),false);}
            catch(org.json.JSONException error){toast("Radio settings unavailable");}
        },null,true);
    }
    private void presetEditor(JSONObject preset,boolean update){
        LinearLayout form=dialogFields();
        EditText name=field("Name",preset.optString("name"),true),freq=field("Frequency MHz",preset.optString("freq"),true),
                bandwidth=field("Bandwidth kHz",preset.optString("bw"),true),sf=field("Spreading factor",preset.optString("sf"),true),
                cr=field("Coding rate",preset.optString("cr"),true);
        for(EditText value:new EditText[]{name,freq,bandwidth,sf,cr})form.addView(value);
        new AlertDialog.Builder(this).setTitle(update?"Edit preset":"Save custom preset").setView(form).setNegativeButton("Cancel",null)
                .setPositiveButton("Save",(dialog,id)->{
                    try{JSONObject value=new JSONObject().put("name",name.getText().toString()).put("freq",Double.parseDouble(freq.getText().toString()))
                        .put("bw",Double.parseDouble(bandwidth.getText().toString())).put("sf",Integer.parseInt(sf.getText().toString()))
                        .put("cr",Integer.parseInt(cr.getText().toString()));
                        authorizedPost("/api/presets",new JSONObject().put("action","save").put("id",update?preset.optString("id"):"")
                                .put("preset",value),result->show(false));
                    }catch(Exception error){toast("Enter a name and valid LoRa settings.");}
                }).show();
    }

    private void authorizedPost(String path,JSONObject payload,Consumer<JSONObject> done){
        String endpoint=origin();
        withAdmin(endpoint,access->submit(()->HubClient.request(endpoint,path,"POST",payload,access),done,null,true));
    }

    private void copyText(String label,String text){
        getSystemService(android.content.ClipboardManager.class).setPrimaryClip(android.content.ClipData.newPlainText(label,text));
    }

    private void exportJson(String name,JSONObject document){
        pendingExport=document;
        startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/json").putExtra(Intent.EXTRA_TITLE,name),EXPORT_JSON);
    }
    private void importJson(String kind){
        importKind=kind;
        startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/json"),IMPORT_JSON);
    }
    @Override public void onActivityResult(int code,int result,Intent intent){
        super.onActivityResult(code,result,intent);
        if(result!=RESULT_OK||intent==null||intent.getData()==null)return;
        android.net.Uri uri=intent.getData();
        if(code==EXPORT_JSON&&pendingExport!=null){
            JSONObject data=pendingExport;pendingExport=null;
            submit(()->{
                try(java.io.OutputStream out=getContentResolver().openOutputStream(uri)){out.write(data.toString(2).getBytes(StandardCharsets.UTF_8));}
                return new JSONObject();
            },dataOut->toast("Export saved"),null,true);
        }else if(code==915){
            submit(()->{
                try(java.io.OutputStream out=getContentResolver().openOutputStream(uri)){
                    java.nio.file.Files.copy(new java.io.File(getCacheDir(),OfficialUpdates.PI).toPath(),out);
                }
                return new JSONObject();
            },data->toast("Verified Pi bundle saved"),null,true);
        }else if(code==IMPORT_JSON){
            String type=importKind;
            submit(()->{
                try(java.io.InputStream input=getContentResolver().openInputStream(uri);java.io.ByteArrayOutputStream bytes=new java.io.ByteArrayOutputStream()){
                    byte[] buffer=new byte[8192];
                    for(int n;(n=input.read(buffer))>=0;){if(bytes.size()+n>1_000_000)throw new java.io.IOException("Import too large");bytes.write(buffer,0,n);}
                    return new JSONObject(bytes.toString("UTF-8"));
                }
            },data->{
                if(type.equals("presets")){
                    try{authorizedPost("/api/presets",new JSONObject().put("action","import").put("presets",data.getJSONArray("presets")),
                            resultBody->show(false));}
                    catch(org.json.JSONException error){toast("This file does not contain a presets array.");}
                }else{
                    JSONArray custom=data.optJSONArray("custom");
                    if(custom==null||custom.length()>100){toast("Invalid command profile.");return;}
                    String prefix=data.optString("prefix","!");
                    if(prefix.length()>8){toast("Invalid command prefix.");return;}
                    prefs.edit().putString(profileKey("custom_commands"),custom.toString()).putString(profileKey("command_prefix"),prefix).apply();
                    toast("Command profile imported");
                }
            },null,true);
        }
    }

    private void credentialSettings(){
        String endpoint=origin();
        LinearLayout form=dialogFields();
        form.addView(ui.label(piCredentials.has(endpoint)?"A credential is saved for this Pi.":"No Pi credential saved.",14,ui.muted));
        Switch biometric=toggle("Require device unlock",piCredentials.requiresDeviceAuth(endpoint));
        biometric.setVisibility(Build.VERSION.SDK_INT>=30?View.VISIBLE:View.GONE);
        form.addView(biometric);
        biometric.setOnCheckedChangeListener((view,checked)->{
            piCredentials.requireDeviceAuth(endpoint,checked);
            unlockedPiToken="";
        });
        new AlertDialog.Builder(this).setTitle("Pi credentials").setView(form)
                .setNegativeButton("Done",null).setNeutralButton("Forget",(dialog,id)->{
                    piCredentials.forget(endpoint);unlockedPiToken="";toast("Pi credential removed");
                }).setPositiveButton("Set or replace",(dialog,id)->enterPiToken(endpoint,access->toast("Pi credential verified"))).show();
    }

    private void enterPiToken(String endpoint,Consumer<String> action){
        LinearLayout form=dialogFields();
        EditText token=field("Pi radio admin token","",true);
        token.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        form.addView(token);
        new AlertDialog.Builder(this).setTitle("Sign in to the Pi").setView(form).setNegativeButton("Cancel",null)
                .setPositiveButton("Verify and save",(dialog,id)->{
                    String access=token.getText().toString().trim();
                    if(access.length()<32){toast("Enter the authorized Pi token.");return;}
                    submit(()->{
                        JSONObject response=HubClient.request(endpoint,"/api/admin/session","GET",null,access);
                        piCredentials.save(endpoint,access);
                        return response;
                    },response->{if(origin().equals(endpoint)){
                        unlockedPiOrigin=endpoint;unlockedPiToken=access;action.accept(access);
                    }},null,true);
                }).show();
    }

    private void withAdmin(String endpoint,Consumer<String> action){
        if(!endpoint.equals(origin())){toast("The Pi address changed. Reopen the page.");return;}
        if(endpoint.equals(unlockedPiOrigin)&&!unlockedPiToken.isEmpty()){action.accept(unlockedPiToken);return;}
        if(!piCredentials.has(endpoint)){enterPiToken(endpoint,action);return;}
        Runnable open=()->{
            try{
                unlockedPiToken=piCredentials.load(endpoint);unlockedPiOrigin=endpoint;
                if(!unlockedPiToken.isEmpty())action.accept(unlockedPiToken);
                else enterPiToken(endpoint,action);
            }catch(Exception error){toast("Unable to unlock the credential. Replace it in Settings.");}
        };
        if(!piCredentials.requiresDeviceAuth(endpoint)){open.run();return;}
        if(Build.VERSION.SDK_INT<30){toast("Device authentication is unavailable.");return;}
        int methods=android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG |
                android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL;
        android.hardware.biometrics.BiometricManager manager=getSystemService(android.hardware.biometrics.BiometricManager.class);
        if(manager==null||manager.canAuthenticate(methods)!=android.hardware.biometrics.BiometricManager.BIOMETRIC_SUCCESS){
            toast("Set up device authentication in Android settings first.");return;
        }
        new android.hardware.biometrics.BiometricPrompt.Builder(this).setTitle("Unlock Pi administration")
                .setAllowedAuthenticators(methods).build().authenticate(new android.os.CancellationSignal(),getMainExecutor(),
                new android.hardware.biometrics.BiometricPrompt.AuthenticationCallback(){
                    @Override public void onAuthenticationSucceeded(android.hardware.biometrics.BiometricPrompt.AuthenticationResult result){
                        if(!isDestroyed()&&origin().equals(endpoint))open.run();
                    }
                });
    }

    private final java.util.Map<String,TextView> receptionIndicators=new java.util.LinkedHashMap<>();
    private JSONObject receptionState=new JSONObject();
    private boolean loadingReception;
    private long receptionUpdated;
    private String receptionOrigin="";
    private void receptionBar(LinearLayout header){
        LinearLayout bar=ui.row();
        receptionIndicators.clear();
        for(String network:HubClient.NETWORKS){
            TextView label=ui.label("",11,ui.muted);
            label.setMinHeight(dp(48));
            label.setGravity(Gravity.CENTER_VERTICAL);
            label.setMaxLines(2);
            label.setEllipsize(android.text.TextUtils.TruncateAt.END);
            label.setPadding(dp(8),dp(4),dp(6),dp(4));
            ui.action(label,ui.raised,24,Color.TRANSPARENT,()->directReception(network));
            LinearLayout.LayoutParams placement=new LinearLayout.LayoutParams(0,-2,1);
            placement.setMargins(dp(2),0,dp(2),0);
            bar.addView(label,placement);
            receptionIndicators.put(network,label);
        }
        header.addView(bar,new LinearLayout.LayoutParams(0,-2,1));
        paintReception();
        updateReception();
    }
    private void updateReception(){
        if(loadingReception||receptionIndicators.isEmpty()||android.os.SystemClock.elapsedRealtime()-receptionUpdated<4000)return;
        loadingReception=true;receptionUpdated=android.os.SystemClock.elapsedRealtime();
        String endpoint=origin();
        submit(()->HubClient.request(endpoint,"/api/reception","GET",null),response->{
            loadingReception=false;
            if(!endpoint.equals(origin()))return;
            receptionState=object(response,"radios");receptionOrigin=endpoint;paintReception();
        },()->{loadingReception=false;paintReception();},false);
    }
    private void paintReception(){
        for(String network:HubClient.NETWORKS){
            TextView label=receptionIndicators.get(network);
            if(label==null)continue;
            JSONObject sample=receptionOrigin.equals(origin())?object(object(receptionState,network),"latest"):new JSONObject();
            double snr=sample.optDouble("snr");
            boolean has=sample.has("at");
            int bars=!Double.isFinite(snr)?0:snr>=8?4:snr>=2?3:snr>=-5?2:1;
            String signal=new String[]{"—","▂","▂▄","▂▄▆","▂▄▆█"}[bars];
            String info=network+" "+signal+" "+(has?prettySignal(sample,"snr"," dB"):"—");
            label.setText(info+"\n"+(has?observedName(object(sample,"transmitter"))+" · "+age(sample.optLong("at")):"No identified last hop"));
            label.setTextColor(bars>=3?ui.accent:bars==2?ui.pending:bars==1?ui.danger:ui.muted);
            label.setContentDescription(network+" direct reception");
        }
    }
    private String age(long seconds){
        long elapsed=Math.max(0,System.currentTimeMillis()/1000-seconds);
        return elapsed<60?elapsed+"s":elapsed<3600?elapsed/60+"m":elapsed/3600+"h";
    }
    private String observedName(JSONObject identity){
        String name=identity.isNull("name")?"":identity.optString("name");
        if(!name.isEmpty())return name;
        String prefix=identity.optString("identifier","—");
        return "ambiguous".equals(identity.optString("state"))?"Ambiguous "+prefix:"Unknown "+prefix;
    }
    private void directReception(String network){
        String endpoint=origin();
        LinearLayout body=ui.column(), controls=ui.row(), list=ui.column();
        ScrollView scroll=new ScrollView(this);scroll.addView(list);
        body.addView(controls);
        body.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        empty(list,"Loading observations",network);
        android.app.Dialog page=ui.detailSheet(network+" · Direct Reception",body);
        ArrayList<JSONObject> stations=new ArrayList<>();
        Consumer<Integer> render=sort->{
            list.removeAllViews();
            if(stations.isEmpty()){
                empty(list,"No attributable last hops","Signed adverts and forwarded flood packets appear here.");
                return;
            }
            if(sort==1)stations.sort((a,b)->Double.compare(object(b,"latest").optDouble("rssi",Double.NEGATIVE_INFINITY),
                    object(a,"latest").optDouble("rssi",Double.NEGATIVE_INFINITY)));
            else if(sort==2)stations.sort((a,b)->observedName(object(a,"identity")).compareToIgnoreCase(observedName(object(b,"identity"))));
            else stations.sort((a,b)->Long.compare(object(b,"latest").optLong("id"),object(a,"latest").optLong("id")));
            for(JSONObject station:stations){
                JSONObject latest=object(station,"latest"),identity=object(station,"identity");
                LinearLayout group=ui.column(),history=ui.column();
                list.addView(group);
                String recent=station.optInt("count")+" packets · "+age(latest.optLong("at"));
                item(group,"tower",observedName(identity),identity.optString("identifier")+" · "+recent,
                     prettySignal(latest,"rssi"," dBm")+" · "+prettySignal(latest,"snr"," dB"),
                     ()->history.setVisibility(history.getVisibility()==View.VISIBLE?View.GONE:View.VISIBLE));
                JSONArray samples=station.optJSONArray("history");
                if(samples!=null)for(int j=0;j<samples.length();j++){
                    JSONObject sample=samples.optJSONObject(j);if(sample==null)continue;
                    item(history,"tower",shortTime(sample.optLong("at")*1000),
                            prettySignal(sample,"rssi"," dBm")+" · "+prettySignal(sample,"snr"," dB"),"",()->packetDetails(sample));
                }
                history.setVisibility(View.GONE);group.addView(history);
            }
        };
        controls.addView(ui.pill("Full traffic",false,()->{
            page.dismiss();trafficNet=network;selectTab(Tab.TRAFFIC);
        }));
        submit(()->HubClient.request(endpoint,"/api/reception?radio="+network,"GET",null),data->{
            if(!page.isShowing())return;
            JSONArray received=object(object(data,"radios"),network).optJSONArray("stations");
            if(received!=null)for(int i=0;i<received.length();i++){
                JSONObject station=received.optJSONObject(i);
                if(station!=null)stations.add(station);
            }
            controls.addView(ui.pill("Sort",false,()->new AlertDialog.Builder(this).setTitle("Sort receptions")
                    .setItems(new String[]{"Most recent","Strongest RSSI","Node name"},(dialog,index)->render.accept(index)).show()));
            render.accept(0);
        },()->{if(page.isShowing()){list.removeAllViews();empty(list,"Reception unavailable","Check the Pi connection.");}},false);
    }

    private void openTerminal(){
        startActivity(new Intent(this,TerminalActivity.class).putExtra("origin",origin()).putExtra("dark",ui.dark));
    }

    private void checkUpdates(){
        String installed;
        try{installed=String.valueOf(packageVersion(getPackageManager().getPackageInfo(getPackageName(),0)));}
        catch(Exception error){installed="5";}
        final String current=installed;
        TextView progress=ui.label("Checking the official GitHub release list…",14,ui.text);
        LinearLayout form=dialogFields();form.addView(progress);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("DualMesh updates").setView(form).setNegativeButton("Close",null).create();
        dialog.show();
        submit(OfficialUpdates::latest,release->{
            if(!dialog.isShowing())return;
            String tag=release.optString("tag_name");
            int available=OfficialUpdates.build(tag);
            progress.setText("Installed Android build "+current+"\nAvailable official build "+available);
            form.addView(ui.pill("Download verified APK",true,()->confirmDownload(release,OfficialUpdates.APK)),margins(-2,-2,0,6,0,0));
            form.addView(ui.pill("Download verified Pi bundle",false,()->confirmDownload(release,OfficialUpdates.PI)),margins(-2,-2,0,6,0,0));
            form.addView(ui.pill("Apply or roll back on Pi",false,()->{dialog.dismiss();openTerminal();}),margins(-2,-2,0,6,0,0));
        },()->progress.setText("GitHub release check failed. Verify internet access and retry."),false);
    }

    private void confirmDownload(JSONObject release,String asset){
        String proposal=release.optString("tag_name");
        new AlertDialog.Builder(this).setTitle("Download "+asset+"?")
                .setMessage("Verify the official "+proposal+" checksum before opening this file.")
                .setNegativeButton("Cancel",null).setPositiveButton("Download",(dialog,id)->downloadUpdate(release,asset)).show();
    }
    private void downloadUpdate(JSONObject release,String asset){
        boolean apk=asset.equals(OfficialUpdates.APK);
        TextView meter=ui.label("Downloading and checking SHA-256…",14,ui.text);
        LinearLayout content=dialogFields();content.addView(meter);
        AlertDialog progress=new AlertDialog.Builder(this).setTitle(asset).setView(content).setNegativeButton("Close",null).create();
        progress.show();
        java.io.File target=new java.io.File(getCacheDir(),asset);
        submit(()->{
            OfficialUpdates.download(release,asset,target,count->handler.post(()->{
                if(progress.isShowing())meter.setText("Downloaded "+count/1024+" KiB");
            }));
            if(apk){
                int flags=Build.VERSION.SDK_INT>=28?PackageManager.GET_SIGNING_CERTIFICATES:PackageManager.GET_SIGNATURES;
                android.content.pm.PackageInfo pending=getPackageManager().getPackageArchiveInfo(target.getAbsolutePath(),flags);
                if(pending==null||!getPackageName().equals(pending.packageName))throw new java.io.IOException("APK package identity mismatch");
                if(packageVersion(pending)!=OfficialUpdates.build(release.optString("tag_name")))throw new java.io.IOException("APK build number mismatch");
                android.content.pm.PackageInfo installed=getPackageManager().getPackageInfo(getPackageName(),flags);
                android.content.pm.Signature[] current=Build.VERSION.SDK_INT>=28?installed.signingInfo.getApkContentsSigners():installed.signatures;
                android.content.pm.Signature[] incoming=Build.VERSION.SDK_INT>=28?pending.signingInfo.getApkContentsSigners():pending.signatures;
                return new JSONObject().put("same_signer",java.util.Arrays.equals(current,incoming));
            }
            return new JSONObject();
        },verified->{
            if(progress.isShowing())progress.dismiss();
            if(apk){
                if(!verified.optBoolean("same_signer")){
                    new AlertDialog.Builder(this).setTitle("APK verified · signer differs")
                            .setMessage("Android cannot update in place. Save your settings and open the release page for clean-install instructions.")
                            .setNegativeButton("Done",null).setPositiveButton("Open release",(dialog,id)->startActivity(new Intent(Intent.ACTION_VIEW,
                                    android.net.Uri.parse(OfficialUpdates.RELEASES+"/tag/"+release.optString("tag_name"))))).show();
                }else{
                    new AlertDialog.Builder(this).setTitle("Verified APK").setMessage("Open the Android package installer?")
                            .setNegativeButton("Cancel",null).setPositiveButton("Open installer",(dialog,id)->installUpdate()).show();
                }
            }else{
                startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/gzip")
                        .putExtra(Intent.EXTRA_TITLE,OfficialUpdates.PI).addCategory(Intent.CATEGORY_OPENABLE),915);
            }
        },()->{if(progress.isShowing())progress.dismiss();},true);
    }
    private long packageVersion(android.content.pm.PackageInfo info){
        return Build.VERSION.SDK_INT>=28?info.getLongVersionCode():info.versionCode;
    }
    private void installUpdate(){
        if(!getPackageManager().canRequestPackageInstalls()){
            new AlertDialog.Builder(this).setTitle("Allow Android installation").setMessage(
                    "Allow this app to open the package installer, then check Updates again.")
                    .setNegativeButton("Cancel",null).setPositiveButton("Android settings",(dialog,id)->startActivity(new Intent(
                            android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,android.net.Uri.parse("package:"+getPackageName())))).show();
            return;
        }
        android.net.Uri uri=android.net.Uri.parse("content://"+getPackageName()+".updates/"+OfficialUpdates.APK);
        startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
    }

    private void repeaterDialog(JSONObject contact){repeaterDialog(contact,radio);}
    private void repeaterDialog(JSONObject contact,String network){
        String key=contact.optString("key"), endpoint=origin();
        LinearLayout outer=dialogFields();
        EditText credential=field("Repeater guest or administrator password","",true);
        credential.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        String savedKey="repeater:"+endpoint+"|"+network+"|"+key;
        PiCredentials repeaterVault=new PiCredentials(getSharedPreferences("repeater_credentials",MODE_PRIVATE));
        if(repeaterVault.has(savedKey)){
            try{credential.setText(repeaterVault.load(savedKey));}
            catch(Exception unavailable){toast("Could not unlock the saved repeater credential.");}
        }
        LinearLayout identity=card(outer);
        identity.addView(ui.strong(Conversations.contactName(contact),16));
        TextView keyLine=ui.label(Conversations.shortKey(key)+" · "+network,12,ui.muted);
        ui.action(keyLine,Color.TRANSPARENT,8,Color.TRANSPARENT,()->copyText("Repeater public key",key));
        keyLine.setMinHeight(dp(48));
        identity.addView(keyLine);
        identity.addView(ui.label(prettySignal(contact,"observed_snr"," dB")+" · "+
                (lastHeard(contact)>0?shortTime(lastHeard(contact)*1000):"Last heard unavailable"),12,ui.muted));
        LinearLayout tabs=ui.column();outer.addView(tabs,margins(-1,-2,0,3,0,5));
        ScrollView scroller=new ScrollView(this);
        LinearLayout area=ui.column(); scroller.addView(area);outer.addView(scroller,new LinearLayout.LayoutParams(-1,0,1));
        EditText command=field("Repeater command","status",true);
        TextView output=ui.label("Ready",13,ui.muted);output.setTextIsSelectable(true);
        ArrayList<String> history=new ArrayList<>();
        JSONObject[] lastRadioReading={new JSONObject()};
        android.app.Dialog[] repeaterPage={null};
        Runnable run=()->{
            String password=credential.getText().toString(), text=command.getText().toString().trim();
            if(!endpoint.equals(origin())){toast("The Pi address changed. Reopen the repeater.");return;}
            boolean localRoute=text.startsWith("route ");
            if(text.isEmpty()){toast("Enter a repeater command.");return;}
            if(!localRoute&&password.isEmpty()){toast("Open the repeater session and enter its password.");return;}
            boolean disruptive=(localRoute&&!text.equals("route show"))||text.startsWith("set ")||text.startsWith("tempradio ")||text.startsWith("neighbor.remove ")||text.startsWith("region allowf ")||text.startsWith("region denyf ")||text.startsWith("region home ")||text.startsWith("region default ")||text.startsWith("region put ")||text.startsWith("region remove ")||
                    text.startsWith("setperm ")||text.equals("region save")||
                    java.util.Arrays.asList("reboot","advert","advert.zerohop","discover.neighbors","clock sync").contains(text);
            Runnable execute=()->withAdmin(endpoint,token->{
                history.add(text);
                output.setText("Waiting for "+text+"…");
                submit(()->HubClient.request(endpoint,"/api/repeater/"+network,"POST",new JSONObject().put("key",key)
                        .put("password",password).put("command",text).put("confirm",disruptive),token),
                        response->pollRepeater(endpoint,network,response.optLong("id"),token,0,output,reading->lastRadioReading[0]=reading),
                        ()->output.setText("Request could not be queued"),true);
            });
            String impact=text.startsWith("setperm ")?"This may change who can administer the repeater. Verify the result over serial.":
                    localRoute?"This uses the selected companion and can change how it reaches this repeater.":
                    text.startsWith("region ")?"This affects repeater forwarding. Read back the change before saving it.":
                    "A radio change can interrupt the link. Record current settings before applying it.";
            if(disruptive)new AlertDialog.Builder(this).setTitle("Send once to "+network+"?")
                .setMessage(text+"\n"+impact+" This request will not retry automatically.")
                .setNegativeButton("Cancel",null).setPositiveButton("Send",(dialog,id)->execute.run()).show();
            else execute.run();
        };
        java.util.concurrent.atomic.AtomicReference<Consumer<String>> switchPage=new java.util.concurrent.atomic.AtomicReference<>();
        Consumer<String> page=selected->{
            if(command.getParent() instanceof android.view.ViewGroup)((android.view.ViewGroup)command.getParent()).removeView(command);
            area.removeAllViews();
            tabs.removeAllViews();
            if(output.getParent() instanceof android.view.ViewGroup)
                ((android.view.ViewGroup)output.getParent()).removeView(output);
            LinearLayout resultGroup=card(area);
            resultGroup.addView(ui.strong("Session response",13));
            resultGroup.addView(output,margins(-1,-2,0,5,0,0));
            if("Network".equals(selected)){
                LinearLayout session=card(area);
                session.addView(ui.strong("Repeater session",14));
                session.addView(ui.label(repeaterVault.has(savedKey)?"Saved credential · verify session":"Sign in to verify guest or administrator access",12,ui.muted));
                session.addView(ui.pill("Verify repeater login",false,()->{
                    LinearLayout form=dialogFields();
                    EditText passwordField=field("Repeater password",credential.getText().toString(),true);
                    passwordField.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
                    form.addView(passwordField);
                    Switch remember=toggle("Remember on this phone",repeaterVault.has(savedKey));
                    form.addView(remember);
                    ui.filterSheet("Repeater session",form,"Forget saved password",()->{
                        repeaterVault.forget(savedKey);credential.setText("");output.setText("Saved repeater password removed.");
                    },()->{
                        String secret=passwordField.getText().toString();
                        if(secret.isEmpty()||secret.getBytes(StandardCharsets.UTF_8).length>64){toast("Enter a repeater password of up to 64 bytes.");return;}
                        credential.setText(secret);
                        if(remember.isChecked()){
                            try{repeaterVault.save(savedKey,secret);}
                            catch(Exception unavailable){toast("Could not save the repeater credential.");}
                        }else repeaterVault.forget(savedKey);
                        command.setText("login");run.run();
                    });
                }));
                LinearLayout advert=card(area);
                section(advert,"Advertisement");
                advert.addView(ui.label(contact.has("observed_hops")?contact.optInt("observed_hops")+" observed hops":"Path unavailable",13,ui.muted));
                repeaterChoice(advert,command,run,"Request direct advert","advert.zerohop");
                LinearLayout routing=card(area);
                section(routing,"Companion routing");
                repeaterChoice(routing,command,run,"Read stored route","route show");
                repeaterChoice(routing,command,run,"Discover a path","route discover");
                repeaterChoice(routing,command,run,"Use direct routing","route direct");
                repeaterChoice(routing,command,run,"Use flood routing","route flood");
                routing.addView(ui.pill("Set manual path",false,()->{
                    EditText path=field("Hash width and path, e.g. 1:ab12","",true);
                    new AlertDialog.Builder(this).setTitle("Set manual path").setView(path)
                        .setNegativeButton("Cancel",null).setPositiveButton("Review",(dialog,which)->{
                            command.setText("route set "+path.getText().toString().trim().toLowerCase(Locale.ROOT));run.run();
                        }).show();
                }));
                LinearLayout ping=card(area);
                section(ping,"Ping");
                repeaterChoice(ping,command,run,"Status round-trip","status");
                LinearLayout neighbors=card(area);
                section(neighbors,"Neighbours");
                repeaterChoice(neighbors,command,run,"Read neighbours","neighbors");
                repeaterChoice(neighbors,command,run,"Discover neighbours","discover.neighbors");
                neighbors.addView(ui.pill("Remove neighbour",false,()->{
                    EditText input=field("Neighbour public key","",true);
                    new AlertDialog.Builder(this).setTitle("Remove neighbour").setView(input)
                            .setNegativeButton("Cancel",null).setPositiveButton("Review",(dialog,which)->{
                                command.setText("neighbor.remove "+input.getText().toString().trim().toLowerCase(Locale.ROOT));run.run();
                            }).show();
                }));

                LinearLayout regions=card(area);
                section(regions,"Regions and permissions");
                repeaterChoice(regions,command,run,"Read home region","region home");
                repeaterChoice(regions,command,run,"Read region tree","region");
                repeaterChoice(regions,command,run,"Read default region","region default");
                regions.addView(ui.pill("Manage region",false,()->{
                    LinearLayout form=dialogFields();
                    EditText name=field("Exact region name or wildcard","",true);
                    form.addView(name);
                    EditText parent=field("Optional parent for new region","",true);
                    form.addView(parent);
                    String[] actions={"Read region","Allow flood traffic","Deny flood traffic","Set home region","Set default region","Create region","Remove region"};
                    String[] verbs={"get","allowf","denyf","home","default","put","remove"};
                    android.widget.Spinner choice=new android.widget.Spinner(this);
                    choice.setAdapter(new android.widget.ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,actions));
                    form.addView(choice,lp(-1,48));
                    ui.filterSheet("Manage region",form,null,null,()->{
                        String region=name.getText().toString().trim();
                        if(!region.matches("(?:\\*|#?[A-Za-z0-9][A-Za-z0-9_-]{0,30})")){
                            toast("Enter an exact region name or *.");
                            return;
                        }
                        String action=verbs[choice.getSelectedItemPosition()];
                        String parentName=parent.getText().toString().trim();
                        if(action.equals("put")&&!parentName.isEmpty()&&!parentName.matches("(?:\\*|#?[A-Za-z0-9][A-Za-z0-9_-]{0,30})")){
                            toast("Enter an exact parent name or *.");
                            return;
                        }
                        command.setText("region "+action+" "+region+(action.equals("put")&&!parentName.isEmpty()?" "+parentName:""));
                        run.run();
                    });
                }));
                repeaterChoice(regions,command,run,"Save region configuration","region save");
                regions.addView(ui.pill("Access permissions",false,()->{
                    LinearLayout form=dialogFields();
                    EditText peer=field("Companion public key","",true);form.addView(peer);
                    String[] levels={"Guest","Read-only","Read-write","Administrator","Remove entry"};
                    android.widget.Spinner access=new android.widget.Spinner(this);
                    access.setAdapter(new android.widget.ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,levels));
                    form.addView(access,lp(-1,48));
                    form.addView(ui.label("Verify the updated access list using the repeater serial console.",13,ui.muted));
                    new AlertDialog.Builder(this).setTitle("Companion access").setView(form)
                        .setNegativeButton("Cancel",null).setPositiveButton("Review",(dialog,which)->{
                            String pubkey=peer.getText().toString().trim().toLowerCase(Locale.ROOT);
                            if(!pubkey.matches("[0-9a-f]{64}")){toast("Enter a complete 64-character hexadecimal key.");return;}
                            int level=access.getSelectedItemPosition();
                            command.setText("setperm "+pubkey+(level<4?" "+level:""));run.run();
                        }).show();
                }));
                regions.addView(ui.label("ACL readback is serial-only in the documented firmware CLI.",12,ui.muted));
                String favoriteKey="favorite:"+origin()+"|"+network+"|"+key;
                area.addView(ui.pill(prefs.getBoolean(favoriteKey,false)?"Unfavorite repeater":"Favorite repeater",false,()->{
                    prefs.edit().putBoolean(favoriteKey,!prefs.getBoolean(favoriteKey,false)).apply();
                    toast("Repeater favorite updated");
                }));
                if(hasNodeLocation(contact))area.addView(ui.pill("Show location",false,()->{
                    if(!endpoint.equals(origin())){toast("The Pi address changed.");return;}
                    repeaterPage[0].dismiss();
                    switchForThread(network);mapNode=key;selectTab(Tab.MAP);
                }));
            }else if("State".equals(selected)){
                repeaterChoice(area,command,run,"Status and round-trip time","status");
                repeaterChoice(area,command,run,"Telemetry","telemetry");
                repeaterChoice(area,command,run,"Firmware","ver");
                repeaterChoice(area,command,run,"Owner","get owner.info");
                repeaterChoice(area,command,run,"Read clock","clock");
                repeaterChoice(area,command,run,"Synchronize clock","clock sync");
                repeaterChoice(area,command,run,"Repeat mode","get repeat");
                repeaterChoice(area,command,run,"Read radio settings","get radio");
                area.addView(ui.pill("Historical readings",false,()->withAdmin(endpoint,token->submit(
                    ()->HubClient.request(endpoint,"/api/repeater/"+network+"/history/"+key,"GET",null,token),data->{
                        JSONArray samples=data.optJSONArray("samples");
                        repeaterHistory(network,samples);
                    },null,true))));
            }else if("Radio".equals(selected)){
                repeaterChoice(area,command,run,"Read radio settings","get radio");
                repeaterChoice(area,command,run,"Read transmit power","get tx");
                area.addView(command);
                area.addView(ui.pill("Choose preset",false,()->repeaterPresetPicker(endpoint,command)));
                area.addView(ui.pill("Enter radio settings",false,()->radioForm("Repeater radio settings",lastRadioReading[0],settings->{
                    command.setText("set radio "+settings.optString("freq")+","+settings.optString("bw")+","+
                            settings.optString("sf")+","+settings.optString("cr"));
                    run.run();
                })));
                area.addView(ui.pill("Temporary radio settings",false,()->{
                    EditText duration=field("Duration (minutes)","5",true);
                    duration.setInputType(InputType.TYPE_CLASS_NUMBER);
                    new AlertDialog.Builder(this).setTitle("Temporary settings revert on the repeater")
                        .setView(duration).setNegativeButton("Cancel",null).setPositiveButton("Continue",(dialog,id)->{
                            String minutes=duration.getText().toString().trim();
                            if(!minutes.matches("[1-9]|[12][0-9]|30")){toast("Choose 1–30 minutes.");return;}
                            radioForm("Temporary repeater settings",lastRadioReading[0],settings->{
                                command.setText("tempradio "+settings.optString("freq")+","+settings.optString("bw")+","+
                                        settings.optString("sf")+","+settings.optString("cr")+","+minutes);
                                run.run();
                            });
                        }).show();
                }));
                area.addView(ui.pill("Review radio command",true,run));
                area.addView(ui.label("Record the current settings before changing frequencies. If contact is lost, restore those settings over serial.",13,ui.muted));
            }else{
                area.addView(command);
                area.addView(ui.pill("Run",true,run));
                area.addView(ui.pill("Presets / command reference",false,()->repeaterPresetPicker(endpoint,command)));
                area.addView(ui.pill("Command history",false,()->{
                    if(history.isEmpty()){toast("No commands sent in this session");return;}
                    new AlertDialog.Builder(this).setTitle("Command history").setItems(history.toArray(new String[0]),
                        (dialog,id)->command.setText(history.get(id))).show();
                }));
                area.addView(ui.pill("Copy response",false,()->copyText("Repeater response",output.getText().toString())));
            }
            tabs.addView(presentation.segments(new String[]{"Network","State","Console","Radio"},selected,
                    choice->switchPage.get().accept(choice)));
        };
        switchPage.set(page);
        page.accept("Network");
        repeaterPage[0]=fullScreenPage(network+" · "+Conversations.contactName(contact),outer);
    }
    private void repeaterHistory(String network,JSONArray samples){
        LinearLayout body=dialogFields();
        ScrollView scroll=new ScrollView(this);scroll.addView(body);
        fullScreenPage(network+" · Repeater history",scroll);
        if(samples==null||samples.length()==0){empty(body,"No retained readings","Request status or telemetry first.");return;}
        java.util.Map<String,ArrayList<Double>> series=new java.util.LinkedHashMap<>();
        for(int i=samples.length()-1;i>=0;i--){
            JSONObject sample=samples.optJSONObject(i);if(sample==null)continue;
            JSONObject values=object(sample,"payload");
            if("status".equals(sample.optString("kind"))){
                addHistoryValue(series,"Battery (V)",values.optDouble("bat")/1000);
                addHistoryValue(series,"RSSI (dBm)",values.optDouble("last_rssi"));
                addHistoryValue(series,"SNR (dB)",values.optDouble("last_snr"));
                addHistoryValue(series,"Packets received",values.optDouble("nb_recv"));
                addHistoryValue(series,"Packets transmitted",values.optDouble("nb_sent"));
            }
            JSONArray sensors=values.optJSONArray("sensors");
            if(sensors!=null)for(int j=0;j<sensors.length();j++){
                JSONObject sensor=sensors.optJSONObject(j);
                if(sensor!=null&&"temperature".equals(sensor.optString("type")))
                    addHistoryValue(series,"Temperature "+sensor.optInt("channel")+" (°C)",sensor.optDouble("value"));
            }
        }
        for(java.util.Map.Entry<String,ArrayList<Double>> item:series.entrySet()){
            ArrayList<Double> readings=item.getValue();
            double min=java.util.Collections.min(readings),max=java.util.Collections.max(readings);
            LinearLayout card=card(body);
            card.addView(ui.strong(item.getKey(),14));
            card.addView(ui.label(String.format(Locale.US,"Last %.2f · Range %.2f–%.2f · %d samples",
                    readings.get(readings.size()-1),min,max,readings.size()),12,ui.muted));
            if(readings.size()>1)card.addView(historyChart(readings,min,max),margins(-1,52,0,6,0,0));
        }
        section(body,"Recent readings");
        for(int i=0;i<samples.length();i++){
            JSONObject sample=samples.optJSONObject(i);if(sample==null)continue;
            LinearLayout card=card(body);
            card.addView(ui.strong(shortTime((long)(sample.optDouble("at")*1000))+" · "+sample.optString("kind"),13));
            card.addView(ui.label(repeaterText(sample.opt("payload")),13,ui.muted));
        }
    }

    private static void addHistoryValue(java.util.Map<String,ArrayList<Double>> series,String key,double value){
        if(Double.isFinite(value))series.computeIfAbsent(key,ignored->new ArrayList<>()).add(value);
    }

    private View historyChart(ArrayList<Double> readings,double minimum,double maximum){
        return new View(this){
            private final android.graphics.Paint paint=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(android.graphics.Canvas canvas){
                super.onDraw(canvas);
                float margin=dp(4),width=getWidth()-2*margin,height=getHeight()-2*margin;
                if(width<=0||height<=0)return;
                android.graphics.Path path=new android.graphics.Path();
                for(int i=0;i<readings.size();i++){
                    float x=margin+width*i/(readings.size()-1);
                    float y=margin+height*(maximum==minimum?.5f:(float)((maximum-readings.get(i))/(maximum-minimum)));
                    if(i==0)path.moveTo(x,y);else path.lineTo(x,y);
                }
                paint.setColor(ui.accent);paint.setStyle(android.graphics.Paint.Style.STROKE);
                paint.setStrokeWidth(dp(2));canvas.drawPath(path,paint);
            }
        };
    }

    private void repeaterChoice(LinearLayout area,EditText command,Runnable run,String title,String value){
        area.addView(ui.pill(title,false,()->{command.setText(value);run.run();}),margins(-2,-2,0,2,0,2));
    }
    private String repeaterText(Object result){
        if(result==null||result==JSONObject.NULL)return "No authenticated response recorded.";
        if(!(result instanceof JSONObject))return String.valueOf(result);
        JSONObject data=(JSONObject)result;
        StringBuilder text=new StringBuilder();
        java.util.Iterator<String> keys=data.keys();
        while(keys.hasNext()){
            String key=keys.next();
            text.append(key.replace('_',' ')).append(": ").append(data.opt(key)).append("\n");
        }
        return text.toString();
    }
    private void repeaterPresetPicker(String endpoint,EditText command){
        submit(()->HubClient.request(endpoint,"/api/presets","GET",null),data->{
            JSONArray presets=data.optJSONArray("presets");
            ArrayList<JSONObject> values=new ArrayList<>();ArrayList<String> titles=new ArrayList<>();
            titles.add("Open official remote CLI reference");
            if(presets!=null)for(int i=0;i<presets.length();i++){
                JSONObject preset=presets.optJSONObject(i);
                if(preset!=null&&preset.optBoolean("applicable")){values.add(preset);titles.add(preset.optString("name")+" · "+presetLine(preset));}
            }
            new AlertDialog.Builder(this).setTitle("Repeater preset preview").setItems(titles.toArray(new String[0]),(dialog,index)->{
                if(index==0)startActivity(new Intent(Intent.ACTION_VIEW,android.net.Uri.parse("https://github.com/meshcore-dev/MeshCore/blob/main/docs/cli_commands.md")));
                else{
                    JSONObject preset=values.get(index-1);
                    command.setText("set radio "+preset.optString("freq")+","+preset.optString("bw")+","+preset.optString("sf")+","+preset.optString("cr"));
                    toast("Review and confirm to send. Firmware applies the change after reboot.");
                }
            }).setNegativeButton("Cancel",null).show();
        },null,true);
    }
    private void pollRepeater(String endpoint,String network,long id,String token,int count,TextView output,Consumer<JSONObject> onRadio){
        if(isDestroyed())return;
        submit(()->HubClient.request(endpoint,"/api/repeater/"+network+"/"+id,"GET",null,token),data->{
            String state=data.optString("state");
            if((state.equals("queued")||state.equals("running"))&&count<30){
                handler.postDelayed(()->pollRepeater(endpoint,network,id,token,count+1,output,onRadio),1700);
                return;
            }
            JSONObject value=data.optJSONObject("result");
            JSONObject reading=value==null?null:value.optJSONObject("radio");
            if(reading==null){
                output.setText(network+" · "+state+"\n"+repeaterText(data.opt("result")));
                return;
            }
            onRadio.accept(reading);
            String description=network+" · "+state+"\n"+value.optString("response")+"\n"+
                    reading.optString("radio_freq")+" MHz · "+reading.optString("radio_bw")+" kHz · SF"+
                    reading.optString("radio_sf")+" · CR "+reading.optString("radio_cr");
            output.setText(description);
            presetMatches(endpoint,reading,matched->{
                if(description.contentEquals(output.getText()))output.append("\n"+matched);
            });
        },()->output.setText("Could not read repeater status"),true);
    }

    private String profileKey(String field){
        return thread==null?field:field+":"+scope()+"|"+thread;
    }
    private String commandPrefix(){return prefs.getString(profileKey("command_prefix"),prefs.getString("command_prefix","!"));}
    private JSONArray localCommands(){
        try{return new JSONArray(prefs.getString(profileKey("custom_commands"),prefs.getString("custom_commands","[]")));}
        catch(org.json.JSONException invalid){return new JSONArray();}
    }
    private void commandLibrary(){
        EditText target=composer;
        String endpoint=origin();
        submit(()->HubClient.request(endpoint,"/api/bot-library","GET",null),data->{
            if(target!=null&&target!=composer)return;
            LinearLayout fields=dialogFields();
            EditText search=field("Search commands","",true);
            fields.addView(ui.searchBar(search));
            LinearLayout actions=ui.row();
            actions.addView(ui.pill("Profiles",false,this::commandProfiles),new LinearLayout.LayoutParams(0,-2,1));
            actions.addView(ui.pill("Templates",false,()->botTemplates(data)),new LinearLayout.LayoutParams(0,-2,1));
            fields.addView(actions);
            ScrollView scroll=new ScrollView(this);
            LinearLayout list=ui.column();
            scroll.addView(list);
            fields.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
            android.app.Dialog dialog=fullScreenPage("Bot command library",fields);
            Consumer<String> draw=query->{
                list.removeAllViews();
                JSONArray defaults=data.optJSONArray("commands"),local=localCommands();
                ArrayList<JSONObject> all=new ArrayList<>();
                for(JSONArray source:new JSONArray[]{defaults,local}) if(source!=null)for(int i=0;i<source.length();i++){
                    JSONObject value=source.optJSONObject(i);if(value!=null)all.add(value);
                }
                all.sort((a,b)->Boolean.compare(prefs.getBoolean("command-star:"+b.optString("command"),false),prefs.getBoolean("command-star:"+a.optString("command"),false)));
                for(JSONObject command:all){
                    String name=command.optString("command"),description=command.optString("description"),params=command.optString("parameters");
                    if(!Conversations.matches(query.toLowerCase(Locale.ROOT),name,description,params))continue;
                    String prefix=commandPrefix();
                    LinearLayout line=item(list,"bot",prefix+name+(params.isEmpty()?"":" "+params),description,"",()->{
                        if(target==null){copyText("Bot command",prefix+name+(params.isEmpty()?"":" "));toast("Command copied");}
                        else{target.setText(prefix+name+(params.isEmpty()?"":" "));target.setSelection(target.length());target.requestFocus();}
                        dialog.dismiss();
                    });
                    line.addView(ui.pill(prefs.getBoolean("command-star:"+name,false)?"★":"☆",false,()->{
                        prefs.edit().putBoolean("command-star:"+name,!prefs.getBoolean("command-star:"+name,false)).apply();
                        search.setText(search.getText());
                    }),lp(44,44));
                }
                if(list.getChildCount()==0)empty(list,"No matching commands","Try another search.");
            };
            draw.accept("");watch(search,draw);
        },null,true);
    }
    private void commandProfiles(){
        LinearLayout form=dialogFields();
        EditText prefix=field("Command prefix",commandPrefix(),true);
        EditText command=field("New custom command","",true),description=field("Description","",true);
        form.addView(prefix);form.addView(command);form.addView(description);
        new AlertDialog.Builder(this).setTitle("Command profile").setView(form).setNegativeButton("Cancel",null)
                .setNeutralButton("Transfer",(dialog,id)->new AlertDialog.Builder(this).setTitle("Transfer command profile")
                    .setItems(new String[]{"Import JSON","Export JSON"},(transfer,index)->{
                        if(index==0)importJson("commands");
                        else try{exportJson("dualmesh-commands.json",new JSONObject().put("prefix",commandPrefix())
                                .put("custom",localCommands()));}catch(org.json.JSONException ignored){}
                    }).show()).setPositiveButton("Save",(dialog,id)->{
                    String value=prefix.getText().toString().trim();
                    if(value.length()>8){toast("Use a command prefix of up to 8 characters.");return;}
                    String name=command.getText().toString().trim();
                    JSONArray list=localCommands();
                    if(!name.isEmpty()){
                        if(!name.matches("[a-zA-Z0-9_-]{1,40}")||list.length()>=100){toast("Invalid custom command or profile limit reached.");return;}
                        try{list.put(new JSONObject().put("command",name).put("description",description.getText().toString()));}
                        catch(org.json.JSONException ignored){}
                    }
                    prefs.edit().putString(profileKey("command_prefix"),value).putString(profileKey("custom_commands"),list.toString()).apply();
                }).show();
    }
    private void botTemplates(JSONObject library){
        JSONArray templates=library.optJSONArray("templates");
        ArrayList<JSONObject> records=new ArrayList<>();ArrayList<String> labels=new ArrayList<>();
        if(templates!=null)for(int i=0;i<templates.length();i++){
            JSONObject item=templates.optJSONObject(i);
            if(item!=null){records.add(item);labels.add(item.optString("id")+(item.optBoolean("available")?"":" · Needs source"));}
        }
        new AlertDialog.Builder(this).setTitle("Pi bot templates · "+radio).setItems(labels.toArray(new String[0]),(dialog,index)->{
            JSONObject item=records.get(index);
            if(!item.optBoolean("available")){toast("Configure the documented weather source on the Pi.");return;}
            String id=item.optString("id");
            LinearLayout form=dialogFields();
            EditText trigger=field("Trigger","!"+id,true),reply=field("Custom reply","",true);
            form.addView(trigger);if(id.equals("custom"))form.addView(reply);
            new AlertDialog.Builder(this).setTitle("Add disabled template").setView(form).setNegativeButton("Cancel",null)
                    .setPositiveButton("Add",(settings,which)->{
                        try{authorizedPost("/api/bot-library/"+radio,new JSONObject().put("id",id).put("trigger",trigger.getText().toString())
                                .put("reply",reply.getText().toString()),result->{toast("Added disabled. Enable it in Bots when ready.");if(tab==Tab.BOTS)show(false);});}
                        catch(org.json.JSONException ignored){}
                    }).show();
        }).setNegativeButton("Done",null).show();
    }

    private void coveragePage(){
        LinearLayout body=ui.column();
        ScrollView scroller=new ScrollView(this);scroller.addView(body);
        fullScreenPage("MeshMapper coverage",scroller);
        String endpoint=origin();
        for(String network:new String[]{"USA","Philly"}){
            section(body,network);
            TextView result=ui.label("Load coverage to query this network’s regional feed.",14,ui.muted);
            body.addView(result);
            body.addView(ui.pill("Load "+network+" coverage",false,()->withAdmin(endpoint,token->{
                result.setText("Loading coverage…");
                submit(()->HubClient.request(endpoint,"/api/meshmapper/coverage/"+network,"GET",null,token),data->{
                    if(!data.optBoolean("configured")){result.setText("No integration key configured on the Pi.");return;}
                    JSONObject summary=object(data,"coverage");
                    result.setText(summary.optString("region_name",summary.optString("region"))+"\n"+
                            value(summary,"total_squares"," coverage cells")+" · "+value(summary,"point_count"," observations")+
                            "\nObservation age: "+value(summary,"data_age_seconds"," s"));
                },()->result.setText("Coverage could not be loaded. Check the regional key and Pi connectivity."),true);
            })));
        }
    }

    private void mapDiagnostics(){
        String endpoint=origin();
        submit(()->HubClient.request(endpoint,"/api/map","GET",null), data->{
            JSONObject gps=data.optJSONObject("gps"),upload=data.optJSONObject("upload");
            long fix=gps==null?0:Math.round(gps.optDouble("timestamp",0)*1000);
            String fixStatus=fix==0?"Unavailable":HubClient.staleFix(fix,System.currentTimeMillis())?
                    "Stale · "+shortTime(fix):"Fresh · "+shortTime(fix);
            String uploadStatus=upload==null||!upload.optBoolean("supported")?
                    "MeshMapper authentication, pending, failed and successful uploads unavailable on this Pi.":
                    "Pending "+value(upload,"pending","")+" · Failed "+value(upload,"failed","")+" · Sent "+value(upload,"successful","");
            new AlertDialog.Builder(this).setTitle("Map diagnostics").setMessage("Pi HTTPS: connected\nGPS: "+fixStatus
                    +"\nBasemap preference: "+basemap+"\n\n"+uploadStatus).setPositiveButton("Done",null).show();
        },null,true);
    }

    private String basemap="Street", tileUrl="", tileAttribution="", cartoKey="";
    private void basemapChoice(){
        String[] options={"Street","Light","Dark","Terrain","Offline","Custom","CARTO"};
        new AlertDialog.Builder(this).setTitle("Basemap").setItems(options,(dialog,choice)->{
            String selected=options[choice];
            if(choice<4){setBasemap(selected);return;}
            LinearLayout fields=dialogFields();
            EditText url=field("HTTPS tile template with {z}/{x}/{y}",tileUrl,true),
                    attribution=field("Provider attribution",tileAttribution,true), key=field("Optional CARTO API key","",true);
            if(choice==5)fields.addView(url);
            if(choice==4||choice==5)fields.addView(attribution);
            if(choice==6){key.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);fields.addView(key);}
            new AlertDialog.Builder(this).setTitle(selected+" tiles").setView(fields).setNegativeButton("Cancel",null)
                    .setPositiveButton("Use",(view,id)->{
                        if(choice==6){cartoKey=key.getText().toString().trim();if(cartoKey.isEmpty()){toast("A CARTO key is required for this provider.");return;}}
                        if(choice==5){tileUrl=url.getText().toString().trim();tileAttribution=attribution.getText().toString().trim();
                            if(!tileUrl.startsWith("https://")||!tileUrl.contains("{z}")||!tileUrl.contains("{x}")||!tileUrl.contains("{y}")||tileAttribution.isEmpty()){
                                toast("A valid HTTPS tile template and attribution are required.");return;
                            }}
                        if(choice==4)tileAttribution=attribution.getText().toString().trim();
                        setBasemap(selected);
                    }).show();
        }).setNegativeButton("Cancel",null).show();
    }
    private void setBasemap(String name){
        basemap=name;
        if(!name.equals("CARTO")&&!name.equals("Custom"))prefs.edit().putString("basemap",name).apply();
        applyBasemap();
    }
    private void applyBasemap(){
        mapAction("if(typeof selectBasemap==='function')selectBasemap("+JSONObject.quote(basemap)+","
                +JSONObject.quote(tileUrl)+","+JSONObject.quote(tileAttribution)+","+JSONObject.quote(cartoKey)+")");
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
        card.setBackground(ui.shape(ui.surface,16,Color.TRANSPARENT));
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
        row.setPadding(dp(10),dp(5),dp(10),dp(5));
        row.setMinimumHeight(dp(52));
        View icon = ui.icon(glyph,ui.accent,19);
        icon.setBackground(ui.shape(ui.tint,11,Color.TRANSPARENT));
        row.addView(icon,lp(36,36));
        LinearLayout text = ui.column();
        text.setPadding(dp(11),0,0,0);
        TextView header = ui.strong(name,15);
        ui.single(header);
        TextView detail = ui.label(subtitle,12,ui.muted);
        ui.single(detail);
        text.addView(header);
        text.addView(detail,margins(-1,-2,0,3,0,0));
        row.addView(text,new LinearLayout.LayoutParams(0,-2,1));
        if (!trailing.isEmpty()) row.addView(ui.label(trailing,11,ui.muted),margins(-2,-2,8,0,0,0));
        ui.action(row,Color.TRANSPARENT,10,Color.TRANSPARENT,action);
        row.setContentDescription(name + ", " + subtitle);
        parent.addView(row);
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
