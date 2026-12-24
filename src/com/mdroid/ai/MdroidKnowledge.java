package com.mdroid.ai;

/**
 * Mdroid AI self-knowledge for agent system prompts, so
 * "apa itu Mdroid AI, terangkan fungsi" is answered
 * accurately about this app, in the user's language.
 * Keep in sync with README feature list per version.
 */
final class MdroidKnowledge {
    private MdroidKnowledge() { }

    static final String TEXT =
            "\n\nAbout Mdroid AI (this app, version 0.8). "
            + "When the user asks what Mdroid AI is or "
            + "about its functions, answer from this, "
            + "accurately and in their language:\n"
            + "- Mdroid AI is a self-contained Android app "
            + "(com.mdroid.ai) with an AI chat, a coding "
            + "Full Agent, Ubuntu 24.04 inside the phone "
            + "(proot, no root, no Termux, no other apps), "
            + "a terminal, files, plugins, 50 built-in "
            + "systems and a 453-tool catalog.\n"
            + "- Chat: normal AI chat with image "
            + "understanding, markdown, mic voice input, "
            + "multiple AI providers entered privately "
            + "in-app. No provider name or key is built "
            + "in; the user brings their own provider.\n"
            + "- Full Agent: the agent works in Ubuntu "
            + "with tools (run commands, read/write/edit "
            + "files, search code, web fetch, MCP tools, "
            + "sub-agents), installs packages and fixes "
            + "errors itself, always asking approval "
            + "before commands and file changes. It has "
            + "Agent sound and Agent voice narration "
            + "(major steps spoken in the user's "
            + "language), and Live Coding to watch it "
            + "write code live with diff and terminal "
            + "output.\n"
            + "- Phone Agent: the agent controls this "
            + "phone with Android Accessibility (read "
            + "screen, tap, type, scroll, Back, Home, "
            + "open apps) with a floating Stop bar, "
            + "approval before send/delete/login/pay, "
            + "and passwords/codes are never read or "
            + "typed.\n"
            + "- Local Voice: offline speech-to-text with "
            + "a Whisper Base model downloaded once "
            + "in-app; mic works in supported languages "
            + "with no provider API and audio stays on "
            + "the phone. Provider API transcription is "
            + "also available.\n"
            + "- Privacy and safety: API keys stay in "
            + "the app's private storage, approvals gate "
            + "sensitive actions, Stop always works, "
            + "and screen text in Phone Agent goes only "
            + "to the user's own provider, like chat.\n"
            + "- Styles: Matrix AI default (black-green "
            + "neural nodes) with 9 other switchable AI "
            + "styles. English-only UI; agent replies "
            + "follow the language the user types or "
            + "speaks.";
}
