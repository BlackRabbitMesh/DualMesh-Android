package com.dualmesh.hub;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

final class Conversations {
    final Map<String, Thread> threads = new LinkedHashMap<>();
    final JSONArray contacts;
    private final Map<String,String> names=new LinkedHashMap<>();
    private final java.util.Set<String> activeChannels=new java.util.HashSet<>();
    final List<JSONObject> incoming, outgoing;

    Conversations(JSONArray contacts, List<JSONObject> incoming, List<JSONObject> outgoing,
                  List<JSONObject> unread) throws JSONException {
        this(contacts,incoming,outgoing,unread,null);
    }

    Conversations(JSONArray contacts,List<JSONObject> incoming,List<JSONObject> outgoing,
                  List<JSONObject> unread,JSONArray channels) throws JSONException {
        this.contacts = contacts;
        this.incoming = incoming;
        this.outgoing = outgoing;
        if(channels==null || channels.length()==0) {
            for(int i=0;i<8;i++){activeChannels.add(Integer.toString(i));thread("channel:"+i);}
        } else {
            for(int i=0;i<channels.length();i++){
                JSONObject slot=channels.optJSONObject(i);
                if(slot==null||slot.optString("name").isEmpty())continue;
                String address=address(slot.optString("slot"),slot.optInt("generation"));
                names.put(address,slot.optString("name"));
                activeChannels.add(address);
            }
        }
        for(String slot:names.keySet())thread("channel:"+slot);
        if(names.isEmpty() && activeChannels.contains("0"))thread("channel:0");
        for (JSONObject event : incoming) {
            JSONObject payload = new JSONObject(event.getString("payload"));
            String key = key(event, payload, contacts);
            if (key != null) {
                rememberName(key,payload);
                Thread conversation = thread(key);
                String body = payload.optString("text");
                String sender = conversation.channel ? "" : conversation.title;
                int separator = body.indexOf(": ");
                if (conversation.channel && separator > 0 && separator <= 32 && !body.substring(0,separator).contains("\n")) {
                    sender = body.substring(0,separator);
                    body = body.substring(separator+2);
                }
                conversation.messages.add(new Message(event.optLong("id"), time(event), body, "", false,sender,""));
            }
        }
        for (JSONObject event : outgoing) {
            String direction=event.getString("kind"),target=event.getString("target");
            String key = direction + ":" + (direction.equals("channel")?address(target,event.optInt("channel_generation")):target);
            rememberName(key,event);
            thread(key).messages.add(new Message(event.optLong("id"), Math.round(event.optDouble("created", 0) * 1000),
                    event.optString("body"), event.optString("status"), true,"",
                    event.isNull("bot_trigger") ? "" : event.optString("bot_trigger")));
        }
        for (JSONObject event : unread) {
            JSONObject payload=new JSONObject(event.getString("payload"));
            String key = key(event,payload, contacts);
            if(key!=null)rememberName(key,payload);
            if (key != null) thread(key).unread.add(event);
        }
        for (Thread thread : threads.values()) thread.messages.sort(Comparator
                .comparingLong((Message message) -> message.time).thenComparingLong(message -> message.id));
    }

    Thread thread(String key) {
        return threads.computeIfAbsent(key, value -> {
            boolean channel = value.startsWith("channel:");
            String address = value.substring(value.indexOf(':') + 1);
            String title = channel ? names.getOrDefault(address,channelName(slot(address))) : shortKey(address);
            if(channel&&!activeChannels.contains(address))title+=" · Archived";
            for (int i = 0; !channel && i < contacts.length(); i++) {
                JSONObject contact = contacts.optJSONObject(i);
                if (contact != null && address.equals(contact.optString("key"))) title = contactName(contact);
            }
            return new Thread(channel, address, title);
        });
    }

    boolean configured(String address){return names.containsKey(address)&&activeChannels.contains(address);}
    boolean canSend(String address){return activeChannels.contains(address);}
    boolean isRoom(String key){
        for(int i=0;i<contacts.length();i++){
            JSONObject contact=contacts.optJSONObject(i);
            if(contact!=null&&key.equals(contact.optString("key")))return contact.optInt("type")==3;
        }
        return false;
    }
    private void rememberName(String key,JSONObject payload){
        if(key.startsWith("channel:")&&!payload.isNull("channel_name"))
            names.putIfAbsent(key.substring(8),payload.optString("channel_name"));
    }
    static String address(String slot,int generation){return generation==0?slot:slot+"@"+generation;}
    static String slot(String address){return address.split("@",2)[0];}
    static int generation(String address){return address.contains("@")?Integer.parseInt(address.split("@",2)[1]):0;}

    static String contactName(JSONObject contact) {
        String alias = contact.optString("alias");
        String name = contact.optString("name");
        return !alias.isEmpty() ? alias : !name.isEmpty() ? name : shortKey(contact.optString("key"));
    }

    static String channelName(String channel) { return channel.equals("0") ? "Public" : "Channel " + channel; }
    static String shortKey(String key) { return key.substring(0, Math.min(12, key.length())); }

    static String resolveKey(JSONArray contacts, String prefix) {
        if (prefix.isEmpty() || prefix.length() == 64) return prefix;
        String match = null;
        for (int i = 0; i < contacts.length(); i++) {
            JSONObject contact = contacts.optJSONObject(i);
            if (contact == null) continue;
            String key = contact.optString("key");
            if (key.startsWith(prefix)) {
                if (match != null) return prefix;
                match = key;
            }
        }
        return match == null ? prefix : match;
    }

    static boolean matches(String query, String... words) {
        for (String word : words) if (word.toLowerCase(Locale.ROOT).contains(query)) return true;
        return false;
    }

    private static String key(JSONObject event, JSONObject payload, JSONArray contacts) {
        if (event.optString("event_type").startsWith("channel")) {
            String index = payload.optString("channel_idx");
            return index.matches("[0-7]") ? "channel:" + address(index,payload.optInt("channel_generation")) : null;
        }
        String key = resolveKey(contacts, payload.optString("public_key", payload.optString("pubkey_prefix")));
        return key.isEmpty() ? null : "direct:" + key;
    }

    private static long time(JSONObject event) {
        try { return Instant.parse(event.optString("timestamp")).toEpochMilli(); }
        catch (DateTimeParseException error) { return 0; }
    }

    static final class Thread {
        final boolean channel;
        final String address, title;
        final List<Message> messages = new ArrayList<>();
        final List<JSONObject> unread = new ArrayList<>();

        Thread(boolean channel, String address, String title) {
            this.channel = channel;
            this.address = address;
            this.title = title;
        }

        String key() { return (channel ? "channel:" : "direct:") + address; }
        Message latest() { return messages.isEmpty() ? null : messages.get(messages.size() - 1); }
    }

    static final class Message {
        final long id, time;
        final String body, status, sender, bot;
        final boolean outgoing;

        Message(long id, long time, String body, String status, boolean outgoing,String sender,String bot) {
            this.id = id;
            this.time = time;
            this.body = body;
            this.status = status;
            this.outgoing = outgoing;
            this.sender = sender;
            this.bot = bot;
        }

        String icon() {
            switch (status) {
                case "acknowledged": return "double";
                case "submitted": return "check";
                case "queued": case "sending": case "awaiting ACK": return "clock";
                default: return "warning";
            }
        }
    }
}
