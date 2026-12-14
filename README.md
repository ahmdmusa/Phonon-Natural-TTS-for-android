# Phonon TTS for Android

A text to speech engine for Android, built on [gradium-ai/xn-ptts](https://github.com/gradium-ai/xn-ptts).
This tree is that engine plus an app that installs as the phone's speech engine and speaks Arabic
and English.

Once the app is chosen in the phone's text to speech settings, anything that speaks through
Android can use it: TalkBack, book readers, navigation. It splits a mixed sentence and sends each
part to the model for that language. Everything runs on the phone. The voices download once, and
after that the app needs no connection.

The app is `android/tts-engine`. The APK in `apk/` was built from this tree.

## What is here that upstream does not have

The app downloads its own models, one voice at a time, with a spoken progress figure and a
SHA-256 check on every file. Arabic and English are separate checkpoints, so a sentence that
mixes them is cut by script and each run goes to its own model, in order, inside one utterance.
The engine answers `ara` as well as `ar`, so Android offers it for Arabic.

Text is cut into clauses before it is synthesised, and the first clause is short, 32 characters
for Arabic and 48 for English, so the first audio comes back sooner. A clause is spoken while
the rest is still being generated.

Speech rate is honoured with a pitch preserving time stretch, and it multiplies the rate the
reader asks for rather than replacing it. There is a volume control. Pitch is not offered: the
model has no pitch input and faking it in the signal would make the voice worse.

The screen is Arabic whatever the phone's language is. Every control has a real label, its state
is spoken, headings are marked for a screen reader, and the screen announces the current voice
and whether the app is the system engine as soon as it opens.

`ptts-ffi` accepts `model.q4k.gguf` as well as q8 and f32. Upstream's C interface listed only the
last two, so the smaller weights would not load.

## Build it

JDK 17. Android SDK with platform 36 and build tools 36.0.0. Android NDK 28.2.13676358. Rust
stable with the `aarch64-linux-android` target, and `cargo-ndk`.

```sh
# build.sh adds both targets itself; this is only if you want them early.
rustup target add aarch64-linux-android x86_64-linux-android
cargo install cargo-ndk

export ANDROID_NDK_HOME=$HOME/Android/Sdk/ndk/28.2.13676358
./android/build.sh

cd android
export ANDROID_HOME=$HOME/Android/Sdk
./gradlew :tts-engine:assembleDownloadRelease
```

The APK lands in `android/tts-engine/build/outputs/apk/download/release/`. It is signed with the
debug key. That is fine for installing by hand and wrong for a store.

The weights are not in this repository, on purpose: they are 60 MB each and they are not ours to
host. `android/tts-engine/src/main/assets/models/manifest.json` has their URLs, sizes and hashes,
and the app fetches them. That also means the tree builds without them.

`assembleEmbeddedRelease` builds a variant that packs the checkpoints inside the APK. It needs the
weights dropped into `android/tts-engine/src/embedded/assets/models/<code>/` by hand, and the
result is about 127 MB.

## Licence

The engine code is MIT or Apache-2.0, upstream's choice. Those files are untouched.

The models are Gradium Phonon weights under CC BY-NC 4.0: non commercial use only. This app is for
personal use. Nothing here may be sold, and the models may not go into a commercial product. The
app shows the attribution on its settings screen.

## What is not done

Nobody has run the download on a real Android device. The code path is the same one that fetched
the files on a desktop, but the app has only been built, not exercised.

Pitch control does not exist, for the reason above.

Latency on a weak phone is an estimate. On a desktop CPU with one thread, time to first audio is
17 to 22 ms for English and 47 to 57 ms for Arabic, with real time factors of 0.12 and 0.26. A mid
range phone from 2022 is roughly a third of that per core, so expect first audio near 60 ms and
150 ms. Those are estimates, not measurements.
