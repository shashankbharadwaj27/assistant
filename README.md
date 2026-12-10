# Local Assistant (Android, Kotlin)

One app for your old phone. Say **"Hey phone"**, then a command. It answers out loud.

- Speech recognition runs **on the phone** (Vosk). Your voice is never recorded to disk or sent anywhere.
- Only **text** goes online: a song name to YouTube, a question to DuckDuckGo / Wikipedia. No account, no cookies, nothing saved.
- On/off: big button in the app, a notification "Turn off" button, and a Quick Settings tile.

## 1. Build it (one time, on a Windows/Mac/Linux computer)

1. Install **Android Studio** from developer.android.com/studio (about 1 GB, plus ~2 GB of SDK downloads on first run).
2. Unzip this folder. In Android Studio choose **Open** and select the `LocalAssistant` folder. Wait for "Gradle sync" to finish (first time takes 5-15 minutes).
3. On the Oppo A3s: Settings > About phone > tap **Version** 7 times. Then Settings > Additional settings > Developer options > turn on **USB debugging**.
4. Plug the phone into the computer with a USB cable, accept the "Allow USB debugging" prompt on the phone.
5. Press the green **Run** button in Android Studio. The app installs and opens on the phone.

To get a file you can copy to the phone instead: **Build > Build Bundle(s) / APK(s) > Build APK(s)**, then install `app/build/outputs/apk/debug/app-debug.apk`.

## 2. First run on the phone

Open **Local Assistant** and go down the list:

1. **Download speech model** (36 MB, Wi-Fi). Needed once.
2. **Allow microphone, calls, contacts.**
3. **Display over other apps** (lets it open apps while the screen is off or another app is in front).
4. **Phone control** (accessibility). Only used for Home / Back / Recents / notifications. It cannot read your screen.
5. **Battery**: choose "Don't optimise".
6. ColorOS: Settings > Battery > App battery management > Local Assistant > allow background activity and auto-launch. Also open Recents and lock the app (pull its card down or tap the lock icon) so Oppo doesn't kill it.

Then tap **Turn ON**. You'll hear "Assistant ready".

## 3. What to say

"Hey phone" (beep) then one of:

| Say | Does |
|---|---|
| play arijit singh | searches YouTube, streams audio only, queues a few more |
| pause / resume / next / previous / stop | music control |
| volume up / volume down / mute / set volume to fifty | |
| flashlight on / off | |
| open whatsapp | opens any installed app (fuzzy name match) |
| call mom | looks up the contact and calls (or "call nine eight seven ...") |
| set a timer for five minutes | uses the Clock app |
| what time is it / what's the date / battery level | |
| who is APJ Abdul Kalam / what is photosynthesis / search for ... | speaks a short answer |
| go home / go back / recent apps / open notifications | needs setup step 4 |
| stop listening | turns the assistant off |

## Privacy details

- Microphone audio lives only in memory while being recognised.
- No transcripts are logged or saved. `allowBackup` is off.
- Music is streamed, with no cache on disk.
- Replies use Android's text-to-speech. For fully offline voice, install an offline engine (Google Speech Services with English (India) downloaded, or RHVoice from F-Droid) and pick it in Settings > Additional settings > Language > Text-to-speech.
- YouTube and search requests do reveal your IP address and the text of the request to those sites. That is unavoidable for anything online.

## Known limits (honest list)

- **Not tested on a real phone.** I could not build or run Android code in my environment, so expect to fix a small compile error or two on first build. Paste the Android Studio error here and I'll fix it.
- The small offline model struggles with rare names (singers, contacts). Contact and app names are fuzzy-matched to help. For better accuracy, use a bigger model: change `MODEL_NAME` in `Config.kt` to another *small* model, or try `vosk-model-en-us-0.22-lgraph` and use its size/URL.
- "Hey phone" can false-trigger on background noise, and music playing loudly can hide your voice. Lower the music or hold the phone closer.
- Always-listening uses battery. Keep it plugged in.
- YouTube changes often. If music stops working, open `app/build.gradle.kts`, find the latest tag at github.com/TeamNewPipe/NewPipeExtractor/releases and update `NewPipeExtractor:v0.26.5`.
- Android 10+ restricts opening apps from the background. Step 3 in the setup fixes that. The Oppo A3s runs Android 8.1, where it is not an issue.

## If the build fails

- "Duplicate class com.sun.jna": delete the line `net.java.dev.jna:jna:5.13.0@aar` in `app/build.gradle.kts`.
- "Could not resolve com.github.TeamNewPipe": check internet; JitPack must be reachable.
- Gradle/AGP upgrade prompts: accepting them is fine.
