package com.xiaoman.ledger.ai;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;

/** Durable local conversation state. API credentials and raw payment notifications are never stored here. */
public final class AgentSessionStore {
    private static final String PREFS = "xiaoman_agent_session";
    private static final String KEY_MESSAGES = "messages";
    private static final String KEY_STATUS = "task_status";
    private static final int MAX_MESSAGES = 20;
    private final SharedPreferences prefs;

    public AgentSessionStore(Context context) {
        prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public synchronized JSONArray load() throws Exception {
        return new JSONArray(prefs.getString(KEY_MESSAGES, "[]"));
    }

    public synchronized void appendPair(String user, String assistant) throws Exception {
        JSONArray messages = load();
        messages.put(new org.json.JSONObject().put("role", "user").put("content", user));
        messages.put(new org.json.JSONObject().put("role", "assistant").put("content", assistant));
        while (messages.length() > MAX_MESSAGES) {
            messages.remove(0);
            if (messages.length() > 0) messages.remove(0);
        }
        prefs.edit().putString(KEY_MESSAGES, messages.toString()).apply();
    }

    public synchronized void setTaskStatus(String status) {
        prefs.edit().putString(KEY_STATUS, status == null ? "idle" : status).apply();
    }

    public synchronized String getTaskStatus() {
        return prefs.getString(KEY_STATUS, "idle");
    }

    public synchronized void clear() {
        prefs.edit().remove(KEY_MESSAGES).putString(KEY_STATUS, "idle").apply();
    }
}
