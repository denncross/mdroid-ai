# Mdroid AI

![Mdroid AI logo](logo.png)

**A self-contained AI agent for Android.** Neural AI chat, a coding
agent, a Phone Agent that can control your phone with your approval,
an Ubuntu 24.04 terminal, offline voice transcription, a native
plugin harness, 50 built-in systems and a 453-tool catalog — all in
one APK.

No Termux. No other apps. No root. The only things that come from
outside are your own AI provider account (base URL, model and API
key, entered privately inside the app) and an internet connection.

> **Pre-release.** v0.19 is early software built and tested on a
> real phone, but expect rough edges. Read the honest limits below
> before installing.

- Package: `com.mdroid.ai`
- Latest version: **0.19** (versionCode 20)
- Android: 7.0+ (minSdk 24), arm64 recommended
- UI language: English. Agent replies strictly follow the
  language of your latest message.

## Screenshots

| Welcome | Build | Menu | Settings |
| --- | --- | --- | --- |
| ![Welcome](docs/screenshots/welcome.jpg) | ![What shall we build today](docs/screenshots/build.jpg) | ![Menu](docs/screenshots/menu.jpg) | ![Settings](docs/screenshots/settings.jpg) |

## Highlights

### Agent opens Local Web (v0.19)
- The chat agent has a real `open_local_web` tool: ask
  "open now speedtest.html using local web" and it opens
  the Local Web screen itself at the exact page,
  auto-starting the server if needed — no approval, no
  telling you to tap anything. Localhost only; external
  URLs are refused. Answers that mention a localhost URL
  also get a tappable **Open Local Web** button.

### Chat and styles
- Clean chat main screen: welcome with starter rows, small composer
  at the bottom, mic beside the node-arrow send button, bottom
  navigation Chat / Code / Terminal / Plugin. Everything else lives
  in sub-menus — no clutter on the main screen.
- **Matrix AI** style by default (black background, neon-green
  neural nodes, animated header logo that pulses gently when idle
  and faster with light travelling the connecting lines while the
  agent works). Nine more styles — Orb, Aurora, Galaxy, Pulse,
  Crystal, Solar, Pearl, Void, Holo — switchable in
  Settings → Appearance, each with its own send-button shape.
- Own modern line icons everywhere. No emoji icons, no pill chips,
  no chevron rows, no grey dialogs.
- Multiple AI providers: add your own OpenAI-compatible base URL,
  model and API key in-app. Nothing is pre-filled and no provider
  is bundled or endorsed. Vision attachments, markdown rendering,
  multiple chats, backup/restore.
- **Unified chat:** one chat for questions and agent work.
  Light questions get a small plain request; tool tasks show
  tool and Approval cards in the same chat. A slim MODEL bar
  under Sound / Voice / Live Coding shows the current model;
  tap it for a Choose model panel with search and Fetch
  models. Switching syncs chat, Phone Agent and Settings.
  The composer has a Thinking level button; Agent mode lives
  in Settings, Agent, Agent Control.
- **One grouped Settings:** five groups (AI, Agent, Ubuntu,
  Data, App) on one screen. No second settings panel.
- **Neon Outline + motion (v0.15, bubbles v0.16):** dark buttons
  and chat bubbles with a
  bright accent outline and glow everywhere, selected
  choices filled dark accent with a check, labels on one
  line. Screens slide and fade in with rows staggered,
  bottom panels rise, dialogs zoom, buttons dip when
  pressed. Systems has category tabs (Core, Power, More,
  Pro, Repair) with search and compact outline rows.
- **Chat meta (v0.17):** long answers sit in a
  fixed-height box that scrolls inside, with Expand for
  the full text. Replies stream with a live output
  token counter and tok/s in the thinking row; under
  each answer: time, duration, input/output tokens
  and tok/s on one short line (provider usage when
  sent, otherwise labelled estimate). Timestamps under bubbles with a
  date divider when the day changes, saved in chat
  history. Long-press any bubble or card for Copy,
  Select text, Share and Speak.
- **Markup tool calls (v0.18):** some providers emit
  tool calls as text markup (DSML invoke and similar)
  instead of structured calls. Mdroid converts them to
  real tool calls with the usual approval flow and
  never shows the raw markup in chat.
