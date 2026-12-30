# Screen video performance

## In-app comparison

Open **••• → Benchmark** on a phone with Joyride Controls enabled and a compatible hardware H.264 encoder. Each stage measures 60 seconds (Quick) or 300 seconds (Full) after a four-second warmup. Allow Android's screen capture prompt at the start. Live sharing runs first so the projection can be released immediately after that stage. Next comes the no-capture baseline, then accessibility snapshots. Every stage repeats six seconds of scrolling, three of animation alone and three of still content, at 50% window brightness.

- Average CPU is Joyride process CPU time divided by elapsed time. Peak uses approximately one-second samples. One busy core is 100%. Android services and hardware codec work can consume power outside this process.
- Battery drain is the change in Android's whole-device charge counter scaled to mAh/hour. A missing reading means charging, an unsupported counter or no measurable discharge. Temperature change is the battery sensor's final minus initial reading.
- The capture rate counts frames before the live 30 FPS limit. Encoded FPS and decimal MB/min count actual H.264 output with a 1.5 Mbps target. The test omits audio, network transport, remote processing and adaptive network rate control.
- The comparison divides the difference between live and snapshot readings by live minus baseline. It is inconclusive if readings are unavailable, live cost is at or below baseline, or snapshot cost falls below baseline. Small baseline differences can amplify noise.

Use an unplugged, cool phone with background activity minimized. Repeat full tests after cooling down. Display power, battery gauge precision, fixed stage order and background activity can all affect results. No images are retained. The local history contains the date, app version, duration and stage summaries.

## Task benchmark

**••• → Task benchmark** uses the signed-in account and the real WebRTC and typed command paths. It requires a separate opt-in for each pair and leaves the usual sharing preference untouched. Live sharing runs first, followed by snapshots at a target interval of 345 ms (about 2.9 FPS). Android throttling or slow capture can reduce the rate.

Each pair uses the same three GO positions, shuffled list of twelve trees, requested tree and four-digit code. Each mode starts with a fresh board. The board accepts remote commands only. A physical tap cannot score a hit.

1. Click three moving GO tiles.
2. Scroll the five-row list and select the named tree. The requested item always starts below the fold.
3. Click the test field, type the displayed digits and click Submit. Incorrect submissions count as misses and allow a retry. Clear, backspace and select-all work inside the field.

Setup ends at the first usable encoded frame. It excludes the Android consent dialog. First hit and total time start at that frame. The stage times split at the third correct GO click and the correct tree selection. Only a correct submission completes the task. Misses count wrong clicks and incorrect submissions. Each attempt has 60 seconds.

Timeouts and interruptions cannot win. A live session interruption or startup failure skips the second session. Canceling discards the pair. Results from version 0.1.41 ended at the third GO click, so compare their task times with the new Targets stage only.

This tests visual feedback, network and model latency. Scrolling and typing update the test board through the command bridge. The test excludes microphone input, system gesture delivery, the Android keyboard, clipboard and real app loading. Repeat several pairs under comparable conditions before drawing conclusions.

## Developer loopback test

Version 0.1.1 targets up to 30 FPS at 540 pixels wide. Static screens can produce far fewer frames. WebRTC adjusts to link capacity with a 1.5 Mbps video target ceiling and prioritizes stable screen dimensions so command coordinates remain usable.

To repeat the scrolling benchmark on a dedicated test phone, set `ANDROID_SERIAL` first. The debug app and test package are separate from the signed app.

```sh
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w -e class inc.fun.joyride.skydive.LoopbackTest -e motion 30,15,30,15,30 inc.fun.joyride.debug.test/androidx.test.runner.AndroidJUnitRunner
adb logcat -d -s SkyMotion:I
```

The test renders a 540 × 1212 scrolling list at 60 FPS into a local WebRTC texture. Each requested rate gets two seconds of warmup and six seconds of measurement. The receiver samples a frame number every fourth frame to measure elapsed time from drawing through decode. Video payload rates exclude protocol overhead. Results on a stock Pixel 10a with the final sender settings were as follows.

| FPS limit | Decoded FPS | 95th percentile frame gap | Median frame age | Video Mbps |
| --- | --- | --- | --- | --- |
| 15 | 15.0 | 69–78 ms | 65 ms | 0.23–0.29 |
| 30 | 29.9–30.2 | 38–45 ms | 65–68 ms | 1.10–1.19 |

This measures local video delivery. A separate live typed run reached Clock with a first encoded frame at 1.39 seconds and a peak of 24 usable frames in one second. The end-of-session log counts encoded frames eligible for commands in one-second buckets. The server's processing rate, battery cost and speech-to-action latency remain unmeasured.
