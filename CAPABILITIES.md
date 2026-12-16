# Nothing Assistant: what it can control

Everything here works without root. "Needs" says what you must grant (Settings → Phone control access).
When something is missing, the assistant says so and opens the exact Android page.

## Works out of the box
| Say | Does |
|---|---|
| open / launch <app> | Opens it. Close-sounding names ask "Do you mean …?" first |
| flashlight on/off, torch | Torch |
| timer 5 minutes, alarm 7 am, show alarms | Clock app |
| call / dial <name or number> | Dialer (fuzzy contact match asks first) |
| text <name> saying … | Messages draft, always confirmed |
| volume up/down/50%, mute | Media volume |
| play / pause / next / previous | Media keys |
| battery, time, date | Info |
| search …, navigate to … | Web / Maps |
| open <site>.com | Browser |
| email … saying … | Email draft |
| add event <title> | Calendar editor prefilled |
| change wallpaper | Wallpaper picker |
| app info <app>, uninstall <app> | App details / system uninstall prompt |
| copy <text>, read clipboard | Clipboard |
| how much storage / RAM, am I online, is Wi-Fi/Bluetooth/airplane/DND on | Status read-outs |
| open <name> settings (about 40 pages: display, sound, battery, location, security, privacy, apps, default apps, accessibility, date, language, keyboard, NFC, hotspot, VPN, cast, developer options, about phone, storage, notifications, accounts, sync, printing …) | Opens that page; near-miss names ask first |
| Wi-Fi / Bluetooth / internet | Opens the Android panel (apps cannot flip them) |

## Needs one-time access
| Say | Needs |
|---|---|
| brightness up/down/60%/auto, auto-rotate on/off, screen timeout 2 minutes | Modify system settings |
| do not disturb on/off, silent / vibrate / normal mode, ring/alarm/notification/call volume | Do Not Disturb access |
| lock the phone, turn off the screen | Device admin (lock only) |
| read my notifications, clear notifications | Notification access |
| what's on my calendar | Calendar permission |
| call/text by name | Contacts permission |

## Fuzzy matching
Apps, contacts, settings pages and "app info/uninstall" targets use spelling similarity.
If the match is not exact, the assistant asks "Do you mean …?" and only acts after yes.

## Deliberately not included
- Factory reset, wipe, password reset (device-admin policies that can destroy data).
- Direct Wi-Fi / Bluetooth / mobile-data / airplane toggles (blocked for apps since Android 10 without root).
- Silent screenshots, other apps' data, USB debugging toggles.

## Ideas for later
Call-log queries (READ_CALL_LOG), location sharing, usage-access "screen time" report, shortcuts to routines
("good night" = DND + brightness low + alarm), accessibility-service gestures (back/home/recents/screenshot).

## v-next: wider commands, background screen control, offline companion
- Natural phrasing: "can you open wifi", "turn on developer options", "switch off bluetooth", Hinglish ("wifi chalu karo"). Toggles, settings pages and apps are resolved with fuzzy matching; AI is never used for these.
- Toggles (Wi-Fi, Bluetooth, mobile data, hotspot, NFC, location, airplane, battery saver, auto-rotate, etc.) are driven through the Settings page by the Accessibility service using node actions (not gestures), so your touches don't cancel them.
- Developer options: unlock (Build number x7) and toggle; "set smallest width to 444" jumps straight to the field.
- Global actions: back, home, recents, notifications, quick settings, power menu, split screen, lock, screenshot. Plus tap/type/scroll/read screen, force stop, clear cache, play music, reminders.
- Offline companion: greetings, moods, jokes, facts, riddles, stories, maths, coin/dice, "my name is X". AI is used only for real questions or knowledge.
Limits: Accessibility must be enabled manually (Access screen); switch labels vary by OEM; Wi-Fi/Bluetooth cannot be toggled directly on Android 10+ without root.