- **Voice input modes:** Phone speech (phone speech
  recognition), Local model (offline Whisper Base) or
  Provider API, chosen in Settings, Speech-to-Text.

### Agent work in chat
- Give a task in plain language; the agent plans, asks for
  approval before risky commands, writes and edits files, runs
  them inside the bundled Ubuntu, repairs its own errors
  (missing package → installs it → retries) and reports the result.
- **Live Coding**: watch the agent code as it happens — file tabs
  auto-open the file being written, real changes appear line by
  line (new lines green, changed lines amber), agent step timeline,
  Terminal / Diff / Files tabs with real output, Stop button.
  The saved session can be cleared with the Clear button
  (shown when idle); real files in Ubuntu are never deleted.
- **Agent sound + voice**: clean generated tones for start, tool,
  approval, done and error, plus short spoken narration of major
  steps in your command language. Code, long output, passwords and
  keys are never spoken. Stop silences voice immediately.

### Phone Agent
Menu → Phone Agent. Type or speak a command such as
*"Open Chrome and search for phone price"* and the agent, using
your own configured model, controls the phone: it reads the visible
screen, taps, types, scrolls, presses Back/Home and opens apps. A
floating bar over the controlled app shows the current step with a
**Stop** button, and the target element is outlined before a tap.
Maximum 20 steps per task.

Safety is built in, not promised:
- **Approval first** before send/submit, delete, login, pay,
  install or permission-type taps (checked in code), and before
  opening a search result you did not ask to open.
- **Passwords and verification codes are never read, typed or
  spoken.** If one appears, the agent stops and hands the phone
  back to you.
- Stop always works and also cancels the in-flight request.
- Needs Android's Accessibility permission (the app explains why
  and opens the right settings screen). Chat and the Full Agent
  keep working with it OFF.
- Visible screen text is sent to *your own* AI provider, exactly
  like chat. Some apps (banking, DRM video) block accessibility;
  the agent says so plainly and stops instead of looping.

### Voice, both directions
- **Local Voice (speech-to-text, offline):** Settings →
  Speech-to-Text → Local model. Whisper Base (about 57 MB)
  downloads once inside the app (resumable, checksum-verified,
  deletable), then the mic transcribes **offline** in supported
  languages in chat, Full Agent and Phone Agent. No provider API, no
  credit, audio never leaves the phone. A Provider API mode is
  also available if you prefer your provider's speech model.
  Settings → Speech-to-Text also has a **Test engine** button that
  proves the bundled engine runs on your phone and shows its own
  error words if it cannot; engine failures are reported plainly,
  never disguised as "no speech heard".
- **Agent Voice (text-to-speech):** Settings → Agent Voice —
  Male/Female choice, pitch and speed sliders, Test voice. One
  voice is pinned for all narration so it never switches
  mid-task, and your language is never silently pronounced with a
  mismatched voice: if voice data for your language is missing, the
  app tells you exactly how to install it. Uses your phone's built-in text-to-speech;
  no provider, no credit.

### Ubuntu terminal inside the APK
- Ubuntu 24.04 (arm64) bundled in the APK and extracted on first
  open, running via proot — no Termux, no root. Full VT terminal
  with extra keys, `apt` works, and the agent installs what it
  needs on demand (Python, Node, Git, FFmpeg and more) after your
  approval.
- Files manager/editor, backup of the whole Ubuntu + settings to
  Downloads, restore with verification, Remote CLI (key-only SSH
  on localhost, password login OFF), local web view, proxy support.

### 50 systems and a 453-tool catalog
Plugin → Systems lists 50 built-in systems (agent harness, skills,
MCP servers, sub-agents, workflows, checkpoints, diff review,
automatic error detection & repair, AI agent tool execution, and
more), each with an ON/OFF switch. Plugin → Tool Catalog lists
453 tools in 26 categories, each with ON/OFF, permission, install
state, Test and Logs.

Honest requirement classes are shown on every tool — no fake
buttons:
- **Built in** — ready in the app.
- **Installs in Ubuntu on demand** — the agent installs it inside
  Ubuntu after your approval (needs internet once).
- **Needs your API or account** — image/video generation, cloud
  and communication tools use your own provider/account.
