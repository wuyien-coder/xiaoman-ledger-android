package com.xiaoman.ledger.ai;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.UUID;

/** Explicit, user-controlled long-term preferences stored only on this device. */
public final class AgentMemoryStore {
    private static final String PREFS = "xiaoman_agent_memory";
    private static final String KEY_ITEMS = "items";
    private static final int MAX_ITEMS = 50;
    private final SharedPreferences prefs;

    public AgentMemoryStore(Context context) {
        prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public synchronized String remember(String text) throws Exception {
        String value = clean(text);
        if (value.length() < 2 || value.length() > 240) {
            throw new IllegalArgumentException("记忆内容需为 2 至 240 个字符");
        }
        JSONArray items = read();
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.getJSONObject(i);
            if (value.equals(item.optString("text"))) return item.getString("id");
        }
        String id = UUID.randomUUID().toString().substring(0, 8);
        JSONObject item = new JSONObject().put("id", id).put("text", value)
                .put("created_at", System.currentTimeMillis());
        items.put(item);
        while (items.length() > MAX_ITEMS) items.remove(0);
        write(items);
        return id;
    }

    public synchronized JSONArray list() throws Exception { return read(); }

    public synchronized boolean forget(String id) throws Exception {
        JSONArray old = read();
        JSONArray next = new JSONArray();
        boolean removed = false;
        for (int i = 0; i < old.length(); i++) {
            JSONObject item = old.getJSONObject(i);
            if (id.equals(item.optString("id"))) removed = true;
            else next.put(item);
        }
        if (removed) write(next);
        return removed;
    }

    public synchronized void clear() { prefs.edit().remove(KEY_ITEMS).apply(); }

    public synchronized String promptContext() throws Exception {
        JSONArray items = read();
        if (items.length() == 0) return "用户尚未保存长期偏好记忆。";
        StringBuilder out = new StringBuilder("用户明确保存的长期偏好（仅用于个性化建议，不可当作账单事实）：\n");
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.getJSONObject(i);
            out.append("- ").append(item.optString("text")).append("\n");
        }
        return out.toString();
    }

    private JSONArray read() throws Exception {
        String raw = prefs.getString(KEY_ITEMS, "[]");
        return new JSONArray(raw == null ? "[]" : raw);
    }

    private void write(JSONArray items) {
        prefs.edit().putString(KEY_ITEMS, items.toString()).apply();
    }

    private String clean(String value) {
        return value == null ? "" : value.trim().replaceAll("[\\r\\n\\t]+", " ");
    }
}
