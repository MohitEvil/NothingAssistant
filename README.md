# Nothing Assistant

A voice assistant for Android that looks and feels like Nothing OS. Talk to it, type to it, or press the power button:
it opens apps, changes settings, controls other apps through the screen, manages your calendar and checklists, answers
questions and speaks back in a voice that matches the language.

Built for the CMF Phone 1 (Nothing OS 4, Android 16). Works on any Android 10+ phone. Kotlin, Jetpack Compose. No root and no PC needed.

## Highlights

- **Fast.** Short commands run from an offline grammar in a fraction of a second. Screen control waits for the screen to react
  (accessibility events) instead of sleeping a fixed time, and speech starts after the first short chunk while the rest is prepared in parallel.
- **Careful.** Every tap is verified. If the screen did not change, it says so. Anything that pays, deletes or confirms asks first.
- **Smart routing.** Settings map, learned skills, grammar, on-device tool calling (Needle 3) and an optional cloud AI work together.
  AI is only used when the request needs it, and only if you switch it on.
- **Many languages.** Several speech recognisers (Google online and offline, Whisper, Vosk) and Edge neural voices that switch
  to the language being spoken.
- **Private.** Chat history and memory stay on the phone. Memory is read-only in the app. Nothing is sent to an AI unless you set one up.
- **Nothing look.** NType 82 font, dot-matrix blob, animated chat-style mini window, dark theme with a red accent, optional Liquid Glass.

## What it can do

| Area | Examples |
|---|---|
| Apps and settings | "open Telegram", "open display timeout settings", "turn on developer options", "dark mode off" |
| Calendar and reminders | "schedule a meeting with Rahul tomorrow at 5 pm", "remind me to drink water every day at 11" |
| Checklists | "add milk to my shopping list", "what's left on my packing list", "tick off milk" |
| Messages and calls | "call Mom", "send hi to Rahul on Telegram", "reply to the first notification saying ok" |
| On-screen control | "tap the second toggle", "scroll until you see Battery", "type hello in the search box" |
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
| Accessibility | Tapping, typing, scrolling and reading other apps |
| Notification access | Reading and replying to notifications |
| Calendar, Contacts, SMS, Location | Events, calling by name, texts, navigation |
| Display over other apps | The mini window and the task blob |
| Shizuku or root | Instant switches, force stop, automatic permission grants |

## Project layout

```
app/src/main/java/com/demon/nothingassistant/
  core/      request pipeline and controller
  intent/    grammar: commands, events, checklists, macros
  action/    executing commands, settings map, screen control
  agent/     screen agent, skills, planning
  access/    accessibility service, OCR, screen events
  ai/        providers, Needle, memory, offline answers, chat history
  audio/     recognisers, voices, Edge TTS, language detection
  auto/      scheduled tasks, checklists
  service/   floating window, task blob, foreground services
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
