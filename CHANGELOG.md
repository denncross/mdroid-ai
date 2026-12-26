# Mdroid AI — Changelog

## v0.19 (code 20) - Agent opens Local Web itself, reply language, Local Web guard

New:
- Real agent tool `open_local_web` (optional path/url):
  the full agent in chat can now open Mdroid's own
  Local Web screen at the exact page, e.g.
  /root/output/speedtest.html, auto-starting the
  persistent server if needed and loading the page.
  No approval needed (safe in-app navigation).
  Localhost only: external URLs, javascript:/data:/
  file: and path traversal are refused; intent extras
  into Local Web are validated the same way, and
  re-opening while Local Web is already showing loads
  the new page.
- Routing: "open ...", "buka ...", "local web" and
  html requests now run as agent tasks (not light
  chat), and open_local_web is always in the agent
  tool list, so follow-ups like "open it" work too.
- Prompts/knowledge/guard guidance swept: the agent
  must use open_local_web when asked to open/show a
  web file, and must never again claim it cannot open
  the Local Web screen or tell the user to tap it.
- Tappable **Open Local Web** button in chat under
  any answer that mentions a localhost URL.

Bug fixes:
- An English prompt ("open now speedtest.html using
  local web") was answered in roman Hindi/Urdu, pulled
  by earlier history/tool output. Every request now
  carries a strict reply-language hint detected
  deterministically from the user's latest message
  only (script ranges + common-word scoring), naming
  that language and overriding history/tool output:
  an English prompt is answered in English only.
  Swept through chat, light chat, agent, team mode,
  shell chat, Phone Agent and scheduled tasks.
- The agent tried to start and check its own local web
  server from run_bash (background serve script, then
  pgrep/curl checks, kill and python socket checks to
  127.0.0.1:8080), even though Mdroid's Local Web
  screen already manages a persistent server serving
  /root/output at http://127.0.0.1:8080. The background
  server died when the command returned and the check
  failed with "curl: command not found".
- Agent knowledge and prompts (chat, light chat, Phone
  Agent) now state the Local Web rule strongly: never
  start or check a local server itself - no python
  http.server, no background serve/server script, no
  curl/wget to 127.0.0.1/localhost, no pgrep server
  check. After writing a web file to /root/output the
  agent verifies only that the file exists, then opens
  it with open_local_web or gives the exact URL, e.g.
  http://127.0.0.1:8080/speedtest.html.
- A deterministic guard also blocks those run_bash
  commands before approval and returns the Local Web
  guidance to the agent instead of executing them,
  including kill/killall/pkill/fuser in a local-server
  context, socket/connect_ex and urllib/requests checks
  to localhost (including inside python heredocs),
  nc/socat/ss/netstat/lsof local checks and
  /dev/tcp/localhost probes. Mention-only commands
  (echo/grep/cat/ls, heredocs writing a server script
  or a web file), external URLs and unrelated kills
  still run normally.

## v0.18 (code 19) - DSML tool-call fix, compact chat

New:
- Markup tool-call parser: providers that emit tool
  calls as text markup (DSML calls/invoke/parameter,
  Anthropic-style invoke, Qwen function, JSON
  tool_call) now have them converted to real tool
  calls — multiple invokes, typed parameters — and
  run through the normal approval flow and agent
  loop, in chat and Phone Agent. The raw markup is
  stripped from the visible reply and from history
  sent back to the provider; old leaked markup in
  saved chats displays as clean text only.

Bug fixes:
- DSML tool calls leaked into the chat bubble as raw
  text and never executed (for example a run_bash
  mkdir command), so the requested file was never
  created. Fixed by the parser above.
- Stats line wrapped with tok/s alone on a second
  line; it is now short enough for one line, e.g.
  "6:26 PM \u00b7 5m7s \u00b7 In 101.4k Out 11.4k \u00b7
  92 tok/s".
- Streaming tool calls could become "Unknown tool:
  run_bashnullnull..." when later stream chunks sent
  a JSON-null tool name, which was appended as the
  literal text "null" and the tool never ran. Null
  name/id/arguments pieces are now treated as absent,
  and already-corrupted tool names are repaired, in
  chat and Phone Agent.
- Large empty gaps between bubbles and stats lines
  clipped under the MODEL bar: message spacing,
  bubble padding, date divider and thinking row are
  compacted, and the time/stats line is single-line.

## v0.17 (code 17) - Scroll box, token speed, time, copy menu

New:
- Long answers Scroll In Box: assistant answers over
  about 900 characters or 18 lines sit in a
  fixed-height neon box that scrolls inside, with a
  scrollbar and an Expand button for the full text.
  Short answers keep the normal bubble. Dragging
  inside the box scrolls the box, not the chat.
- Token Live Speed: replies now stream; the thinking
  row shows a live output token counter and tok/s
  while streaming. Under the final answer: input,
  output and total tokens plus tok/s, summed across
  agent rounds. Provider-reported usage is used when
  sent; otherwise the numbers are a labelled estimate.
  Providers that reject streaming fall back to a
  plain request automatically.
- Chat Time + Duration: timestamp under user and
  assistant bubbles, assistant stats line combines
  time, turn duration and token speed, and a date
  divider appears when the day changes. Timestamps
  and stats are saved in chat history; older chats
  without them open normally.
- Copy text Long Press Menu: long-press any bubble
  or tool card for Copy, Select text, Share and
  Speak (user bubbles also Edit & resend). Copy
  shows a Copied toast; code stays raw.

Bug fixes:
- Chat text could not be copied in v0.16; the
  long-press menu above fixes it everywhere,
  including tool cards and expanded long answers.

## v0.16 (code 16) - Neon bubble, Mdroid answers, compact drawer

New:
- User chat bubble is Neon Outline: dark fill, bright
  accent outline with glow and white text, following
  the chosen Appearance accent. Assistant bubbles get
  the same outline treatment, softer. The bright
  filled-green bubble is gone.
- Compact Drawer: thinner rows and group headers fit
  one screen, the drawer scrolls vertically when the
  content is taller, and dragging left closes it.
- Your chats Full Row: full-width neon chat rows with
  pin, rename, project and delete icons inside the
  row, New chat and Project side by side, a neon
  search box, a Current tag, and no letter prefix
  before chat titles.
- Exit confirmation: Back on the main chat shows
  "Exit Mdroid AI?" with stacked Yes, exit / No, stay
  neon buttons, zoom and fade animation, and no
  sound. When the agent is working the dialog says
  so and notes chat and files are saved.

Bug fixes:
- Capability answers follow Mdroid AI everywhere:
  compact Mdroid identity is included in every
  request including light chat, and capability or
  self questions get the full self-knowledge with
  the real tool list. The agent no longer claims it
  has no shell or file tools, and no longer invents
  an interrupted-task resume when no Resume card is
  shown. Light requests stay small.
- Left drawer could not scroll up or down; it now
  scrolls, and the stagger animation does not block
  scrolling.

## v0.15 (code 15) - Neon Outline, motion, Systems tabs

New:
- Slide + fade animation everywhere: Settings groups and
  submenu rows slide in from the right and fade, staggered
  row by row; Back reverses the direction. Drawer slides
  from the left with its rows fading in staggered. Bottom
  panels (Choose model, Thinking, slash palette) rise with
  the backdrop dimming, dialogs zoom and fade, and buttons
  dip with a small press scale. Activity transitions slide
  fully in from the right and reverse on Back. All motion
  is 200-300ms and never blocks taps or scrolling.
- Neon Outline button style across the whole app: dark
  fill, bright accent outline with a soft glow ring;
  selected and primary actions get a dark accent fill,
  stronger glow and their check mark. The accent follows
  the chosen Appearance style. Button labels stay on one
  line and ellipsize instead of wrapping. Dialog buttons
  use the same neon outline.
- Systems Category Tabs: top tabs Core, Power, More, Pro
  and Repair show only that category, with a Search
  systems box that filters all 50 systems, compact
  neon-outline rows and outline icons instead of filled
  squares. Tab changes slide and fade.

Bug fixes:
- Button labels no longer wrap onto a second line in
  three-button rows (for example Provider API in
  Speech-to-Text); row buttons now share the width
  equally and stay on one line.

## v0.14 (code 14) - Unified chat, Phone speech, one Settings

New:
- Unified chat: normal chat and the agent are one chat.
  Light questions are answered plainly with a small
  request; tool tasks run the agent in the same chat
  with tool and Approval cards. The MODEL bar,
  Sound/Voice toggles and Live Coding stay visible.
  Phone Agent stays a separate screen. Old normal-chat
  history is imported once as its own chat; agent
  chats are untouched.
- Phone speech: a third Speech-to-Text mode beside
  Local model and Provider API. It uses the phone
  speech recognition in the saved language, in the
  unified chat and Phone Agent, with a plain error
  when the phone has no recognizer.
- Thinking button in the composer ("Thinking · level",
  Off/Low/Medium/High/XHigh) replaces the Agent mode
  button. Agent mode (Auto/Manual/Plan) moves to
  Settings, Agent, Agent Control.
- Grouped Settings: five groups (AI, Agent, Ubuntu,
  Data, App) on one screen, tap a group for its
  submenu. Every existing setting is kept exactly
  once, plus a new Agent Control section.
- One Settings only: the right sliders panel and its
  header icon are removed. Temperature, Agent Mode,
  Permissions, Workspace, Live Activity, Advanced
  and Tasks now live in the grouped Settings.
- Wide AI style panel on first open: near full width,
  one-line title, styles in two columns, wide Start.

Bug fixes:
- Agent 503 fix: requests are smaller. Light
  questions send no tools and a short history; tool
  tasks send only relevant tools (web/MCP/sub-agent
  only when asked), long tool outputs and old
  messages are compressed in the request copy, and a
  hard character budget drops oldest turns. Stored
  history is untouched. Auto-retry with visible
  countdown stays, and the error card now explains
  the likely cause with Retry and New task actions.

## v0.13 (code 13) - Chat model switcher, Local Voice engine fix

- Chat model switcher: a slim rectangular MODEL bar
  under the chat header, and under the Sound / Voice /
  Live Coding row in the Full Agent, shows the current
  model with a down triangle (long names ellipsize;
  fixed height, composer and bottom nav unmoved).
  Tapping it opens a Choose model panel with Search
  models, model rows with the current model pinned
  first and tagged Current, and a Fetch models button.
  It reuses the same model cache and /models fetch as
  the Full Agent and Settings pickers, and switching
  updates the saved model everywhere: chat, Full
  Agent, Phone Agent and Settings stay in sync. With
  no provider/model set the bar shows "No model set"
  and tapping it guides to Settings, AI Provider.
- Local Voice engine fix: the bundled whisper.cpp
  engine is rebuilt with the Android NDK as a bionic
  PIE arm64 binary (armv8-a baseline, no dotprod),
  replacing the static glibc binary that never
  completed transcription on-device. Engine failures
  are no longer swallowed: the exit code is checked
  and a failure shows the real error with the
  engine's own last words instead of the misleading
  "No speech heard". Settings, Speech-to-Text gains
  a Test engine button (engine start, model safety
  check, 1-second test transcription, plain
  pass/fail report). The downloaded model file is
  verified against its SHA-256 before transcription,
  with re-download guidance if it is damaged.
  Transcription now uses 2 threads for less memory
  pressure on 4 GB phones. Recording normalization
  and retry passes are unchanged, and Whisper Base
  remains the only local model.
- Nothing else changed: shell layout contract,
  composer, Phone Agent safety, Full Agent sound and
  voice, Live Coding, animated logo, systems and
  tool catalog stay exactly as v0.12.

## v0.12 (code 12) - Clear Live Coding, true version

- Live Coding gains a small rectangular Clear button
  in its header, beside the Idle status, shown only
  when a saved session exists and the agent is not
  working. Tapping it asks for confirmation first,
  then clears only the saved Live Coding view (file
  tabs, diff, steps, terminal and voice bar) to the
  clean "No coding session yet" empty state. Real
  files in Ubuntu are never touched, the cleared
  state survives reopening, and the next task starts
  a fresh session. While the agent is working, Clear
  is hidden so a running task cannot be disturbed.
- The agent now always knows the real installed
  version: self-knowledge in chat, Full Agent and
  Phone Agent reads versionName and versionCode from
  the installed APK at runtime instead of a
  hardcoded number, so "introduce yourself" can
  never report a stale version after an update. The
  Self Update screen shows the real version too.
  Self-knowledge also now mentions the animated
  header logo, the Auto / English / More languages
  picker, the Live Coding Clear button and the MIT
  open source license.
- Mdroid AI is open source under the MIT License
  (see `LICENSE`).
- Nothing else changed: shell, composer, Phone Agent
  safety, Full Agent sound and voice, Local Voice,
  animated logo, systems and tool catalog stay
  exactly as v0.11.

## v0.11 (code 11) - Generic language handling

- Language wording is now generic everywhere in the
  app: speech-to-text offers Auto, English and More
  languages (supported transcription languages),
  agent voice guidance says to install voice data
  for your language, and reply/step language rules
  simply follow the language the user writes or
  speaks.
- A previously saved transcription language keeps
  working after the update through its language
  code; it is no longer singled out in the UI.
- Voice pinning now matches the saved
  speech-to-text language, or the phone language
  when Auto is selected. Male default, pitch,
  speed and Test voice are unchanged.
- Nothing else changed: shell, composer, Phone
  Agent safety, Full Agent sound and voice, Live
  Coding, animated logo, systems and tool catalog
  stay exactly as v0.10.

## v0.10 (code 10) - Animated header logo only

- The green neural-node logo beside "Mdroid AI" in the
  header is now animated: nodes pulse gently when idle,
  pulse faster and brighter with a light traveling along
  the connecting lines while the agent is thinking or
  working, and one glow ring plays when a task finishes.
  Applies to the main shell header, the Full Agent header
  and the drawer headers, same size and position as
  before, colour follows the chosen Appearance style.
- Lightweight custom-drawn animation, no new assets;
  it pauses whenever the screen is not visible.
- Nothing else changed: name text, Sound / Voice /
  Live Coding buttons, layout, composer, settings and
  every function stay exactly as v0.9. The big welcome
  logo is unchanged.

## v0.9 (code 9) - Local Voice fix, male pinned Agent Voice

- Local Voice "No speech heard" fix: recordings are
  gain-normalized (DC offset removed, peak raised,
  0.5 s silence padded both ends) before Whisper, then
  up to three passes run before giving up: chosen
  language with a language initial prompt and a less
  strict no-speech threshold, forced language with beam
  search and temperature fallback, then forced
  English. Non-speech markers like [BLANK_AUDIO] are
  dropped. If it still fails, the error shows the
  recording seconds and peak level, and the last
  recording is kept: Settings, Speech-to-Text gains
  Play last recording and Share last recording so you
  can hear what the mic captured.
- Agent Voice settings: new Settings, Agent Voice
  section with Male / Female choice (Male default),
  voice pitch and speaking speed sliders, Test voice
  speaking a full sample sentence, and the chosen
  voice name shown. Applies to Full Agent and Phone
  Agent, persisted. Uses your phone text-to-speech.
  No provider, no credit.
- One pinned voice: Mdroid picks one TTS voice
  (real voice for your language first, chosen gender, local over
  network, highest quality listed) and pins it for
  every agent line in any supported language, so the voice
  never switches male/female between calls. If the
  engine's voice for your language is female-only, the Male
  choice lowers pitch so it sounds male. If no voice
  data for your language is installed, the app says so plainly
  with Install voice data steps instead of silently
  pronouncing your language with a mismatched voice.
- Clearer speech: default speaking speed is slower
  (0.92), lines end as clean sentences, and agent
  sound effects duck while the agent is speaking so
  tones never cover the voice.
- Kept: shell/composer, chat, Full Agent, Phone Agent
  accessibility/approval/password rules/Stop, Live
  Coding, Local Voice download/delete/Provider API
  mode, 50 systems / 453 tools.

## v0.8 (code 8) - Full Agent voice, Local Voice, Live Coding

- Full Agent sound + voice: Sound ON / Voice ON toggles
  on the Full Agent screen, shared settings with Phone
  Agent, both default ON. Speaks major steps only in the
  command language (start, working/installing, approval
  needed, done, stopped, error); clean tones for start,
  tool, approval, done, stop and error. Code, long
  terminal output, passwords and keys are never spoken.
  Stop silences voice immediately.
- Local Voice Whisper Base: Settings, Speech-to-Text now
  has Local model / Provider API modes. Whisper Base
  (about 57 MB, ggml-base-q5_1) downloads once inside
  the app with progress, resume after cancel or failure,
  size and SHA-256 check, stored size shown, Delete
  model, Test microphone, language Auto / your language
  / English. Real offline transcription with the
  bundled whisper.cpp engine (arm64); the model is not
  bundled in the APK. Mic in normal chat, Full Agent and
  Phone Agent uses the local model in Local mode; if it
  is not downloaded yet the app says so and offers
  Settings or the old fallback instead of failing
  silently. Provider API mode kept working as before.
- Live Coding: button on the Full Agent screen opens a
  live view of the agent coding. File tabs auto-open the
  file being written/edited, real diff revealed line by
  line with a green cursor, new lines green +, changed
  lines amber, removed lines in the Diff tab, agent step
  timeline, Terminal / Diff (+n -n) / Files tabs with
  real command output and changed files, Stop stops the
  agent, voice narration bar when Voice is ON. Hooked to
  real Full Agent tool events (read/write/edit/run/MCP);
  last session is saved and shown while idle, with a
  plain empty state before the first session.
- Phone Agent fixes: "Your command" label top padding
  (no longer clipped under the header); after open_app
  the agent waits and auto re-reads the screen until the
  app is up before tapping; a failed or not-found tap
  re-reads with fresh elements and retries once cleanly;
  step text follows the command language in Phone Agent and Full Agent narration
  and progress; Done and summary cards render markdown,
  no raw ** anywhere in the step log.
- Voice robustness: TTS init status logged in Steps,
  speech queued until the engine is ready instead of
  dropped, Test voice button on the Phone Agent screen,
  clear log plus guidance when no TTS engine is
  installed, speak() result checked. Voice never fails
  silently.
- Phone Agent questions: a text answer with no phone
  tool is now a clean Answer card (markdown clean, short
  summary spoken when Voice is ON) instead of a red
  "did not use phone tools" error. That error now only
  shows for an empty reply or when the provider rejects
  tool calling. Phone Agent and Full Agent also know
  what Mdroid AI is, so "apa itu Mdroid AI, terangkan
  fungsi" is answered accurately in your language.
- Kept: fresh shell/composer, chat, markdown, vision,
  approvals, single Thinking row, Phone Agent
  accessibility/approval/password rules, 50 systems and
  453-tool registry. Same package and signer, installs
  over v0.7 keeping data. No GitHub push.


## v0.7 (code 7) - Phone Agent: agent controls this phone

- New Phone Agent screen (main menu, Phone Agent; a typed
  shell command is carried over as prefill). Matrix style,
  English UI, rectangular cards/buttons, line icons, no
  emoji, no pills, no chevrons. Command by typing or mic
  (speech recognizer), rectangular Run Phone Agent button,
  Access ON/OFF status, clean step log cards (no raw JSON).
- Real AccessibilityService (Mdroid AI Phone Agent in
  Android Accessibility Settings): reads visible screen
  text/descriptions, clickable/editable flags and bounds
  (capped summary for the model), taps (node action with
  gesture fallback), types (set-text with paste fallback),
  scrolls, Back, Home, opens apps by name. Setup card
  explains why the permission is needed and opens Android
  Accessibility Settings; chat and the full agent keep
  working with it OFF, and Run with it OFF explains itself
  instead of failing silently.
- Agent loop on your existing configured provider/model
  with phone tools (phone_read_screen, phone_tap,
  phone_type, phone_scroll, phone_back, phone_home,
  phone_open_app, phone_press_enter,
  phone_request_approval). Max 20 steps, per-call timeout,
  provider-busy retries, clean English error when the
  model/provider rejects tool calling.
- Floating control bar over the controlled app
  (accessibility overlay): Reading screen / Next step and
  a red-outlined Stop that stops immediately. Green
  outline and tap ring on the target element before
  tapping.
- Approval gate in code: before send/submit, delete,
  login, pay, install, permission-type taps (and Settings
  toggles), plus model-requested approvals such as opening
  a search result, an Approval needed card (Reject /
  Approve) pauses the task. Reject stops that action and
  is remembered for the task. Passwords and verification
  codes are never read or typed; reaching one stops the
  task and hands back to you.
- Blocked-app handling: an unreadable/empty screen twice
  in a row stops the task with a plain message (some
  banking/DRM apps block accessibility), no infinite loop.
- Agent sound toggle on the Phone Agent screen (persisted,
  default ON): subtle generated low/mid tones for start,
  tap, typing ticks, scroll, approval, done and
  stop/error. No music loop, no white-noise hiss. Sounds
  never block the agent loop.
- Agent voice toggle on the Phone Agent screen (persisted,
  default ON, separate from Agent sound): short spoken
  narration with the phone's built-in text-to-speech
  (start, opening an app, typing your text, approval
  needed, done, stopped, error), in the command's
  language, with a matching voice when available, with a clean fallback note in the
  step log. Screen contents are never read aloud. Stop
  silences voice immediately.
- Kept: fresh shell (small capped composer, Square plus,
  mic, green send/stop, bottom nav, header icons), normal
  chat, Full agent, markdown, clean error cards, model
  dialog, single Thinking row, Matrix style and Appearance
  styles, 453 tools, 50 systems, sub-menus, English-only
  UI, no provider names or defaults. Installs over v0.6
  keeping data. No GitHub push.

## v0.6 (code 6) - Single Thinking row, clean tool cards, language rule, model dialog, bottom nav

- Exactly one Thinking/Running status row at a time.
  The full agent showed two rows after two approvals
  (a chat bubble row plus the progress row above the
  composer); now only the progress row shows, with the
  Matrix node pulse, wave bars and status text. Shell
  chat drops any previous Thinking row before adding
  a new one.
- Tool cards are clean: no raw JSON such as
  run_bash {"command": ...} in live or restored chats
  (bash shows "$ command", file/search/web tools show
  name + target), and no bogus file name such as "0]"
  beside the copy icon (file names only on bash
  command cards, bracket artifacts rejected).
- Exit status is truthful: commands run with
  pipefail, so a piped command (cmd | tail) reports
  the real failure instead of exit code 0, and a
  command-not-found result shows a failed status.
- Language rule in shell and agent system prompts
  (including custom agents): reply in the language the
  user writes; short ambiguous greetings
  like "oi" or "hi" follow the chat language, never
  Portuguese unless the user clearly writes
  Portuguese sentences.
- Model picker dialog (agent and Settings): own line
  search icon in the search field, own line refresh
  icon on Refresh, no emoji; All ON / All OFF are
  rectangular Matrix buttons. Small buttons and the
  exit-status badge are rectangular app-wide, and
  file dialogs lost their emoji/full-width plus.
- Bottom navigation alignment fixed in shell and
  agent: icon and label centred per tab
  (Chat/Code/Terminal/Plugin). The stray green active
  dot that overflowed the 60dp nav is gone; active
  state is the accent icon plus bold white label.
- Kept: fresh shell, agent layout = normal chat,
  Welcome/starters, Square plus attach, mic behaviour
  unchanged, Matrix style and Appearance styles,
  Thinking animation, markdown, clean English errors,
  menu icons, smooth transitions, 453 tools, 50
  systems, sub-menus, English-only UI, no chevrons,
  no pills, no emoji icons, no duplicates, no
  provider names or defaults. Installs over v0.5
  keeping data.

## v0.5 (code 5) - Agent layout = chat, markdown, vision, menu icons, transitions

- Full agent layout now follows the normal chat (shell)
  layout: fixed header, chat area is the only flexible
  child, small composer at the absolute bottom with the
  input height explicit and capped 52-140dp, Square plus
  attach only (duplicate + button removed), Auto, mic,
  Matrix green square send/stop (no white round send, no
  red round stop), ThinkingView node animation (plain
  spinner and progress track removed), bottom navigation
  fixed 60dp always visible. Attach image preview and
  Remove kept; Approve/Reject and tool results stay as
  cards in chat. No old layout reachable.
- Error cards are full width like other bubbles: the
  squeezed "Too ma" card and cut Retry button are fixed
  in shell chat and the full agent.
- Markdown renders cleanly in chat replies (shell and
  agent): bold, italic, headings, lists, inline code and
  code blocks, links. No raw ** markers.
- Sending an image is never silent: Thinking status
  shows, an empty model reply now explains itself, and
  vision failures read "This model cannot read images.
  Pick a vision model in Settings, AI Provider, or send
  text only, then try again." Provider vision errors map
  to the same clean English; raw text stays in Error Log.
- Main menu rows have Matrix line icons in green boxes
  plus node dots: New chat, Full agent (tools), Tool
  Catalog 453, Systems 50, Skills, MCP Servers,
  Settings, Terminal. No chevrons, no text-only rows.
- Smooth Matrix transitions: main menu slides in from
  the left, agent drawers slide in with scrim fade,
  sub-menus enter from the right with fade and Back
  reverses, dialogs rise from the bottom. Fast
  (150-240ms), no lag.
- Kept: fresh shell, Welcome/starters, Square plus, mic
  flow, Matrix style and other Appearance styles, 453
  tools, 50 systems, sub-menus, English only, no
  chevrons/pills/emoji/duplicates, no provider names or
  defaults. Installs over v0.4 keeping data.

## v0.4 (code 4) - Thinking animation, clean errors, icon sweep

- Thinking animation: Matrix neural node with pulsing rings
  and green wave bars plus moving dots, in the shell chat
  and the full agent. Status text follows the work
  (Thinking, Running tool, Reading file, Testing,
  Generating image, Team working). Animation runs only
  while waiting and stops when the reply or error lands;
  no idle loop.
- Provider errors are clean English cards, never raw JSON:
  503/model unavailable reads "Model is busy right now.
  Try again in a moment, or pick another model", with
  matching messages for 401/403 key, 404 model, 429 rate
  limit, 402 quota, 400 context/request, 408/504 timeout,
  other 5xx, plus network/DNS/SSL failures. Raw provider
  text goes to the Error Log only. Shell error card has a
  Retry button. Applied in shell chat, full agent, image
  generation, transcription, model list, test connection,
  scheduled tasks and Systems provider calls.
- Icon sweep: AI Provider card delete button was an empty
  rounded square (empty-text button, no icon); it is now a
  trash line icon. Icon audit: 65 drawn icons, 65 named,
  84 emoji mapped, none mapped to an undrawn icon. Added
  check, close, back, flask, video, star and node icons
  and mappings for laptop, clapper, flask and other glyphs
  that previously fell through to a white dot. Unknown
  icons now draw the Matrix node icon, never a blank box
  or plain dot.
- Fresh shell, Welcome, small composer, Square plus
  attach, mic, Matrix style, 453 tools, 50 systems,
  sub-menus, English only unchanged.
- Installs over 0.3 keeping data, same signer.

## v0.3 (code 3) - Icon fix

- Root cause of the white-dot icons in v0.2: the fresh shell
  passed icon names ("menu", "sliders", "mic", "paperclip")
  to Icons.layered, which only matched emoji glyphs in
  nameFor, so every lookup fell through to the default
  white dot. Icons.nameFor now accepts known icon names
  directly; emoji callers keep working.
- Header: menu is three white lines, settings is a sliders
  icon with hollow knobs, Matrix node logo unchanged.
- Composer attach is Square plus (model 6, user pick):
  sharp green square outline with a white plus. The
  duplicate "+" menu button and paperclip are removed;
  menu lives in the header. Mic is a proper mic line icon
  with arc, send is the green node-arrow square.
- Bottom nav Chat, Code, Terminal, Plugin line icons and
  labels unchanged and verified in code (they already used
  direct icon names).
- Full-agent attach button also uses Square plus.
- Fresh shell layout contract from v0.2 unchanged: header
  56dp, chat weight 1, composer capped, bottom nav 60dp,
  Welcome and starters, Matrix style, 453 tools, 50
  systems, sub-menus, mic flow, English only.
- Installs over 0.2 keeping data, same signer.

## v0.2 (code 2) - Fresh chat shell

- New MdroidShellActivity written from scratch as the launcher
  chat shell. It does not reuse the old agent chat layout that
  produced the full-screen composer bug in Orange AI, Michu
  Code Pro and Mdroid AI v0.1.
- Structural layout contract: header 56dp fixed, chat area
  height 0 with weight 1 (only flexible child), composer wrap
  height with input explicitly capped 52dp to 140dp and a
  48dp button row, bottom navigation 60dp fixed and always
  visible (Chat, Code, Terminal, Plugin).
- Welcome in empty chat: neural node motif, Mdroid AI,
  What shall we build today?, 50 systems and 453 tools,
  starter rows Build an app, Make a website, Check a project.
- Matrix AI style by default, node-arrow send, mic beside
  send with recording waveform, timer, Stop and transcribe
  into the composer, auto-send OFF, attach-recording fallback.
- Shell chat sends to the user's own provider directly
  (OpenAI-compatible chat completions, saved history).
  Task-like messages offer Run with agent, which routes to
  the full tool agent with auto-send; the full agent is also
  in the menu. Setup is routed to Settings when no provider
  is configured. No fake chat.
- First open in the fresh shell: AI style, Setup AI empty,
  Ubuntu install, Ready.
- Widget, Systems and Tool Catalog chat routes now open the
  fresh shell. Everything else from 0.1 is retained: 453
  tool catalog, 50 systems, sub-menus, plugin menu, mic,
  English only, Appearance styles.
- Installs over 0.1 keeping data, same signer.

## v0.1 (versionCode 1) — 2026-12-23

Fresh start under the new name Mdroid AI, as confirmed by the
user. Package com.mdroid.ai. Installs beside Michu Terminal;
the old Michu Code Pro app can be uninstalled. Michu Terminal
is untouched. No GitHub push.

### Name and identity
- App name Mdroid AI everywhere: launcher, header, dialogs,
  notifications, home widget, share label, backup and export
  file names, error log, Remote CLI banner.
- New Matrix node logo (neural nodes on black-green) for
  launcher, round icon, notification icon, splash and header.
- Package com.mdroid.ai, version 0.1, code 1.
  File Mdroid-AI-v0.1.apk.

### Composer and welcome fix
- Composer is small at the absolute bottom and grows only
  when typing many lines (1 to 5 lines, top gravity,
  explicit wrap height on composer, input area and bottom
  navigation so it can never fill the screen).
- Welcome is in the chat itself: "What shall we build
  today?", neural subtitle, starter rows Build an app /
  Make a website / Check a project. It leaves once real
  messages exist.
- Bottom navigation Chat / Code / Terminal / Plugin always
  visible under the composer.
- Keyboard height: adjustResize with the composer anchored
  above the keyboard.
- First open: Welcome with AI style pick, Setup AI empty
  (base URL, model, API key, Test connection, Skip), Ubuntu
  install with progress, Ready chat.

### Matrix AI style
- Black-green neural style whole app: node dots on rows,
  sharp square composer, node-arrow send button, mic node
  button beside send.
- Mic: record with green waveform and timer, Stop and
  transcribe via your provider into the composer, check
  before Send, auto-send OFF, attach-audio fallback,
  Voice settings.
- Other AI styles in Settings, Appearance: Orb, Aurora,
  Galaxy, Pulse, Crystal, Solar, Pearl, Void, Holo. Every
  style has its own send button shape and colours, never
  all the same. One style list only, proper names, no
  duplicate rows.
- No pill chips, no emoji icons, no chevron rows, no grey
  dialogs, own line icons, English-only UI.

### Tool Catalog: 453 tools
- Plugin, Tool Catalog: all 26 categories and 453 tools
  (452 unique names) with search.
- Category sub-menu, tool list, tool detail: ON/OFF switch,
  permission explanation, install state, Test tool with a
  real state check, Logs with timestamps, Ask agent to use
  it.
- Honest requirement classes on every tool: Built in,
  Installs in Ubuntu on demand (Approve first), Needs your
  API or account, Needs phone permission. Setup buttons
  route to provider setup, Android permission settings,
  Ubuntu install task, or the agent. No fake buttons.
- Catalog data also bundled as assets/tool-catalog.txt for
  the agent. Dynamic registry, on-demand install, auto
  repair and persistent memory carry over from the harness.

### Plugin menu and sub-menus
- Plugin is the harness control center: Tool Catalog,
  Systems 50, Skills, MCP Servers, Sub-agents, Agent
  Profiles, Workflows, Auto Repair, then harness plugin
  ON/OFF switches and installed plugin bundles.
- Game Godot and Video Blender stay hidden OFF in Plugin
  only, never on main or first-open screens.
- Many sub-menus: Chat, Code, Terminal, Plugin, Settings,
  More. Each tap opens only its own sub-menu, Back returns
  one level.

### 50 built-in systems retained
- Base: Ubuntu 24.04 bundled proot, Terminal, Agent
  Harness, Plugins, Skills, MCP Servers, Code Editor, Git,
  Files, Memory, Mic + Voice, Backup, Local Web, Proxy,
  Notifications, Themes.
- 1 Sub-agent Team, 2 Plan + Todo, 3 Checkpoint Undo,
  4 Diff Review, 5 Token Usage, 6 Vision Attach,
  7 Media Preview, 8 Scheduler, 9 Remote CLI SSH key-only
  password OFF, 10 Web Browser/fetch, 11 Python + Node,
  12 FFmpeg, 13 SQLite, 14 API Tester, 15 Error Log,
  16 Export Zip, 17 Multi Provider, 18 Thinking Control,
  19 Slash Commands, 20 Prompt Library,
  21 Search Everything, 22 App Lock, 23 Home Widget,
  24 Share to App, 25 Clipboard Tools, 26 Screenshot OCR,
  27 PDF Reader, 28 Image Editor, 29 QR Scanner,
  30 Download Manager, 31 Storage Cleaner,
  32 Self Update honest no-server state,
  33 Workflow Builder, 34 Agent Profiles, 35 Custom Rules,
  36 Approval Modes, 37 Secrets Vault encrypted,
  38 Model Checker, 39 Cost Guard, 40 Context Saver,
  41 Resume Session, 42 Branch Chat, 43 Code Formatter,
  44 Test Runner, 45 Port Manager, 46 Tunnel Preview,
  47 Translate, 48 Summarize.
- 49 Automatic Error Detection & Repair: watch, explain
  cause, checkpoint, Approve repair, fix cause, retest,
  max 3 tries, save fix as skill, dangerous always asks.
- 50 AI Agent Tool Execution: run_bash, read_file,
  write_file, edit_file, search_code, web_fetch, mcp_tool,
  sub_agent. Approvals, timeout and output limits, parallel
  tools, agent installs new tools. No tool-calling model
  gets a clear chat-only warning.

### Honest limits
- Python, Node, Git, FFmpeg, Three.js, Java, Kotlin and
  MCP servers install inside Ubuntu on demand, internet
  needed once. Chromium and Android SDK only if ARM64
  compatible. Local AI model optional download.
  Image/video generation via your API or suitable runtime.
- API, account and phone-permission tools work only after
  you set them up. The app shows that state plainly.
