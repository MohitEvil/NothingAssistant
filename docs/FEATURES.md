# Nothing Assistant: feature reference

Everything below works without root unless it says otherwise. When a permission is missing the assistant says so and
opens the exact Android page. Grant access under **Settings → Phone control access**.

## 1. Understanding a request

Requests go through one pipeline, fastest and most certain first:

1. **Settings map**: about 400 Android settings pages and switches, found by name, synonym or sound (offline).
2. **Skills**: plans that worked before are replayed instantly.
3. **Fixed grammar** (tier 1 and 2): apps, toggles, calls, volume, timers, calendar, checklists, navigation and so on.
4. **Tool calling**: Needle 3 on the phone, raced against your cloud AI when one is switched on.
5. **Screen agent**: for jobs that need several steps across apps (needs a cloud AI). See section 5.

Matching is fuzzy (spelling and sound). If the match is not exact it asks "Do you mean …?" and only acts after a yes.
Saying "no" makes it look deeper instead of giving up. Questions and commands are told apart before anything runs.

## 2. Everyday commands

| Say | Result |
|---|---|
| open / launch an app, open a website | Opens it |
| flashlight, brightness, volume, mute, do not disturb, sound modes | Direct controls |
| timer, alarm, reminders | Clock app / spoken reminder |
| call or text a contact | Fuzzy contact match, always confirmed |
| play / pause / next / previous, play X on a music app | Media keys and in-app search |
| enable / disable an app ("enable Chrome in settings") | Finds disabled apps too; checked afterwards. Disabling asks first |
| battery, time, date, storage, RAM, network status | Read-outs |
| weather (here or any city) | Open-Meteo, with wttr.in as a backup; no key. Or read from your phone's weather app |
| news briefing, latest news about X | About ten headlines |
| navigate to X, near me, how far, how long | Maps / Waze, spoken results |
| take a picture, selfie | Opens the camera and presses the shutter |
| screenshot, delete the last screenshot | Takes it / deletes it (Android asks once) |
| neeche scroll karo, wapas jao, home jao, search pe click karo | The same screen actions, asked in Hinglish |

**Your own shortcuts.** "When I say good night, turn off Wi-Fi and set an alarm for 7", or "create a routine called work: turn on
do not disturb". Say the name (or "run good night") to use it, "show my shortcuts" to hear them, "delete the shortcut good night"
to remove one. A shortcut goes through the same safety checks as anything else you say.

### Weather, and how you like things looked up

- **Where you are.** With Location allowed it uses the phone's position (it asks the first time). Without it, the town is guessed
  from your internet connection, and the answer says so. With no network, a reading from the last six hours is given with its time.
- **Your rule sticks.** "Whenever I ask for weather, use the Weather app", or in Hinglish "jab bhi main mausam puchu to weather app
  kholo". The app is opened, its screen is read and the answer is spoken (needs Accessibility). If the numbers can't be picked
  out and your AI is set up, the words on that screen are given to it to read. "Use the weather service" switches back.
  A place you name ("weather in Pune") and tomorrow's forecast come from the weather service.
- **Corrections.** "Check it on the weather app", "google it" or "that's not accurate" looks the last question up again another way.
- **No guessing.** For scores, prices, headlines and "latest" questions, the AI answers only from pages fetched at that moment.

## 3. Scheduling, reminders and checklists

- **Calendar events**: "schedule a meeting with Rahul tomorrow at 5 pm", "add an event dentist on Friday 10 am". Added directly to
  your calendar with a 10-minute reminder (needs Calendar permission, otherwise a pre-filled Calendar screen opens).
- **Reminders**: "remind me to drink water every day at 11" is spoken aloud at that time.
- **Scheduled tasks**: "open YouTube every day at 10", "news briefing every morning except Sunday", "in 30 minutes turn off Wi-Fi".
  Manage with "what scheduled tasks do I have", "delete the news automation", "pause automations".
- **Checklists** (stored on the phone): "make a packing checklist", "add milk to my shopping list", "what's left on my packing list",
  "tick off milk", "untick milk", "remove milk from shopping", "clear done items", "show my lists", "delete my packing list" (asks first).
  With no list name it uses a default **To-do** list.

## 4. Phone control (accessibility)

- Taps, long presses, double taps, scrolling (until the real end, or until an item appears), typing, switches, global actions
  (back, home, recents, notifications, quick settings, power menu, split screen, lock, screenshot).
