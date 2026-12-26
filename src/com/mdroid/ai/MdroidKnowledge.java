package com.mdroid.ai;

import android.content.Context;
import android.content.pm.PackageInfo;

/**
 * Mdroid AI self-knowledge for agent system prompts, so
 * questions about what Mdroid AI is and what it does are
 * answered accurately about this app, in the user's
 * language. The version is read from the installed APK
 * at runtime, never hardcoded, so it can never go stale
 * after an update. Keep the feature list in sync with
 * the README.
 */
final class MdroidKnowledge {
    private MdroidKnowledge() { }

    /** Pure formatting, host-testable. */
    static String formatVersion(String versionName,
            long versionCode) {
        String name = versionName == null
                || versionName.trim().isEmpty()
                ? "unknown" : versionName.trim();
        return versionCode > 0
                ? "version " + name + " (code "
                        + versionCode + ")"
                : "version " + name;
    }

    static String installedVersion(Context ctx) {
        try {
            PackageInfo info = ctx.getPackageManager()
                    .getPackageInfo(ctx.getPackageName(), 0);
            long code = android.os.Build.VERSION.SDK_INT
                    >= 28 ? info.getLongVersionCode()
                    : info.versionCode;
            return formatVersion(info.versionName, code);
        } catch (Exception e) {
            return formatVersion(null, 0);
        }
    }

    static String text(Context ctx) {
        return "\n\nAbout Mdroid AI (this app, "
            + installedVersion(ctx) + "). "
            + "When the user asks what Mdroid AI is or "
            + "about its functions or version, answer "
            + "from this, accurately and in their "
            + "language. The version above is the real "
            + "installed version; never guess another:\n"
            + "- Mdroid AI is a self-contained, open "
            + "source (MIT License) Android app "
            + "(com.mdroid.ai) with one unified AI chat "
            + "and agent, Ubuntu 24.04 inside the phone "
            + "(proot, no root, no Termux, no other apps), "
            + "a terminal, files, plugins, 50 built-in "
            + "systems and a 453-tool catalog.\n"
            + "- Unified chat: light questions are "
            + "answered plainly with a small request; "
            + "tool tasks run the agent in the same chat "
            + "with tool and Approval cards. Image "
            + "understanding, markdown, mic voice input, "
            + "MODEL bar, Sound/Voice toggles, Live "
            + "Coding and a Thinking level button are in "
            + "the chat. Multiple AI providers are "
            + "entered privately in-app; no provider "
            + "name or key is built in.\n"
            + "- Agent work: the agent works in Ubuntu "
            + "with tools (run commands, read/write/edit "
            + "files, search code, web fetch, MCP tools, "
            + "sub-agents), installs packages and fixes "
            + "errors itself, always asking approval "
            + "before commands and file changes. It has "
            + "Agent sound and Agent voice narration "
            + "(major steps spoken in the user's "
            + "language), and Live Coding to watch it "
            + "write code live with diff and terminal "
            + "output; the saved Live Coding session can "
            + "be cleared with its Clear button without "
            + "deleting any real file.\n"
            + "- Phone Agent: the agent controls this "
            + "phone with Android Accessibility (read "
            + "screen, tap, type, scroll, Back, Home, "
            + "open apps) with a floating Stop bar, "
            + "approval before send/delete/login/pay, "
            + "and passwords/codes are never read or "
            + "typed.\n"
            + "- Voice input: three modes in Settings, "
            + "Speech-to-Text: Phone speech (the phone "
            + "speech recognition, fast and accurate), "
            + "Local model (offline Whisper Base "
            + "downloaded once in-app, audio stays on "
            + "the phone) and Provider API. The language "
            + "picker offers Auto, English and More "
            + "languages.\n"
            + "- Settings: one Settings only, grouped "
            + "AI, Agent, Ubuntu, Data and App. Agent "
            + "mode (Auto, Manual, Plan) is in Settings, "
            + "Agent, Agent Control.\n"
            + "- Privacy and safety: API keys stay in "
            + "the app's private storage, approvals gate "
            + "sensitive actions, Stop always works, "
            + "and screen text in Phone Agent goes only "
            + "to the user's own provider, like chat.\n"
            + "- Styles: Matrix AI default (black-green "
            + "neural nodes, animated header logo that "
            + "pulses while the agent works) with 9 other "
            + "switchable AI styles. English-only UI; "
            + "agent replies follow the language the "
            + "user types or speaks.";
    }
}
