# <img src="docs/icon.svg" width="40" height="40" align="absmiddle" alt=""> Joyride

An experimental port of OpenAI's Skydive to Android. **[Install Here](https://github.com/fundotinc/joyride/releases/latest)**

Joyride requires access to OpenAI’s Skydive, which is currently available to **ChatGPT Pro** users in supported regions outside the EU, Switzerland and the UK. See the [OpenAI announcement](https://openai.com/index/meet-skydive/) for full eligibility criteria.

The same APK works on 32-bit and 64-bit ARM phones running **Android 13 or later**.

[![Discord](https://img.shields.io/discord/1544483755685585028?label=Discord&logo=discord&logoColor=white&color=5865F2)](https://discord.gg/qYBbGmwBhr)

https://github.com/user-attachments/assets/b813320c-8d24-4f45-96f4-c1636f3f0c61

[Install the latest APK](https://github.com/fundotinc/joyride/releases/latest)

## Get started

1. Unpack the Joyride package.
2. Sign in with ChatGPT.
3. Tap **Enable app access**, then turn on [**Joyride Controls**](docs/controls.jpg) in Android’s Accessibility settings.
4. Tap **Start**.

On Samsung Galaxy, go to **Accessibility → Installed apps → Joyride Controls** and turn on the top switch.

To start with the **Pixel power button**, finish setup, then open **••• → Digital assistant settings → Default digital assistant app** and select **Joyride**. This changes the system assistant for other assistant gestures too. If holding Power already opens Gemini, the gesture is ready. Otherwise, open **Settings → System → Gestures → Press & hold power button** and select **Digital assistant**.

With your phone unlocked and setup complete, hold Power to start Joyride over the app you're using. Allow the microphone if asked. For live video, Android shows **Share screen** over that app each time. Confirm to start or cancel to keep your place without sharing. Hold Power again while Joyride is connecting or active to end the session without leaving the app. To switch back to Gemini, choose **Google** as the default digital assistant.

To skip the sharing prompt, choose **••• → Screen sharing → Use snapshots** once. This applies to all ways of starting a voice session. Joyride Controls sends screen images to ChatGPT at up to about 2.9 frames per second along with microphone audio. Images can include private information. A small frosted capsule with Joy and a mint light stays visible during snapshot sharing, even when the microphone is muted. It moves as notification icons appear or disappear, and sits just below the status bar if space is tight or Android hides the icon positions. Locking the phone ends the session.

For smoother video and a confirmation each time, choose **••• → Screen sharing → Ask every time**. Signing out or switching accounts also resets this choice.

To launch from Quick Settings, open the **•••** menu, choose **Add to Quick Settings**, and confirm. Tap the Joyride tile to start a session. When it shows **Active**, tap it again to stop sharing.

To add a home screen widget, open the **•••** menu and choose [**Add Widget to Home**](docs/widget.png). Tap Joy in the widget to start a session. The widget stays empty until the session ends and Joy returns.

During a session, Joyride shares your screen and microphone audio with OpenAI. Return to Joyride and tap **Stop** to end sharing. Sessions end automatically after 10 minutes.

Voice sessions start with the microphone open and show a draggable floating microphone orb over other apps. Tap the orb to mute or unmute, press and hold while muted for Push-to-Talk, or press and hold while unmuted for Push-to-Mute. Drag the orb to either screen edge to keep it out of the way; Joyride ignores it when tapping or viewing your screen. Choose **••• → Hide floating mic** (or **Show floating mic**) anytime to hide or restore the orb. You can also choose **••• → Mute microphone** or **Unmute microphone** in Joyride while connecting or during a call.

## Compare screen sharing and snapshots

Choose **••• → Benchmark** while no session is active. Enable Joyride Controls, unplug the phone and choose **Quick test** (3 minutes) or **Full test** (15 minutes). Allow screen capture and stay on the test screen. Each run also includes a few seconds of warmup per stage. Switching away, locking the phone or tapping **Stop test** cancels the run.

The test uses the full display, including notifications. Frames are encoded and discarded locally. It does not start a ChatGPT session, use the microphone or change your sharing preference. The last ten completed results are stored on this phone. See [how to interpret the readings](docs/benchmark.md).

## Compare task speed

Choose **••• → Task benchmark**. Tap **Share screen and run both** and approve Android’s screen capture prompt. ChatGPT clicks the green GO tile three times, scrolls to find a named tree, then types and submits four displayed digits. Live sharing and snapshots get the same targets, list and digits in two separate ChatGPT sessions. Each attempt gets 60 seconds after setup.

Both sessions count toward account usage and share the entire display, including notifications, with OpenAI. The microphone stays off. Clicks, scrolling and typing stay inside the test board. Switching away or tapping **Stop test** cancels the run. The latest report stays on your phone. See [task timing and limitations](docs/benchmark.md#task-benchmark).

## Develop

Use JDK 21, Android SDK 37, Build Tools 37.0.0 or 36.0.0, and Node 24+. Set `JAVA_HOME` and `ANDROID_HOME`.

For a debug build, run `./gradlew assembleDebug` and install `app/build/outputs/apk/debug/app-debug.apk`.
Look for **Joyride Dev** and **Joyride Controls (Dev)** when testing alongside the release app.

```sh
./gradlew testDebugUnitTest lintRelease
node --test tests/*.test.mjs
./gradlew connectedDebugAndroidTest  # Set ANDROID_SERIAL first
```

The [device benchmark](docs/benchmark.md) runs locally without a ChatGPT account.

## Release

Bump `versionCode` and `versionName` in `app/build.gradle.kts`. Point `SKYDROID_KEY_DIR` (default `~/.local/share/skydroid`) at the original `release.p12` (alias `skydroid`) and its one-line `password` file.

For a separately signed fork, set `ORG_GRADLE_PROJECT_joyrideApplicationId` to a distinct Android application ID and `SKYDROID_KEY_DIR` to the fork’s signing directory. Keep both the ID and signing key for future updates.

Run `./scripts/release.sh` to test, sign, and verify. Attach `joyride.apk` and `joyride.apk.sha256` from `app/build/outputs/apk/release/` to a private GitHub Release.

---

[MIT License](LICENSE). Made by [fun.inc](https://fun.inc/). Not affiliated with OpenAI.