- **Verified taps**: after each tap it checks that the screen or the switch state really changed. If nothing changed it says
  "I tapped X, but I couldn't see anything change, so I'm not sure it worked".
- **Event-driven timing**: waits end when the screen reacts and goes quiet, not after a fixed sleep. A fast screen is followed in
  roughly a tenth of a second, a slow one is waited for, never longer than the old fixed delay.
- Duplicate matches are ranked (clickable, enabled, not an input field) and, when still unclear, it asks "the second one?".
- Relations and memory: "the stop button in front of Telegram", "click the last one", "click it".
- **By place:** "play the third video", "open the second result", "play first video on YouTube". Only real content is counted
  (not toolbars, chips, ads or bottom bars), and it scrolls on when there aren't enough on screen.
- Text recognition (on-device OCR) is used when an app exposes no accessibility text.
- A small companion stays on screen during a task: tap to stop, hold to pause and speak. It acts out what is happening:
  thinking, typing, scrolling, tapping, opening an app, and at the end a jump with confetti, or a droop if it didn't work.
- **Live steps.** A card beside it shows what you asked, the time so far, the last steps with how long each took and the
  one happening now. It never takes touches, and can be shortened under Appearance.

### Steps looked up online

- For an order that changes something on the phone, short instructions are asked for your phone model and Android version:
  from your own AI (when set up), a free keyless one and a web search, all at once. The first usable answer wins.
- They are followed on screen directly: find the name, scroll if needed, press it. A level your phone doesn't have is skipped.
- Only "open", "tap" and "turn on / off" are read from a guide. Steps that erase, reset, delete, uninstall or sign out are
  refused unless you asked for that, payment steps always, and it stops at a PIN or password.
- App on/off and Developer options are read back from the phone to confirm they really changed, and a guide that worked is
  kept for next time. For other jobs it tells you the path it took so you can check.
- With AI off this is how unfamiliar tasks get done. With AI on it goes first, and the AI takes over if it gets stuck.
- Only the request and the phone model are sent, never the screen, chats or memory. The free service and the search engine
  may keep what they receive. Switch: **Settings → Look up steps online**.

## 5. Long jobs

- **Acts while the AI is writing.** Each move is carried out as soon as it arrives. One that fails stops the rest, and the screen is
  read again. Providers that cannot stream are used the ordinary way.
- **Plan and notes.** The job is split into parts; prices, names and results are noted so they survive leaving a screen.
- **Several moves at a time** when the next steps are predictable, each one waiting for its button to appear.
- **Looks before it presses.** If the screen changed while it was thinking, nothing is pressed and it reads the screen again.
- **Whole lists** are read in one go, for comparing and finding.
- **No going in circles.** A move that changed nothing is not repeated endlessly; it is told to take another way, and it stops
  when several turns in a row get nowhere.
- **Tell it what you see.** After a stall, "you can see it right there, it's called …" carries the job on with that tip.
- **Careful with the free allowance.** It stops at once on a rate limit, and doesn't send pictures to models that only read text.
- **Checks before saying done.** If the last move changed nothing, it looks again before reporting success.
- **Several tasks in one request** are done in order, and each is reported, even when one of them cannot be done.
- **Tips per app.** It may note how an app works (where a button hides) and use that the next time that app is in front. The notes
  show under Memory files.
- **Asks you** when it cannot choose (which contact, which size) and continues with your answer.
- **Your part stays yours.** Passwords, OTPs and captchas are handed to you; say "continue" afterwards.
- **Pause, add, continue.** Hold the blob and say "also …" to add to the job. After a stop, "continue" carries on from where it was.
- **Emergency stop.** Press volume down twice quickly while a job is running.
- **Faster the next time.** A simple job that worked is saved on the phone and replayed without the AI. Jobs that send, delete,
  call, order or answer a question are never replayed. "Forget skills" clears the saved ones.
- **Limits.** It never presses pay, buy, order or send-money buttons. It asks before deleting or resetting, before sending
  or calling when you did not ask for that, before a second send in the same job, and before pressing "OK" in a dialog about
  deleting or paying. "Don't send" and "mat bhejna" are respected, and it will not press Enter in a chat unless you asked to send.
  Button names are recognised in English and Hindi. Only your own words count as permission, never text found on a screen.
- **What the AI gets to see.** Card, ID and account numbers, one-time codes and secret keys are blanked from screen text before it
  is sent. Banking, payment, password and authenticator apps are never sent as pictures.

### Show me how

