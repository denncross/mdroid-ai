package com.mdroid.ai;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Plugin system (Phase 4).
 *  A plugin is /root/plugins/<name>/plugin.json:
 *  {
 *    "name": "my-plugin",
 *    "description": "What it does",
 *    "skill": "skill-folder-name",        // optional, folder
 *                                         // inside plugin dir
 *                                         // containing SKILL.md
 *    "mcp": {"name": "my-mcp",            // optional
 *            "command": "node /root/plugins/my-plugin/server.js"},
 *    "slash": {"command": "myplugin",     // optional
 *              "prompt": "Use my plugin to: "}
 *  }
 *  Enabling copies the skill into /root/skills/<skill>/ and
 *  registers the MCP server in /root/.mcp-servers.txt.
 *  Disabling removes both (only entries it added). */
final class Plugins {

    static class Plugin {
        String dirName;
        String name;
        String description = "";
        String skill;
        String mcpName;
        String mcpCommand;
        String slashCommand;
        String slashPrompt;
        File dir;
    }

    private Plugins() { }

    static File pluginsDir(Context ctx) {
        return new File(new File(
                RootfsInstaller.rootfsDir(ctx), "root"),
                "plugins");
    }

    static List<Plugin> scan(Context ctx) {
        List<Plugin> out = new ArrayList<>();
        File[] dirs = pluginsDir(ctx).listFiles();
        if (dirs == null) return out;
        java.util.Arrays.sort(dirs, (a, b) ->
                a.getName().compareTo(b.getName()));
        for (File d : dirs) {
            if (!d.isDirectory()) continue;
            File manifest = new File(d, "plugin.json");
            if (!manifest.isFile()) continue;
            try {
                String text = new String(
                        java.nio.file.Files.readAllBytes(
                                manifest.toPath()),
                        StandardCharsets.UTF_8);
                JSONObject o = new JSONObject(text);
                Plugin p = new Plugin();
                p.dir = d;
                p.dirName = d.getName();
                p.name = o.optString("name", d.getName());
                p.description = o.optString("description", "");
                p.skill = o.optString("skill", "");
                JSONObject mcp = o.optJSONObject("mcp");
                if (mcp != null) {
                    p.mcpName = mcp.optString("name", "");
                    p.mcpCommand = mcp.optString("command", "");
                }
                JSONObject slash = o.optJSONObject("slash");
                if (slash != null) {
                    p.slashCommand =
                            slash.optString("command", "");
                    p.slashPrompt =
                            slash.optString("prompt", "");
                }
                out.add(p);
            } catch (Exception e) {
                LogBuffer.log("plugin", d.getName()
                        + ": bad plugin.json: " + e.getMessage());
            }
        }
        return out;
    }

    static boolean isEnabled(Context ctx, Plugin p) {
        return ctx.getSharedPreferences("ai_agent",
                Context.MODE_PRIVATE)
                .getStringSet("enabled_plugins",
                        new java.util.HashSet<>())
                .contains(p.name);
    }

