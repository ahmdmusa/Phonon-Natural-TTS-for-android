# Phonon TTS for Android

This is a fork of [gradium-ai/xn-ptts](https://github.com/gradium-ai/xn-ptts) with an Android
text to speech app built on top of it.

The app installs as a system speech engine. Once it is chosen in the phone's text to speech
settings, any app that speaks through Android can use it: TalkBack, book readers, navigation. It
speaks Arabic and English, and it splits a mixed sentence so each part goes to the right model.
Everything runs on the phone. The voices are downloaded once, and after that the app needs no
connection.

The app is in `android/tts-engine`. The rest of the repository is the engine it sits on.

## What this fork adds

Upstream ships an engine app that expects a model folder picked by hand. This fork makes it
something a person can install and use without help.

The app downloads the models itself, one voice at a time, with a spoken progress figure and a
SHA-256 check on every file. Arabic and English are separate checkpoints, so a mixed sentence is
cut into runs by script and each run goes to its own model, in order, inside one utterance. The
engine answers `ara` as well as `ar`, which upstream did not map, so Android selects it for
Arabic.

Text is cut into clauses before it is synthesised. The first piece is short, 32 characters for
Arabic and 48 for English, so the first audio comes back sooner. A clause is spoken while the
rest is still being generated.

Speech rate is honoured with a pitch preserving time stretch, and it multiplies the rate the
reader asks for instead of replacing it. There is a volume control too. Pitch is not offered:
the model has no pitch input, and faking it in the signal would make the voice worse.

The screen is Arabic whatever the phone's language is set to. Every control has a real label, its
state is spoken, the screen announces the current voice and whether the app is the system engine
as soon as it opens, and headings are marked so a screen reader can jump between them.

`ptts-ffi` accepts `model.q4k.gguf` as well as q8 and f32. Upstream's C interface listed only the
last two, so the smaller weights would not load at all.

## Build it

You need JDK 17, the Android SDK with platform 36 and build tools 36.0.0, the Android NDK
28.2.13676358, Rust with the Android targets, and cargo-ndk.

```sh
rustup target add aarch64-linux-android
cargo install cargo-ndk

export ANDROID_NDK_HOME=$HOME/Android/Sdk/ndk/28.2.13676358
./android/build.sh                      # writes android/jniLibs/arm64-v8a/libptts_ffi.so

cd android
export ANDROID_HOME=$HOME/Android/Sdk
./gradlew :tts-engine:assembleDownloadRelease
```

The APK lands in `android/tts-engine/build/outputs/apk/download/release/`. It is signed with the
debug key, which is fine for installing by hand and wrong for a store.

Gradle needs about 1.5 GB of heap for this project. `android/gradle.properties` sets that.

`android/build.sh` builds the arm64 library only in this fork. There is no 32 bit build, and the
app declares `arm64-v8a` alone, because the library would not load on a 32 bit phone.

## Where the voices come from

Nothing is in the APK. `android/tts-engine/src/main/assets/models/manifest.json` lists every
checkpoint and every voice with a URL, a byte size and a SHA-256. The downloader follows the
redirect that Hugging Face answers with, streams the file to a temporary name, checks the byte
count and the hash, and only then moves it into place. A partial or corrupted file is deleted and
refused.

English comes from `gradium/phonon-31m-en`, which is public. Arabic comes from
`ahmedmousa-eng/phonon-40m-ar`, a public copy of `gradium/phonon-40m-ar` made with the model
unchanged, because the original is gated. Voices come from `gradium/phonon-voices`.

The files land in the app's own storage, so an update does not remove them. A voice that is
already there is never downloaded twice.

## Licence

The engine code is MIT or Apache-2.0, upstream's choice, and those files are untouched.

The models are not. They are Gradium Phonon weights under CC BY-NC 4.0, which means non
commercial use only. This app is for personal use. Nothing here may be sold, and the models may
not be used in a commercial product. The app shows the attribution on its settings screen.

## What is not done

Nobody has run the download on a real Android device. It is written against the same code path
that fetched the files on a desktop, but the app itself has only been built, not exercised.

Pitch control does not exist, for the reason above.

Latency on a weak phone is measured only by proxy. On a desktop CPU with one thread, time to
first audio is 17 to 22 ms for English and 47 to 57 ms for Arabic, with a real time factor of
0.12 and 0.26. A mid range phone from 2022 is roughly a third of that per core, so expect first
audio around 60 ms and 150 ms, and a real time factor near 0.35 and 0.8. Those are estimates,
not measurements. The first utterance after the engine has been idle also pays for loading the
weights, about 40 to 80 ms on the desktop and more on a phone.
