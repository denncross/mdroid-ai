package com.mdroid.ai;

import android.content.Context;
import android.content.SharedPreferences;

/** One-time preference migrations for v14.0.
 *  Agent tabs merged: old 0=Ubuntu, 1=Coder, 2=General became
 *  0=Agent (Ubuntu+Coder), 1=General. Custom instructions and
 *  avatar faces are remapped once (flag-guarded, so restoring an
 *  old backup re-runs it). Token prices moved per-1M -> per-100K. */
final class AgentPrefs {

    private AgentPrefs() { }

    static void migrate(Context ctx) {
        SharedPreferences p = ctx.getSharedPreferences(
                "ai_agent", Context.MODE_PRIVATE);
        if (!p.getBoolean("agent_schema_v2", false)) {
            String ubuntu = p.getString("custom_prompt_0", "");
            String coder = p.getString("custom_prompt_1", "");
            String general = p.getString("custom_prompt_2", "");
            String merged = ubuntu == null ? "" : ubuntu.trim();
            String c = coder == null ? "" : coder.trim();
            if (!c.isEmpty() && !c.equals(merged)) {
                merged = merged.isEmpty() ? c
                        : merged + "\n\n" + c;
            }
            SharedPreferences.Editor e = p.edit()
                    .putString("custom_prompt_0", merged)
                    .putString("custom_prompt_1",
                            general == null ? "" : general)
                    .putBoolean("agent_schema_v2", true);
            // Avatar: Agent keeps Ubuntu's face (or Coder's if
            // Ubuntu was never customised); General takes old
            // index 2's face.
            if (!p.contains("avatar_face_0")
                    && p.contains("avatar_face_1")) {
                e.putString("avatar_face_0",
                        p.getString("avatar_face_1", "M"));
            }
            if (p.contains("avatar_face_2")) {
                e.putString("avatar_face_1",
                        p.getString("avatar_face_2", "G"));
            } else {
                e.remove("avatar_face_1");
            }
            e.apply();
        }
        if (!p.getBoolean("retry_default_v145", false)) {
            // v14.5: provider-busy auto-retry default raised
            // 3 -> 5 attempts. Only the old default (or unset)
            // is bumped; a value the user chose themselves
            // (anything other than 3) is kept as their max.
            SharedPreferences.Editor e = p.edit()
                    .putBoolean("retry_default_v145", true);
            if (!p.contains("retry_count")
                    || p.getInt("retry_count", 3) == 3) {
                e.putInt("retry_count", 5);
            }
            e.apply();
        }
        if (!p.getBoolean("price_per_100k_migrated", false)) {
            float in = p.contains("price_input_per_100k")
                    ? p.getFloat("price_input_per_100k", 0f)
                    : p.getFloat("price_input_per_1m", 0f) / 10f;
            float out = p.contains("price_output_per_100k")
                    ? p.getFloat("price_output_per_100k", 0f)
                    : p.getFloat("price_output_per_1m", 0f) / 10f;
            p.edit()
                    .putFloat("price_input_per_100k", in)
                    .putFloat("price_output_per_100k", out)
                    .putBoolean("price_per_100k_migrated", true)
                    .apply();
        }
    }

    /** Map a stored chat agentIndex to the v14 schema.
     *  Files without agentSchema are pre-v14 (0/1 -> Agent,
     *  2 -> General); schema 2 files already use 0/1. */
    static int mapChatAgentIndex(org.json.JSONObject state) {
        int raw = state == null ? 0
                : state.optInt("agentIndex", 0);
        if (state != null
                && state.optInt("agentSchema", 1) >= 2) {
            return Math.max(0, Math.min(1, raw));
        }
        return raw >= 2 ? 1 : 0;
    }
}