- **Needs phone permission** — camera, microphone, location and
  similar tools ask through Android settings.

## Install

1. Download `Mdroid-AI-v0.15.apk` from the
   [Releases](../../releases) page (pre-release).
2. Open it on your phone and allow installation from your browser
   or file manager if Android asks.
3. First open: pick a style on the Welcome screen, then
   **Setup AI** — enter your provider's base URL, model and API
   key, tap **Test connection** (or Skip and set it up later in
   Settings). Ubuntu extracts itself; then you land in chat.
4. Optional: enable **Mdroid AI Phone Agent** under
   Settings → Accessibility → Downloaded apps if you want the
   Phone Agent. On some phones you must first open
   App info → ⋮ → **Allow restricted settings** because the APK is
   sideloaded.
5. Optional: download the Whisper Base model in
   Settings → Speech-to-Text for offline voice input.

Updating: install a newer APK over the old one — data, provider
settings, Accessibility and the downloaded voice model are kept.
There is no built-in update server yet.

## Permissions and why

| Permission | Why |
|---|---|
| Internet / network state | Your AI provider, Ubuntu package installs, model/tool downloads |
| Microphone | Voice commands and dictation (local mode never uploads audio) |
| Camera | Photo attachments, QR scanner tool |
| Notifications | Agent task finished / approval needed alerts |
| Foreground service + wake lock | Long agent tasks keep running with the screen off |
| Boot completed | Restart scheduled/agent services after reboot |
| Accessibility (optional, off by default) | Phone Agent only: read screen, tap, type, scroll while a task runs |

## Privacy and safety

- No account, no analytics, no bundled provider, no pre-filled
  keys. Your API key is stored on the phone and sent only to the
  provider base URL you entered.
- Chat, screen text (Phone Agent) and attachments go to your own
  provider because that is how the agent works — choose a provider
  you trust, and do not run Phone Agent on screens you would not
  show that provider.
- Local Voice transcription happens entirely on the phone.
- Backups contain your settings including API keys — keep backup
  files private, like a password.
- The agent asks before destructive or sensitive actions, and
  Phone Agent never touches passwords or verification codes.

## Build from source

Requirements: JDK 17, Android SDK build-tools 34.0.0 and platform
android-34, `zip`, and (optionally) cross-compilers for the PTY
helper — prebuilt PTY binaries are included as a fallback.

```bash
export ANDROID_SDK_ROOT=/path/to/android-sdk
./build.sh
```

The script downloads the Ubuntu 24.04 base rootfs into `assets/`
if missing (SHA-256 verified), compiles resources and Java, dexes,
adds the native libraries, aligns and signs. Output:
`Mdroid-AI-v<version>.apk` in the project root (override with
`APK_OUT`). Signing uses `build/release.keystore`, generated on
first build if absent; set `KEYSTORE` and `KEYSTORE_PASSWORD` to
use your own. **Never publish your keystore.**

Note: the bundled native libraries (`native-libs/`, proot, bore,
whisper.cpp — see the `*-LICENSE.txt` files there) and `logo.png`
are binary files. If you clone this repository and they are
missing, take them from the release APK or rebuild them from their
upstream projects.

## Honest limits

- **Pre-release software.** Features are phone-tested by the
  author, but your phone, ROM and provider may behave differently.
- AI replies need your own provider, model and API key, plus
  internet. Agent actions need a model with **tool calling**;
  without it the app warns you and chat is text-only.
- Agent voice depends on your phone's text-to-speech engine and
  installed voice data; some ROMs ship with none.
- Local Voice needs a one-time ~57 MB model download; Whisper Base
  accuracy varies by language and transcription takes a few seconds
  on older phones.
- On-demand tools need internet once for their Ubuntu install, and
  heavy work (big compiles, video rendering) is slow in proot on a
  phone.
- Phone Agent cannot control apps that block accessibility
  (banking, DRM video), and it will stop and say so.
- Self-update has no server yet; update by installing a newer APK.

## Changelog

See [CHANGELOG.md](CHANGELOG.md) for the full version history,
v0.1 → v0.15.

## License

Mdroid AI is open source under the [MIT License](LICENSE).
Bundled third-party components keep their own licenses (see
`native-libs/*-LICENSE.txt`).