## Smarter matching, screen awareness, AI Voice (latest)
- Speech clean-up: "wi-fi / why fi / wi fi" all become wifi, "d p i" -> dpi, "developer option(s)/dev options/developer mode" -> Developer options, "four four four" -> 444. The recogniser's other guesses are tried if the first isn't a command.
- Settings and apps are matched by sound and spelling, ignoring plurals and filler words ("bluetooth settings", "developer option"). Near-certain matches open directly, doubtful ones ask "Do you mean...?".
- "Find X" opens an app/setting, or offers a web search if nothing is found. "Where is X / how do I find X" and "what can you do" are answered offline.
- Leaving: "go back", "go home", "exit this screen" (Back), "close the app / exit" (Home; apps can't be killed without root).
- Screen awareness (Accessibility + on-device OCR): "what's on screen", "what can you see", "find the search bar", "tap search", "click Login". If an app exposes no text, a screenshot is read with on-device OCR.
- Gentle declines: no mention of keys or AI unless AI is on and set up.
- Settings > AI settings has two tabs: AI Chat and AI Voice (cloud text-to-speech with OpenAI, Groq, ElevenLabs or custom). Both are OFF by default; the offline voice is the fallback.

## Gestures, chains, stay-open, camera (latest)
- Gestures: long press / press and hold / tap and hold <thing>, double tap <thing>, swipe left/right/up/down, zoom in/out, select all / copy / paste / cut, scroll to top/bottom, press enter. "click it" repeats the last target.
- Chains: "open settings and search developer options", "open telegram and message demon hi", "send hi to demon on whatsapp", "turn off wifi and turn on bluetooth". In-app search and messaging find the search box/message box and Send button on their own. If a step fails, the assistant says which step it got stuck on and waits for your next instruction.
- Stay open between tasks (Settings > Stay open between tasks, on by default): after each task the window comes back and listens for the next one. Say ok, thanks, stop it or stop listening to close. Needs "Display over other apps" so the window can return over other apps.
- Camera: "take a picture / selfie" opens the camera and presses the shutter (selfie flips to the front camera and waits 1.5 s). With the camera already open, "take a picture" or "tap shutter" presses it.
- AI voice: FETCH MODELS and FETCH VOICES, and a Google (Gemini TTS) provider.

## Careful screen control (new)
- Taps only on an exact name; otherwise it searches the whole list, then asks "Do you mean X?" before touching anything.
- Several matches (toggles, same-named chats) -> it lists them and asks which; answer "the second one", "the top one", "the last".
- Ordinals and areas: "tap the second toggle", "long press the top right button", "click the last one".
- Relations: "click the stop button in front of Telegram", "... below Telegram", "what's right after that", "which button is above it".
- Short-term memory (last 5 things, ~5 minutes): "can you see the Demon chat?" then "click on it", "long press it", "delete it", "what's next to it".
- Scrolling: scroll left/right, "long scroll down", "scroll up 5 times", "keep scrolling down", "scroll until you see X".
- Switches: "toggle on", "turn it off", "enable <label>", "switch the second one on".
- Also: hide keyboard, refresh, next/previous page, "do it again", "type hello in the search box".
- AI voice: Gemini/OpenAI/ElevenLabs are streamed (speech starts on the first chunk); Groq/custom download first.

## Notifications, weather, typing (new)
- Needs Notification access. "Show all notifications" reads each one aloud; "read the second notification", "open the last notification", "reply to the first notification saying ok", "reply to Demon saying I'm busy" (uses the notification's own reply box), "clear notifications from Telegram", "did I get anything from YouTube", "what's Demon saying", "who needs my reply".
- "What's the weather (in Delhi / tomorrow)": Open-Meteo, no key; without a place it uses your network's rough location.
- "Type 123 / type hello" opens the search box or input itself when none is focused. "Type X in the search box" also works.
- "Click the third video / photo / item / last notification": ignores toolbar icons, picks real content.
- Gemini 3.x AI voice only: <chuckle> for laughs and IPA for Indian place names and acronyms.

## Search, play, install, notification follow-ups (new)
- "Search X on Instagram / Telegram / any app": opens that app and uses its own search box. "Search X" alone uses the search box of the app in front. The web is used only for "search X on Google / the web" (or when nothing on screen can search).
- "Play X on Namida / Glass Player / Mochi / Spotify": opens the app, searches X, plays the first match. "Play a random song on Namida": opens it and shuffles. "Play X on YouTube": searches YouTube and opens the first video. Naming an app means it is a music/video app.
- Settings > Default music app / Default video app: used when you say "play a song" or "play a video" without an app.
- "Install Instagram": opens the Play Store search, opens the app page and presses Install.
- Notifications: "any new notification" -> "7 notifications: 3 from Telegram, 2 from WhatsApp". Then "what's new from Telegram", "who sent them", "what do they say". If a person messaged you it asks "Do you want to reply to Demon?"; say yes, then what to say, and it sends it.
- "Notification history" opens Android's history page; "read my notification history" reads the assistant's own log (kept from when Notification access was granted).
- "Keep scrolling down", "long scroll", "scroll down 5 times" now stop only at the real end.

## Navigation & maps
- "Navigate to X", "take me to X with Waze / Google Maps / any nav app", "walking directions to X"
- "Find hotels / parks / schools / markets / pharmacies / petrol pumps near me" (or "near Connaught Place") – speaks the closest ones with distances and opens the map
- "How far is X from Y", "how long to reach X (walking / by bike)", "best route to X", "shortcut to X"
- Allow Location in the Access screen for exact results; otherwise the network's rough area is used.

## Messages by dictation
- "Send a message to Demon on Telegram" → asks "What should I say?" → sends what you say ("cancel" stops it).

## Scheduled tasks (Tasker-style)
- "Open YouTube every day at 10 AM", "news briefing every morning", "every morning except Sunday", "only on Sunday at 8 pm", "on weekdays / weekends", "tomorrow at 7 say good morning", "in 30 minutes turn off Wi-Fi", "on 25 December at 9 AM …"
- "Remind me to drink water every day at 11" is spoken aloud at that time.
- Manage: "what scheduled tasks do I have", "delete the news automation", "delete all automations", "pause / resume automations".
- "Keep the screen awake for the next 6 hours" / "stop keeping the screen awake" (notification with a Stop button).

## News & web answers
- "Any new news?", "latest news about cricket", "news briefing" → ~10 different headlines.
- With AI chat off, other questions are answered from the web (DuckDuckGo / Wikipedia).

## Tool calling (Needle 3) and cross-app jobs
- Sentences the fixed grammar doesn't know go to tool calling: Needle 3 on the phone (when the GitHub build downloaded it), else your AI provider. Several tool calls become one chain across apps.
- "Order biryani from Swiggy", "book a cab to the airport", "book a table at Barbeque Nation": opens the app, searches, picks the first match and stops before paying.
- Open-ended jobs ("do this in the apps: …") use your AI provider to read the screen and tap step by step. It always asks before anything that pays or confirms.

## Advanced access (optional)
- Settings → Advanced access: Auto / Off / Shizuku / Root. Used only when granted; otherwise everything falls back.
- With it: instant Wi-Fi / data / Bluetooth / airplane / NFC / location / dark mode switches, force stop and clear caches without opening Settings, "clear data of X" (asks first), "revoke location from X", "turn off animations", "close background apps", "restart the phone", "run command …" (asks first).
- Without it: "audit location permissions", "how much storage is left", "do not disturb until 7 am / for 2 hours" still work.

## Assistant trigger
- The app is registered as a digital assistant, so the power-button / corner-swipe gesture opens the small panel and listens. Choose Nothing Assistant under Settings → Apps → Default apps → Digital assistant app.
- Starting a song or video stops listening and closes the panel.

## Hybrid brain (Nov 18)
Order for every spoken request: Needle 3 (on the phone) -> your cloud AI (only if switched on; it also sees the recent chat and what is on screen) -> fixed grammar -> plain answer.
- Needle/cloud can plan several steps: "open Play Store, wait 10 seconds, search Telegram and install it", "turn on the flashlight, wait 10 seconds and turn it off", "take a picture and send it to X on WhatsApp".
- The grammar handles the same chains offline (wait N seconds, "turn it off", "install it"), and wins over an unsure Needle guess that understood less.
- Chat history is saved on the phone (45 min of context for follow-ups). Say "clear chat history" to wipe it.
- Calls: direct with Phone permission, else through Shizuku/root, else the dialer + auto-press Call.
- Web answers: follow-up aware ("and its value?"), ranks Wikipedia, DuckDuckGo and Bing snippets by your key words and numbers.
- On-screen matching: closest match is used directly (no "did you mean?" dead end); "change it to X" picks X on the open list.

## Nothing Assistant 1.1
- Routing tiers: (1) Kotlin intents and system APIs, (2) the Kotlin fast router for single taps/scrolls with fuzzy + synonym matching, (3) Needle 3 -> cloud AI -> grammar chain for multi-step or unclear requests, with the Screen Agent loop (GOAL / HIST / UI, max 10 steps, screen-change detection) for open-ended jobs.
- Guardian: taps on Pay, Send money, Transfer, Confirm order, Delete, Uninstall and similar always ask "Say confirm to tap ..." first.
- Play Store: "install X" / "update X" opens the right page, presses only that app's button, waits and reports progress; asks before updating an app that is already installed.
- Radio lists (like Default digital assistant app) are verified after the tap and retried like a finger if the choice didn't change.
- Follow-ups: "what about X", "tell me more", "say that again", "what did I ask" use the saved chat history.
- The recogniser's start/stop dings are muted for the whole listening turn and restored afterwards.
- Matcher: Jaro-Winkler, Levenshtein, a synonym table and a small trigram embedding stand in for a neural sentence embedder (no extra native library, so it can't clash with the voice engine).

## Smarter assistant (latest)
- **Summaries**: offline summariser used for web answers (AI chat off), "summarise this screen / my messages", and to squeeze old chat turns for the AI and Needle.
- **Memory**: a blackboard of what just happened (last screenshot, last app, last switch and its previous value) so "delete it", "undo that", "turn it back off", "did it work?" work without a model.
- **Self-learning skills**: plans from Needle 3 or your AI that worked are saved and replayed offline next time ("forget skills" clears them).
- **Messages**: "what's my latest SMS", "read my last 3 texts", "texts from Mom" (needs SMS access).
- **Screenshots**: "delete the screenshot you just took / latest screenshot" (Android asks once to allow the delete, unless Shizuku/root).
- **Default assistant**: one-tap button in Phone control access.

## Look and feel (latest)
- Settings now has sections: Voice (with language and speech recognition), AI settings, Appearance, Access and permissions (phone control, app permissions, Shizuku/root).
- Appearance: theme, Nothing / Liquid glass / Minimal glass, accent colour, dot blob, typing text, animations, battery saver.
- Dot-matrix icons, squishy press animation, dot blob while it listens/thinks/works, words typed as it speaks, animated dots on status lines.

## Latest round
- Dot blob is now a 3D liquid sphere: rotates, ripples, lit with a highlight, reacts to voice level; sweep while thinking, orbit ring while executing.
- Liquid Glass look: drifting soft light blobs behind the glass, diagonal sheen and brighter rim. Nothing and Minimal Glass unchanged.
- Plan guard: a tool call from Needle or the cloud AI must be backed by words in what you said (no more "set default assistant" turning into a Google update).
- Set default assistant to Google or any other app has its own command; Play Store waits are bounded.
- Follow-ups: "and X", "X too", "do it again", answers to "Which app?", he/she questions after web answers.
- Casual chat works without AI: chatter, moods, reactions and complaints get a conversational reply, never a web search; replies use the last turn ("why?", "really?", "explain").
- Web and AI answers are cleaned of HTML codes like &#x27;.

## Speech recognition choices (Voice settings > Recogniser)
- Auto: Google/system speech when the ROM has it, otherwise my own on-device recogniser (it downloads its model by itself the first time).
- Google / System, On-device Live (streaming Zipformer, words appear as you speak), On-device Accurate (Silero VAD + Moonshine), Two-pass (live words, then Moonshine re-reads for the final text).
- Models download once from the Voice page and then work with no internet. They run through sherpa-onnx, already in the app for the voice.

## Automatic permissions
- With Shizuku or root, permissions, overlay/settings/alarm/battery access, screen control and the default assistant are granted by themselves at start (switch and "Grant everything now" button on the Access page).
- "Set default assistant" uses the same route first and only opens settings if that isn't possible.

## Chat memory (ideas from PyBot, written in Kotlin)
- Remembers what you tell it on the phone only: "my favourite colour is blue", "I live in Pune", "I work as a nurse", things you like and hate. Ask "what's my favourite colour", "where do I live", "what do you know about me"; "forget what I told you" clears it.
- A hello in the middle of a chat is a check-in, not a fresh good-morning.

## Latest fixes
- Auto-grant now runs one permission at a time and writes progress down first, so an app restart caused by a permission change can't loop. The default assistant is no longer set at start-up, only when you ask.
- Offline answers from PyBot's knowledge (about 6,200 everyday questions) come before web search. PyBot is Apache-2.0.
- Blob: finer dots, much slower wave-like motion, smaller ripples.
- Default look for new installs: Dark, Nothing style, Red accent.
- Liquid Glass reworked to feel like iOS: clear body, bright edge on two corners, inner glow, floating shadow, colour blobs drifting behind.
- Speech: on-device decoder kept at full precision, quiet-mic gain, logging of what was heard. Marked beta.

## Round 3
- Blob: back to the original animation.
- Speech: the sherpa recogniser is gone. Vosk offline recognition replaces it (English India/US, Hindi; about 40 MB each, download in Voice settings). Auto uses Google speech when the ROM has it, else Vosk.
- Liquid Glass is now real frosted glass: the background is blurred live and each pane shows its own patch of it, with a smoked/frosted tint, bright top edge and soft shadow. Needs Android 12+ for the blur; older phones get the tint without blur.
- PyBot knowledge grew to about 7,400 answers.

## Round 4
- Speech: the app asks the phone's recogniser which languages it supports (Google if present) and sets en-US, else the phone language, else the first available, until you pick one. Voice settings shows what was detected, or walks you through installing Google's recogniser (Play Store page, Voice input settings, refresh). Vosk stays optional.
- Liquid Glass now uses the Haze library: the background lives in its own layer behind each screen and every pane blurs it live.
- Permission grants: fixed the Shizuku "process hasn't exited" error that made every grant step report failure.

## Round 5
- Liquid Glass: Haze effect now uses a transparent background colour (no fill), so only the blurred backdrop and the smoked tint show.
- Free AI: "KILO FREE" provider (api.kilo.ai gateway, model kilo-auto/free, no account or key, about 200 requests an hour). AI settings has a USE FREE AI button that turns AI chat on and puts it first. FETCH lists only the models Kilo marks free.
- Free online voices: "EDGE FREE" voice provider (Microsoft Edge Read Aloud, 350+ neural voices, no key). AI settings > AI Voice has USE FREE EDGE VOICES and FETCH VOICES (searchable). Falls back to the offline voice if the service fails.
- Phone voices: Voice page lists every voice the phone's speech engine has installed (auto-detected), with search, LOCAL / NEEDS INTERNET tags, a PLAY preview and AUTOMATIC.
- Live mode (Settings > Live mode): hands-free spoken conversation with transcript, pause/resume, tap to interrupt, typed messages, and the same commands and AI as the normal assistant.

## Round 6

- **Voice settings** is now a short list of pages: Speech recognition (with its own Offline languages page), Voices (phone voices, downloadable offline voices, online voices, speed) and Behaviour. Downloads live only inside the page they belong to.
- **Voice picker** (title + refresh, search, count, radio rows with name / gender / Multi tag, speaker preview, Done) is used for phone voices and for fetched online voices (Edge and other AI voice providers).
- **Languages on this phone**: only languages that are really downloaded are listed (Android 13+ on-device packs plus every Vosk model). Offline languages come from Vosk's online model list, so any language can be added.
- **Bilingual Vosk**: two models listen to the same audio and the more confident result wins (Settings: Understand two languages).
- **AI**: replies follow the voice's gender (detected from the Edge voice / speaker name, or set manually), including Hindi verb forms. New `power_control` tool (restart, shut down, recovery, bootloader); `run_shell` has full system access with a Guardian: harmless commands run, anything that deletes, resets or wipes asks first. Broader "restart / reboot / shut down" phrases (also Hinglish).
- **Screen vision**: for requests about the screen, and at every step of the screen agent, a screenshot is sent to the AI (toggle: AI sees the screen). "What's on my screen?" is answered from a screenshot.
- **Default assistant after restart**: re-applied at boot (BootReceiver, app start, accessibility connect) through WRITE_SECURE_SETTINGS (granted once by Shizuku/root) or Shizuku/root, only if you had chosen this app.
- **Speak to interrupt**: while a reply is spoken the microphone (echo-cancelled) watches for your voice; speaking over it stops the voice and listens.

## Round 7

- **AI agent** (`agent/AiAgent.kt`): for any job that needs the screen, the AI gets a numbered map of everything on screen plus a screenshot, picks one action at a time (tap by id/text/position, type, scroll, scroll-to-find, swipe, system buttons, open app, open settings page, search Settings, any intent, shell), checks whether the screen changed, and recovers (back, another route, Settings search). Never pays; asks before delete/reset. Used by `do_in_apps` and automatically when a normal tap/toggle/setting command fails.
- **Voice speed**: long replies from Edge and other file-based voices start after the first sentence while the rest is produced in the background; follow-up listening starts sooner.
- **Blob**: smoothed voice response and Siri-style aurora lights.
- **Defaults**: Kilo (free AI) and Edge (free voice) are switched on once automatically.
- **Window fix**: the panel no longer closes between tasks, and if the assistant ever listens with no window it brings the panel back or stops listening.
- Vosk catalog also lists the more accurate big models.

## Round 8
- **Blob** follows the voice: deep sounds swell the lower half, high sounds the top; it turns only as fast as you speak (`audio/VoiceBands.kt`).
- **Window**: `service/WindowAnchor.kt` keeps a 1-pixel invisible window while the assistant works so the panel can always reopen; follow-up listening never starts without a visible panel.
- **AI agent**: retries, longer timeout and real error messages; screenshot only when needed to save rate limit.
- **Routing**: with an AI on, anything longer than a short clear command is planned by the AI first; Needle 3 and the fixed grammar remain the offline fallback.

## Round 9
- **Online-first speech**: with internet, Auto uses Google's online recogniser (best accuracy, takes a second language via EXTRA_ADDITIONAL_LANGUAGES). Offline: Google's downloaded language if present, else Vosk. A network failure mid-turn falls back to offline for the same turn. "Offline only" toggle forces on-device.
- **Bilingual**: second-language chooser (Auto / None / any); a retry after "didn't catch that" listens in the other language.
- **Detection**: installed Google offline languages are read from three routes (speech service, on-device recogniser, default) and merged, cached and shown.
- **UI**: Voice → Speech recognition now has separate Google and Vosk sections.

## Round 10
- Google recognition now tries every route to the recogniser (Google speech service by name, on-device recogniser, phone default) and moves to the next if one fails; offline turns that Google can't do fall to Vosk. Each step is written to the log under ASR.
- ADD / MANAGE opens Google's voice settings (offline speech packs), not the default assistant page.
- Workflow `.github/workflows/build.yml` now includes the SDK 37 platform path fix.

## Round 11
- Google online recognition answered in English only: Google's recogniser ignores the chosen language unless `android.speech.extra.EXTRA_ADDITIONAL_LANGUAGES` is sent (even empty). It is now always sent (correct key), plus the short spelling, plus Android 14+ language detection limited to the chosen languages when two are on.

## Round 12
- From the device log: the speech service found by name failed often (errors 13, 11, 3) while the phone's default recogniser heard Hindi correctly. The default is now tried first, and the route that last gave an answer is remembered and tried first next time.

## Round 13: welcome, answers, quick answers, stability
- Welcome setup on first launch: name, microphone, alerts, overlay, accessibility and default assistant, one step at a time, each skippable, with live "allowed" status that refreshes when you return from system settings. Updating users skip it.
- After every spoken answer the card stays on screen: COPY, SHARE, SAY AGAIN, and follow-ups (tell me more, simpler, shorter, in Hindi). A SPEAK AGAIN button appears after a result or failure.
- Idle screen: greeting by time of day, four tappable example commands that change through the day, and a box to type a request.
- New instant offline answers: unit conversion (length, weight, volume, temperature), dice, random number between two numbers, days until a date.
- Crashes are written to the log before the app closes.

## Round 14: faster planning, redesigned setup
- Fast mode for the planner and the screen agent: Thinking is turned off for these calls, replies are capped short, and the wait is 14 s instead of 30 to 75 s, so a slow model no longer holds a request for a long time. The cloud plan is also abandoned in favour of the on-phone plan if the model does not answer.
- The screen agent can send up to 4 safe steps in one reply (for example open an app, then tap a label, then type), so there are fewer AI round trips. It looks again after any step that fails or changes nothing.
- The agent waits less after each tap (it polls the screen every 0.12 s), takes screenshots only when the screen is sparse or the last step changed nothing, and sends them smaller. Password fields are never read out to the AI (idea taken from the AndroidHarness assistant).
- Setup redesigned: animated pixel-art picture for every step, segmented progress bar, fades between steps, ALLOWED / NOT YET / REQUIRED chips, and a summary of what is on at the end.
- New idle suggestions: summarize this screen, explain what's on my screen, help me reply to this message.

## Round 15 — Whisper hearing, memory, premium icons
- **Whisper speech recognition** (Groq, free key): records the sentence, finds the end by silence, sends one small WAV. Far more accurate for accents, Hinglish and names. Falls back to the normal recognisers for that same turn if the network, key or rate limit fails, and rests for a minute. Settings → Voice → Speech recognition → Whisper.
- **Memory that grows**: the assistant keeps lasting facts you tell it ("my sister is Riya", "I'm vegetarian"), explicit "remember that…" notes, and the apps you open most. A short ranked block goes into the AI's instructions; names also feed Whisper's vocabulary. Say "what do you know about me", "forget …", "forget everything about me". Persona page → Memory lets you switch it off, remove items or clear all. Stored only on the phone.
- **Edge voice retries** for 429, 5xx and empty audio, with a short back-off.
- **New icons**: stroke icons from the Lucide family (same as AndroidHarness) replace the dot icons. They draw themselves on stroke by stroke, and the welcome icons breathe and glow. Each setting and page has its own icon.

## Round 16 — Memory files, task blob, synonyms, honest switches
- **Memory files** (AI settings → Memory files): a read-only view of what the assistant has saved. The AI decides what to keep, silently. Stays on the phone.
- **Task blob**: a small dot blob stays on screen the whole time a task runs. Tap = stop now (nothing reopens). Hold = it pauses and listens. Drag it anywhere. It is an accessibility overlay of our own app, so screen reading ignores it; it hides for the instant of a screenshot/OCR, and steps aside when a tap is about to land under it.
- **Synonyms (no AI)**: ~50 groups (dark mode/theme, screen/display timeout, auto-rotate/rotation, hotspot/tethering, airplane/flight mode, DND/silent, brightness, refresh rate…) used by every label search and by fuzzy scoring.
- **Honest switches**: finds what the control really is — a switch in the row, a row that opens a page with the switch, or a row that opens a list with On/Off — acts on that, re-reads the state, retries with a real tap on the switch, and reports failure instead of "done" when it didn't change. The screen agent now sees each switch named after its row.
- **Faster looks**: screen reads are shared for a tenth of a second during polling and refreshed after every action.

## Round 17 — Blob, "no" means try again, listening only when it matters
- **Blob**: tap stops the job. Hold pauses it and listens: say "forget it", "drop it" or "don't do this" to end it, "do this instead …" to replace it, or stay silent and it carries on.
- **Saying "no" to "did you mean…?"** now tries another way: the rejected item is skipped, the search goes deeper, and the screen agent is asked to find the right one. A wrong contact guess asks who you meant.
- **Smart listening**: after finished one-shot jobs (switches, volume, timers, calls, playback…) the mic stays closed; it reopens when I asked a question, after a step that usually has a next one (an app just opened), and after answers that invite a reply. Quick facts don't reopen it.
- Memory is read-only in the app.

## Round 18 — Cleaner, calmer, in Nothing's font
- **Voice Match and the wake word are gone**, along with their setup page, service, permission, stored files and settings. Old data left by earlier versions is deleted on first start.
- **No more cut-off answers**: the listening window waits until the answer has finished being spoken (including the moment before sound starts), and interrupt-by-speaking is stricter so the assistant's own voice no longer stops itself.
- **Smarter auto-listening**: the window stays closed with the screen off or locked, during calls and ringing, while music plays (unless I asked something), and after three unanswered windows in a row. It opens when I ask a question or live listening is on.
- **Nothing's font**: the app uses the NType font from the phone when Nothing OS has it, or a file placed in app/src/main/assets/fonts/ whose name contains "ntype". Otherwise the usual fonts stay.
- **Wider memory**: it also notices when you are most active, weekday and weekend habits, what you use the phone for most, the people you reach most, and what you keep looking up.
- **Faster, lighter**: memory writes are batched into one disk write instead of one per note.

## Round 19 — NType 82 fonts, personal idle suggestions
- **Nothing's NType 82 is now inside the app** (Regular, Mono, Headline). Regular is the text font, Mono is for small labels, Headline is for the spoken reply, answer cards, the live screen and the voice picker title. Typed text uses it too. Hindi and other scripts the font doesn't hold use the phone's normal font automatically.
- **Idle suggestions fit you**: the "TRY" chips now include your most-opened apps and the people you reach most, mixed with the usual examples.

## Round 20 — Build fix and speed
- **Build fix**: older uploads left the retired wake-word files (WakeService, WakeSetup, WakeVoice, Voiceprint) in the repository, and they no longer compile. The build workflow now deletes them before compiling. You can also delete those four files by hand.
- **Quicker end of speech**: short commands are sent to Whisper after 0.65 s of silence (0.85 s for longer sentences); Google's recogniser is asked to finish after 1.0 s instead of 1.3 s.
- **AI connection pre-warm**: when the mic opens, the app already connects to the AI provider (no AI usage), so the first request does not wait for the secure handshake.
- **Shorter idle waits** before follow-up listening and before the action starts while a spoken status begins.

## Round 21 — Modes access, Auto keep-listening
- **Modes access**: the assistant now shows up under Modes access (Do Not Disturb access) in system settings; it was missing because the permission was not declared. The Access page row is renamed to match, "modes access" is understood as a setting name, and Grant everything (root/Shizuku) turns it on too.
- **Keep listening: AUTO / ALWAYS / OFF** (Settings → Voice and replies). Auto is the default and needs no switching on:
  - it opens the mic after a question, in a conversation that is under way, or after an answer that invites a reply; not after a finished one-shot job or a quick fact;
  - it stays closed with the screen off or locked, during calls, over music, and after three unanswered windows in a row;
  - **it learns**: it keeps score of whether you actually answer each kind of window (question, conversation, finished task, plain answer) and each time of day. Kinds you keep ignoring stop opening, with an occasional retry in case habits change; questions always get a window.
  - Always reopens after every answer or task (still not with the screen off or locked, or in a call). Off opens the mic only when you start it. Anyone who had Keep listening off before stays on Off.

## Round 22 — Web search that reads, real screen summaries, word-by-word typing
- **Web search reads the web for you.** "Search X", "search the web for X", "look up X" no longer open a browser. The assistant searches, reads the best pages, and answers in a few sentences (written by the AI when it is on, otherwise by the offline summariser). The window lists the sources under the answer; tap one to open it. "Tell me more" carries on from the pages it read. The mic is not reopened after a web answer, so the sources stay readable.
- **Google only when you say so**: "search X on Google", "google X", "search this on Google" (after a result), "open this in the browser", or the SEARCH ON GOOGLE button under the answer.
- **Summarize this screen** now says what the screen is, as a person would: which app, what kind of page, what it is about, the latest messages in a chat, the numbers that matter. Clock, battery, buttons and menus are left out. With AI on, the cleaned screen text (or a picture when the text is sparse) goes to the AI for a spoken summary; without AI an offline writer covers chats, articles, settings pages, mail, video/shopping apps and lists. More ways to ask: "what's this screen about", "give me a quick summary of this page".
- **Typing animation is word by word**: each word fades in, longer words and commas or full stops take a beat longer, the whole text is laid out from the start so nothing jumps, and it never takes more than nine seconds.
- **Auto Keep listening is smarter**: it stays closed after you typed (you are at the keyboard); with headphones or Bluetooth connected it is more willing to listen; two answered windows in a row mean the conversation is alive, so it keeps going; web answers are left on screen.

## Round 23 — Work with the results
- **Open or read a numbered result**: after a web answer say "open the second result" (opens it in the browser) or "read the first one" / "summarise the third one" (the assistant reads that page and tells you what it says, right in the window). Works for results one to five.
- **Copy / share the answer by voice**: "copy that", "share this".
- **Faster web search**: the two best pages are read while the quick answer is still being looked up, instead of one after the other. Typing a request also wakes the AI connection ahead of time.
- Web searches feed the "keeps looking up" interests the same way other searches do.

## Round 24 — Instant simple tasks, tidy lists
- **Simple commands no longer wait for an AI.** A command the built-in grammar understands ("set screen timeout to 30 minutes", "turn on Bluetooth", "volume 40") now runs immediately, whatever its length (up to 14 words). Before, with the AI on, anything over five words was sent to the cloud planner first, together with a screenshot, which cost seconds and sometimes turned a one-step job into a long screen-agent hunt.
- **Planning is a race**: when a request does need planning, Needle 3 on the phone and the cloud AI start together and the first good plan wins; a slow network no longer holds back the phone. The cloud wait is 7 s instead of 9 s, and "screen timeout / brightness / lock…" no longer triggers a screenshot upload.
- **News is a list**: top stories appear as numbered rows (headline, then the outlet), tap to open; only the first four are read out. The same list view is used under the answer card.
- **Long answers read like text**: past a few lines the reply is smaller and left-aligned instead of a big centred block.

## Round 25 — readable answers, window stays open, cleaner voice
- The panel no longer closes while the assistant is still speaking. It waits for the voice to finish (up to 4 min), then stays open to read: 1 min for web answers and lists, longer replies scale with their length.
- New reading layout (`ReadingView`): long answers become headings, bullet points, numbered points (01, 02…) and short paragraphs, left-aligned. "Title: description" points get the title first. Used in the overlay panel, the main screen and the answer card.
- The overlay panel now shows news and result lists as tidy rows with the outlet as a label, plus a "FROM …" line under web answers.
- Voice: every engine now gets cleaned text (no markdown or symbols) with a pause between lines. News is read as "First: headline. Reported by Outlet."
- Retired wake files are shipped as empty stubs so an upload over an old repo can't break the build.

## Round 26 — settings map, device-aware AI, live bubble
- **Settings map** (`action/SettingsMap.kt`): 270 Settings entries for Android 16 / Nothing OS with the names people use (Network, Connected devices, Apps and special access, Notifications, Battery, Sound incl. "Pin media player", Display, Wallpaper, Accessibility, Security & privacy, Location, Safety, Accounts, Digital Wellbeing, System incl. Developer options, About phone). Controls (switches, choices) are brought into view, never pressed, unless you ask to change them.
- **"Open <setting>" has no AI wait any more.** The controller recognises a settings request and the agent follows the map: open the nearest page by intent, tap down the labels, and if this phone words a menu differently, fall back to Settings' own search and tap the result. Only if that fails does the AI take over, and it is handed the likely routes.
- **Device-aware AI:** every AI call now carries the phone name, model, Nothing OS, Android version/API and build (`ai/DeviceInfo.kt`), so paths, menu names and shell commands are for this device.
- **Live progress:** while a job runs through other screens the big window steps aside, and the bubble shows a live caption ("2 · Tapping Sound & vibration…", "Thinking about the next step…"). The window returns with the result.
- **Honest endings:** a job that can't finish says so plainly and says where it got to, instead of reading out raw step ids. Time cap 150 s, 22 steps.
- Fixed: the agent's `intent` action never worked (the action name and the intent name shared one key); it now uses `intent_action`.

## Round 27 — question or command, and a more human voice
- **Question vs command** (`intent/Ask.kt`, no model, microseconds): "does CMF support a separate control panel?" no longer opens the control panel. A question never runs a phone action; it goes to the answer path (offline answers, web, AI if on). Read-only answers still work as before ("what time is it", "is Bluetooth on", "what's on my screen"). Polite requests are commands ("can you open…", "could you please…", "I want you to…"). "do not disturb", "how about some music" are not questions.
- A question the grammar knows nothing about skips the planner and screen agent and is answered straight away, so questions got faster.
- The loose "notification panel / control panel" matches now only fire on short sentences.
- **More human, offline too** (`ai/Humanize.kt`): stock lines vary and never repeat back to back ("Opening X." / "Sure, opening X." / "On it…" / "Here's X."; "Done." / "All set." / "Sorted."), failures own up naturally ("Hmm, I couldn't find an app called X. Is it installed?"), and Hinglish requests get Hinglish replies in the voice's gender.

## Round 28 — no more wrong plans learned
From a real log: "set screen time how to 15 seconds" (a mishearing of "time out") became a 15-second TIMER, was saved as a shortcut, and was then replayed for "set display time out to 15 seconds".
- "display time out", "screen time how to", "backlight timeout", "screen sleep time" are all the screen-timeout setting now.
- Plans from Needle or the cloud AI must be backed by words you said: a timer needs "timer/countdown", an alarm needs "alarm/wake", plus flashlight, volume, brightness, DND, rotation, reminder checks. Needle must now be at least 60% sure (was 45%).
- Saved shortcuts are checked when saved and when replayed, and old wrong ones are removed at start-up. If you ask nearly the same thing again within 2.5 minutes, the shortcut behind the last attempt is dropped and not learned again for an hour.
- The offline Q&A file (`app/src/main/assets/pybot_kb.json.gz`, 2.2 MB) was missing from the build in the log; it now fails quietly with a clear one-line note instead of a stack trace.

## Round 29 — chat-style mini window
- The small window is now a smoked-glass **chat card** above one rounded **input pill** (new `ui/ChatPanel.kt`; `PanelScreen` just hosts it).
- Pill: mic button · "Ask anything…" text box · send button. While you speak it shows "Listening" (or the words as they are recognised) and the mic pulses with your voice; while the assistant works it becomes a spinner pill: "Thinking", then the live step ("Opening Settings…").
- Send turns into a stop button during listening / thinking / working.
- Card: grab handle (drag down to close), your words as a blue chip with a speaker button (silences the voice), the reply (points and topics via the reading view, news as story rows, plain text fading at the edges), and an action row: read aloud · copy (tick shows) · retry · 👍 👎.
- Short task results show as one line ("Opening Play Store…"); failures show a calm line with a "Why?" link that explains.
- Tapping the text box stops listening and keeps the window open like a chat; the mic button goes back to voice mode. The last answer stays on the card between turns.
- Animations: card fades and slides in with a spring and resizes smoothly, pill slides up on open, pill content cross-fades between typing / listening / thinking.
- Icons are drawn in code (no icon library). The full app screen is unchanged.
- Round 29 fix: missing `animateFloat` import in ChatPanel.kt (the only build error).

## Round 30 — "open display time out settings"
- A named setting that the settings map knows as a deeper option (like Display › Screen timeout, which no direct intent opens) now goes straight to the route instead of a loose "Did you mean…?" question.
- "time out" / "time-out" is read as "timeout" in the settings map.
