# Nothing Assistant: feature reference

Everything below works without root unless it says otherwise. When a permission is missing the assistant says so and
opens the exact Android page. Grant access under **Settings → Phone control access**.

## 1. Understanding a request

Requests go through one pipeline, fastest and most certain first:

1. **Settings map**: about 400 Android settings pages and switches, found by name, synonym or sound (offline).
2. **Skills**: plans that worked before are replayed instantly.
3. **Fixed grammar** (tier 1 and 2): apps, toggles, calls, volume, timers, calendar, checklists, navigation and so on.
4. **Tool calling**: Needle 3 on the phone, raced against your cloud AI when one is switched on.
5. **Screen agent**: for jobs that need several taps across apps, it reads the screen, picks one action, checks it, repeats.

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
| battery, time, date, storage, RAM, network status | Read-outs |
| weather (here or any city) | Open-Meteo, no key |
| news briefing, latest news about X | About ten headlines |
| navigate to X, near me, how far, how long | Maps / Waze, spoken results |
| take a picture, selfie | Opens the camera and presses the shutter |
| screenshot, delete the last screenshot | Takes it / deletes it (Android asks once) |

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
- Text recognition (on-device OCR) is used when an app exposes no accessibility text.
- Anything that pays, deletes or confirms asks first.
- A small blob stays on screen during a task: tap to stop, hold to pause and speak.

## 5. Settings by name

"Open display timeout settings", "turn on developer options", "set screen timeout to 30 seconds", "where is the hotspot setting".
Synonyms are built in (dark mode / theme, screen / display timeout, airplane / flight mode, hotspot / tethering and about 50 more).
Switches are found whatever they really are (a switch in the row, a page with a switch, a list of options), then re-read to confirm.

## 6. Voice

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

## 7. Conversation, memory and AI

- Casual chat and everyday questions are answered offline (small talk, jokes, maths, about 6,000 hand-written answers).
- Optional AI chat (Settings → AI settings): Kilo free gateway, Gemini, Groq, OpenRouter, OpenAI, Anthropic or any OpenAI-compatible
  address. Nothing is sent unless it is switched on.
- Chat history is kept on the phone for follow-ups. **Memory files** shows, read-only, what the assistant chose to save.
- Persona presets, replies that match the voice's gender, Hinglish support.

## 8. Notifications and messages

"Any new notification", "what's new from Telegram", "read the second one", "reply to Rahul saying I'm busy", "latest SMS", "texts from Mom",
notification history. Needs Notification access (and SMS permission for texts).

## 9. Advanced access (optional)

Settings → Advanced access: Auto / Off / Shizuku / Root. When granted: instant Wi-Fi, data, Bluetooth, airplane, NFC and location
switches, force stop, clear cache or data, revoke a permission, grant all permissions automatically, restart and power controls.
Without it everything falls back to the normal methods.

## 10. Look and feel

Nothing theme (dark, red accent by default), NType 82 font, dot-matrix listening blob, a chat-style mini window with animated
listening, working and success states, and an optional Liquid Glass look. Appearance has Nothing, Minimal Glass and Liquid Glass.

## Not included on purpose

Factory reset, password reset and other data-destroying admin policies; silent screenshots; reading other apps' private data.
Wi-Fi, Bluetooth and mobile data can only be switched directly with Shizuku or root (Android blocks apps from doing it since Android 10).
