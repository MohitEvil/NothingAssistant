# Nothing Assistant

A voice assistant for Android that looks and feels like Nothing OS. Talk to it, type to it, or press the power button:
it opens apps, changes settings, controls other apps through the screen, manages your calendar and checklists, answers
questions and speaks back in a voice that matches the language.

Built for the CMF Phone 1 (Nothing OS 4, Android 16). Works on any Android 10+ phone. Kotlin, Jetpack Compose. No root and no PC needed.

## Highlights

- **Fast.** Short commands run from an offline grammar in a fraction of a second. Screen control waits for the screen to react
  (accessibility events) instead of sleeping a fixed time, and speech starts after the first short chunk while the rest is prepared in parallel.
- **Acts while it thinks.** On long jobs each move runs the moment the AI has written it, without waiting for the rest of the reply.
- **Looks up the steps.** For a phone job like "set the refresh rate to 120 Hz", it gets a short tap-by-tap guide for your exact
  phone and Android version and follows it in seconds, with or without an AI set up.
- **Show me how.** It can teach instead of doing: a red ring marks the button to press and you do the tapping.
- **See what it is doing.** A small card shows each step and how long it took; the Activity page keeps the recent tasks.
- **Long jobs.** "Compare the price of this on two apps and add the cheaper one to the cart": it makes a plan, keeps notes,
  works through several screens and apps, and notices when it is going round in circles.
- **Careful.** Every tap is checked, in English, Hindi and Hinglish. It never presses pay or order buttons, and it asks before deleting,
  calling or sending anything you did not ask for. Press volume down twice to stop a job at once.
- **Smart routing.** Settings map, learned skills, grammar, on-device tool calling (Needle 3) and an optional cloud AI work together.
  AI is only used when the request needs it, and only if you switch it on.
- **Many languages.** Several speech recognisers (Google online and offline, Whisper, Vosk) and Edge neural voices that switch
  to the language being spoken.
- **Private.** Chat history and memory stay on the phone. Memory is read-only in the app. Your own AI is only used if you set one up, and card numbers,
  one-time codes and keys are blanked from screen text first. Banking and password apps are never sent as pictures.
  Step lookup sends just the request and the phone model to a free AI and a web search; you can switch it off in Settings.
- **Live facts are looked up.** Weather, scores, prices and headlines come from what is fetched at that moment. If nothing can
  be fetched, it says so.
- **A lively companion.** A little character in your accent colour that listens, thinks, types, scrolls, taps, celebrates and sulks.
- **Nothing look.** NType 82 font, animated chat-style mini window, graphite or true-black dark theme,
  seven accents, optional Liquid Glass.

## What it can do

| Area | Examples |
|---|---|
| Apps and settings | "open Telegram", "enable Chrome", "open display timeout settings", "dark mode off" |
| Calendar and reminders | "schedule a meeting with Rahul tomorrow at 5 pm", "remind me to drink water every day at 11" |
| Checklists | "add milk to my shopping list", "what's left on my packing list", "tick off milk" |
| Messages and calls | "call Mom", "send hi to Rahul on Telegram", "reply to the first notification saying ok" |
| On-screen control | "tap the second toggle", "play the third video", "type hello in the search box" |
| Multi-step jobs | "find the cheapest 1 TB SSD on Amazon and tell me", then "also check Flipkart" |
| Learning | "show me how to turn on hotspot", "wallpaper kaise badle" |
| Your own shortcuts | "when I say good night, turn off Wi-Fi" |
| Your way of looking things up | "whenever I ask for weather, use the Weather app", "that's not accurate" |
| Media | "play lo-fi on Spotify", "next song", "take a selfie" |
| Info | weather, news briefing, maps and distances, storage and battery |
| Automation | "open YouTube every day at 10", "keep the screen awake for 6 hours" |
| Conversation | small talk, maths, everyday questions offline; deeper questions with an AI provider |

The full list is in [docs/FEATURES.md](docs/FEATURES.md).

## Install

1. Create a GitHub repository and upload this folder (keep the `.github` folder).
2. Open **Actions → Build APK → Run workflow** (it also runs on every push).
3. Download the `Nothing-Assistant-APKs` artifact, unzip it and install `app-release.apk`.
4. Open the app and follow the welcome setup. Grant what you want under **Settings → Phone control access**.
   Screen control needs the Accessibility service; the rest is optional.
   After updating an existing install, switch the Accessibility service off and on once so that new abilities take effect.

Building locally: open the folder in Android Studio, or run `bash scripts/fetch-sherpa.sh` once and then `./gradlew assembleDebug`.

Optional pieces, downloaded by the workflow when they are available (the app builds and runs without them):

| Piece | Script | What it adds |
|---|---|---|
| sherpa-onnx | `scripts/fetch-sherpa.sh` | Offline neural voices |
| Needle 3 | `scripts/fetch-needle.sh` | On-device tool calling |

Put your NType fonts in `app/src/main/assets/fonts/`. The offline answers live in `app/src/main/assets/offline_qa.json.gz`; keep that file in the repository.

## Set up AI (optional)

**Settings → AI settings** has two tabs.

- **AI Chat**: pick a provider (Kilo free gateway, Gemini, Groq, OpenRouter, OpenAI, Anthropic or any OpenAI-compatible address),
  paste the key, press **FETCH** to list models, then **Test connection**.
- **AI Voice**: Edge (free, no key, 350+ voices), Gemini, OpenAI, ElevenLabs or a custom endpoint. Pick a voice with the searchable picker.

## Optional access

| Access | Unlocks |
|---|---|
| Accessibility | Tapping, typing, scrolling and reading other apps, the guide ring, the volume-key stop |
| Notification access | Reading and replying to notifications |
| Calendar, Contacts, SMS, Location | Events, calling by name, texts, navigation and local weather |
| Display over other apps | The mini window, the floating button and the task companion |
| Shizuku or root | Instant switches, force stop, automatic permission grants |

## Project layout

```
app/src/main/java/com/demon/nothingassistant/
  core/      request pipeline and controller
  intent/    grammar: commands, events, checklists, macros
  action/    executing commands, settings map, screen control
  agent/     long screen jobs, screen map, safety limits, saved routes, skills, planning
  access/    accessibility service, OCR, screen events
  ai/        providers, Needle, memory, offline answers, chat history
  audio/     recognisers, voices, Edge TTS, language detection
  auto/      scheduled tasks, checklists
  service/   floating window, task companion, foreground services
  priv/      Shizuku and root helpers
  ui/        Compose screens, mini window, icons, theme
scripts/     optional library and model downloads
docs/        feature reference
```

## Tech

Kotlin 2.0, Jetpack Compose (BOM 2024.10), OkHttp, Haze, sherpa-onnx, Vosk, MediaPlayer and AudioTrack for speech.
compileSdk 37, targetSdk 36, minSdk 29.

## Notices

Third-party components and their licences are listed in [NOTICE](NOTICE).
Nothing Assistant is an independent project and is not affiliated with Nothing Technology Limited.
