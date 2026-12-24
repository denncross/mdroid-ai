package com.mdroid.ai;

import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Multiple AI provider profiles. The active profile is mirrored
 *  into the classic base_url/model/api_key prefs so all existing
 *  code keeps working unchanged. */
final class Providers {
    private Providers() { }

    static List<JSONObject> load(SharedPreferences p) {
        List<JSONObject> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(
                    p.getString("providers", "[]"));
            for (int i = 0; i < arr.length(); i++) {
                out.add(arr.getJSONObject(i));
            }
        } catch (Exception ignored) { }
        if (out.isEmpty()) {
            // Migrate the existing single provider as profile 1.
            try {
                JSONObject first = new JSONObject();
                first.put("name", "Provider 1");
                first.put("base_url", p.getString("base_url",
                        ""));
                first.put("model", p.getString("model",
                        ""));
                first.put("api_key", p.getString("api_key", ""));
                first.put("stt_model", p.getString("stt_model",
                        ""));
                first.put("stt_endpoint", p.getString(
                        "stt_endpoint", "/audio/transcriptions"));
                first.put("thinking_enabled", p.getBoolean(
                        "thinking_enabled", false));
                first.put("thinking_level", p.getString(
                        "thinking_level", "medium"));
                first.put("thinking_style", p.getString(
                        "thinking_style", ""));
                first.put("thinking_style_for", p.getString(
                        "thinking_style_for", ""));
                first.put("temperature", (double) p.getFloat(
                        "temperature", -1f));
                out.add(first);
                save(p, out, 0);
            } catch (Exception ignored) { }
        }
        return out;
    }

    static int activeIndex(SharedPreferences p, int size) {
        int i = p.getInt("active_provider", 0);
        return i < 0 || i >= size ? 0 : i;
    }

    static void save(SharedPreferences p, List<JSONObject> list,
                     int active) {
        JSONArray arr = new JSONArray();
        for (JSONObject o : list) arr.put(o);
        p.edit().putString("providers", arr.toString())
                .putInt("active_provider", active).apply();
    }

    /** Make profile i active: mirror into classic prefs. */
    static void activate(SharedPreferences p,
                         List<JSONObject> list, int i) {
        JSONObject o = list.get(i);
        p.edit()
                .putString("base_url",
                        o.optString("base_url", ""))
                .putString("model", o.optString("model", ""))
                .putString("api_key",
                        o.optString("api_key", ""))
                .putString("stt_model",
                        o.optString("stt_model", ""))
                .putString("stt_endpoint", o.optString(
                        "stt_endpoint", "/audio/transcriptions"))
                .putBoolean("thinking_enabled", o.optBoolean(
                        "thinking_enabled", false))
                .putString("thinking_level", o.optString(
                        "thinking_level", "medium"))
                .putString("thinking_style", o.optString(
                        "thinking_style", ""))
                .putString("thinking_style_for", o.optString(
                        "thinking_style_for", ""))
                .putFloat("temperature", (float) o.optDouble(
                        "temperature", -1))
                .putInt("active_provider", i)
                .apply();
        save(p, list, i);
    }

    /** Copy classic prefs back into the active profile. */
    static void syncActive(SharedPreferences p) {
        List<JSONObject> list = load(p);
        int i = activeIndex(p, list.size());
        try {
            JSONObject o = list.get(i);
            o.put("base_url", p.getString("base_url", ""));
            o.put("model", p.getString("model", ""));
            o.put("api_key", p.getString("api_key", ""));
            o.put("stt_model", p.getString("stt_model",
                    ""));
            o.put("stt_endpoint", p.getString("stt_endpoint",
                    "/audio/transcriptions"));
            o.put("thinking_enabled", p.getBoolean(
                    "thinking_enabled", false));
            o.put("thinking_level", p.getString(
                    "thinking_level", "medium"));
            o.put("thinking_style", p.getString(
                    "thinking_style", ""));
            o.put("thinking_style_for", p.getString(
                    "thinking_style_for", ""));
            o.put("temperature", (double) p.getFloat(
                    "temperature", -1f));
            save(p, list, i);
        } catch (Exception ignored) { }
    }

    static String activeName(SharedPreferences p) {
        List<JSONObject> list = load(p);
        if (list.isEmpty()) return "";
        return list.get(activeIndex(p, list.size()))
                .optString("name", "");
    }
}