"Show me how to turn on hotspot", "guide me through changing the ringtone", "wallpaper kaise badle". A red ring marks what to press,
the step is spoken, and **you** do the tapping: it never presses anything in this mode. When you need to scroll, an arrow says which
way. Settings pages work offline from the settings map; other things need a cloud AI. Tap the blob or press volume down twice to stop.

The mini window also has a **Do it / Show me** switch. With **Show me** on, anything that would press or change something is
pointed out instead; requests that only read something to you work as usual. It starts switched off every time.

### Activity

**Settings → Activity** lists the last 40 tasks that worked through other apps, by day: whether each finished, failed, was stopped
or is waiting for you, and every step with its time. **Run again** repeats a request and **Copy** copies its steps. The list stays
on the phone, long numbers and codes are blanked, and you can clear it or stop keeping it.

## 6. Settings by name

"Open display timeout settings", "turn on developer options", "set screen timeout to 30 seconds", "where is the hotspot setting".
Synonyms are built in (dark mode / theme, screen / display timeout, airplane / flight mode, hotspot / tethering and about 50 more).
Switches are found whatever they really are (a switch in the row, a page with a switch, a list of options), then re-read to confirm.

## 7. Voice

- **Speech recognition**: Google online (best accuracy, bilingual), Google on-device, Whisper through Groq, Vosk offline. Installed
  languages are detected and listed.
- **Voices**: phone voices, offline neural voices (sherpa-onnx: Supertonic, Kokoro, custom Piper), Edge online voices (350+),
  and AI voices (Gemini, OpenAI, ElevenLabs, custom).
- **Fast speech**: a reply is cut into a short first piece and larger chunks that are synthesised in parallel; the next chunk is
  loaded before the current one ends, so there are no gaps.
- **Language-aware Edge voices**: each chunk's language is detected (Hindi, Bengali, Tamil, Arabic, Japanese, Spanish, French, German
  and more; Hinglish uses an Indian English voice) and spoken in a voice of that language with the same gender as the one you picked.
  Turn it off under Voice → Behaviour → "Match the voice to the language".
- Speak over the assistant to interrupt it. Long answers are laid out as short points when read on screen.

## 8. Conversation, memory and AI

- Casual chat and everyday questions are answered offline (small talk, jokes, maths, about 6,000 hand-written answers).
- Optional AI chat (Settings → AI settings): Kilo free gateway, Gemini, Groq, OpenRouter, OpenAI, Anthropic or any OpenAI-compatible
  address. Your own provider is only used when switched on (step lookup, above, has its own switch).
- Chat history is kept on the phone for follow-ups. **Memory files** shows, read-only, what the assistant chose to save.
- Persona presets, replies that match the voice's gender, Hinglish support.

## 9. Notifications and messages

"Any new notification", "what's new from Telegram", "read the second one", "reply to Rahul saying I'm busy", "latest SMS", "texts from Mom",
notification history. Needs Notification access (and SMS permission for texts).

## 10. Advanced access (optional)

Settings → Advanced access: Auto / Off / Shizuku / Root. When granted: instant Wi-Fi, data, Bluetooth, airplane, NFC and location
switches, force stop, clear cache or data, revoke a permission, grant all permissions automatically, restart and power controls.
Without it everything falls back to the normal methods.

## 11. Look and feel

Nothing theme (dark, red accent by default), NType 82 font, a chat-style mini window with animated listening, working and
success states, and an optional Liquid Glass look. Appearance has Nothing, Minimal Glass and Liquid Glass.

- **Companion:** a glossy little character with moods, used on the floating button, the task overlay and the app's windows.
  Switch it off under Appearance to get the dot blob and rings instead.
- **Dark surfaces:** Graphite (soft layers, the default) or True black.
- **Accents:** Nothing red, amber, mint, blue, white, ember and violet. The companion follows it.
- **One colour per state** everywhere: green for done, amber for waiting on you, pink-red for failed, blue for thinking.
- **Yes / no questions** show a 30 second ring. No answer counts as "no".
- **In the mini window:** things to try when it is empty, **Insert** to write an answer into the text box of the app underneath
  (copied instead if there is none), and **Copy report** on a failure, with numbers and keys blanked, for a bug report.

## Not included on purpose

Factory reset, password reset and other data-destroying admin policies; silent screenshots; reading other apps' private data.
Wi-Fi, Bluetooth and mobile data can only be switched directly with Shizuku or root (Android blocks apps from doing it since Android 10).