    /** A plugin.json is untrusted input (it can arrive inside a
     *  shared setup zip). Skill/MCP names must be single safe
     *  tokens: "../../output" as a skill name would copy over,
     *  and on disable DELETE, files outside /root/skills, and a
     *  newline in an MCP name/command would inject extra server
     *  lines into .mcp-servers.txt. */
    private static boolean safeName(String name) {
        return name != null
                && name.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,63}")
                && !name.contains("..");
    }

    private static final String OWNER_MARKER =
            ".code-plugin-owner";

    private static boolean ownedBy(File skillDir, Plugin p) {
        try {
            File marker = new File(skillDir, OWNER_MARKER);
            return marker.isFile()
                    && p.name.equals(new String(
                            java.nio.file.Files.readAllBytes(
                                    marker.toPath()),
                            StandardCharsets.UTF_8).trim());
        } catch (Exception e) {
            return false;
        }
    }

    static String enable(Context ctx, Plugin p) throws Exception {
        StringBuilder done = new StringBuilder();
        File root = new File(RootfsInstaller.rootfsDir(ctx),
                "root");
        if (p.skill != null && !p.skill.isEmpty()) {
            File src = new File(p.dir, p.skill);
            if (!safeName(p.skill)) {
                done.append("skill name not allowed, "
                        + "skipped. ");
            } else if (new File(src, "SKILL.md").isFile()) {
                File dest = new File(new File(root, "skills"),
                        p.skill);
                if (dest.exists() && !ownedBy(dest, p)) {
                    // Never overwrite a skill the user already
                    // had; disable would then delete theirs.
                    done.append("skill ").append(p.skill)
                            .append(" already exists, left "
                                    + "as-is. ");
                } else {
                    copyTree(src, dest);
                    java.nio.file.Files.write(
                            new File(dest, OWNER_MARKER)
                                    .toPath(),
                            p.name.getBytes(
                                    StandardCharsets.UTF_8));
                    done.append("skill ").append(p.skill)
                            .append(" installed. ");
                }
            } else {
                done.append("skill folder missing SKILL.md, "
                        + "skipped. ");
            }
        }
        if (p.mcpName != null && !p.mcpName.isEmpty()
                && p.mcpCommand != null
                && !p.mcpCommand.isEmpty()
                && (!safeName(p.mcpName)
                        || p.mcpCommand.contains("\n")
                        || p.mcpCommand.contains("\r"))) {
            done.append("MCP name/command not allowed, "
                    + "skipped. ");
        } else if (p.mcpName != null && !p.mcpName.isEmpty()
                && p.mcpCommand != null
                && !p.mcpCommand.isEmpty()) {
            File cfg = new File(root, ".mcp-servers.txt");
            String existing = cfg.isFile()
                    ? new String(java.nio.file.Files
                            .readAllBytes(cfg.toPath()),
                            StandardCharsets.UTF_8) : "";
            boolean alreadyThere = false;
            for (String line : existing.split("\n")) {
                if (line.trim().startsWith(
                        p.mcpName + " =")) {
                    alreadyThere = true;
                }
            }
            if (!alreadyThere) {
                String updated = existing
                        + (existing.isEmpty()
                                || existing.endsWith("\n")
                                ? "" : "\n")
                        + p.mcpName + " = " + p.mcpCommand
                        + "\n";
                java.nio.file.Files.write(cfg.toPath(),
                        updated.getBytes(StandardCharsets.UTF_8));
                ctx.getSharedPreferences("ai_agent",
                        Context.MODE_PRIVATE).edit()
                        .putBoolean("plugin_added_mcp_"
                                + p.name, true).apply();
            }
            ctx.getSharedPreferences("ai_agent",
                    Context.MODE_PRIVATE).edit()
                    .putBoolean("mcp_enabled", true).apply();
            done.append("MCP ").append(p.mcpName)
                    .append(" registered. ");
        }
        SharedPreferences prefs = ctx.getSharedPreferences(
                "ai_agent", Context.MODE_PRIVATE);
        java.util.Set<String> enabled =
                new java.util.HashSet<>(prefs.getStringSet(
                        "enabled_plugins",
                        new java.util.HashSet<>()));
        enabled.add(p.name);
        prefs.edit().putStringSet("enabled_plugins", enabled)
                .apply();
        if (done.length() == 0) {
            done.append("enabled (no skill/MCP parts).");
        }
        return done.toString().trim();
    }

    static String disable(Context ctx, Plugin p)
            throws Exception {
        File root = new File(RootfsInstaller.rootfsDir(ctx),
                "root");
        if (p.skill != null && safeName(p.skill)) {
            File dest = new File(new File(root, "skills"),
                    p.skill);
            if (dest.exists() && ownedBy(dest, p)) {
                RootfsInstaller.deleteRecursively(dest);
            }
        }
        SharedPreferences prefs0 = ctx.getSharedPreferences(
                "ai_agent", Context.MODE_PRIVATE);
        boolean weAddedMcp = prefs0.getBoolean(
                "plugin_added_mcp_" + p.name, false);
        if (weAddedMcp && p.mcpName != null
                && safeName(p.mcpName)) {
            File cfg = new File(root, ".mcp-servers.txt");
            if (cfg.isFile()) {
                String existing = new String(
                        java.nio.file.Files.readAllBytes(
                                cfg.toPath()),
                        StandardCharsets.UTF_8);
                StringBuilder kept = new StringBuilder();
                for (String line : existing.split("\n")) {
                    if (line.trim().startsWith(
                            p.mcpName + " = ")) {
                        continue;
                    }
                    kept.append(line).append('\n');
                }
                java.nio.file.Files.write(cfg.toPath(),
                        kept.toString().getBytes(
                                StandardCharsets.UTF_8));
            }
            prefs0.edit().remove("plugin_added_mcp_" + p.name)
                    .apply();
        }
        SharedPreferences prefs = ctx.getSharedPreferences(
                "ai_agent", Context.MODE_PRIVATE);
        java.util.Set<String> enabled =
                new java.util.HashSet<>(prefs.getStringSet(
                        "enabled_plugins",
                        new java.util.HashSet<>()));
        enabled.remove(p.name);
        prefs.edit().putStringSet("enabled_plugins", enabled)
                .apply();
        return "disabled (only the skill/MCP this plugin "
                + "itself installed were removed).";
    }

    private static void copyTree(File src, File dest)
            throws Exception {
        if (java.nio.file.Files.isSymbolicLink(
                src.toPath())) {
            return;
        }
        if (src.isDirectory()) {
            dest.mkdirs();
            File[] kids = src.listFiles();
            if (kids != null) {
                for (File k : kids) {
                    copyTree(k, new File(dest, k.getName()));
                }
            }
        } else {
            File parent = dest.getParentFile();
            if (parent != null) parent.mkdirs();
            try (FileInputStream in = new FileInputStream(src);
                 FileOutputStream out =
                         new FileOutputStream(dest)) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                }
            }
            dest.setExecutable(src.canExecute(), false);
        }
    }
}
