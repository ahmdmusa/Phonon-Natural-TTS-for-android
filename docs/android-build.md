# Building the Android app

## What you need

JDK 17. The build fails on 11 and is untested on 21.

Android SDK platform 36 and build tools 36.0.0. Both `compileSdk` and `targetSdk` are 36.

Android NDK 28.2.13676358. `android/build.sh` reads `ANDROID_NDK_HOME` and nothing else finds it.

Rust stable with `aarch64-linux-android` added, and `cargo-ndk` on the path.

Gradle 8.13 through the project's wrapper. Do not use a system Gradle.

## Build

The native library is a separate step, because it is Rust.

```sh
export ANDROID_NDK_HOME=/path/to/ndk/28.2.13676358
./android/build.sh
```

Then the app.

```sh
cd android
export ANDROID_HOME=/path/to/sdk
./gradlew :tts-engine:assembleDownloadRelease
```

Gradle needs about 1.5 GB of heap for this project. `android/gradle.properties` sets that.

`android/build.sh` builds arm64 only here, and the app declares `arm64-v8a` alone, because the
library does not exist for 32 bit phones.

## Modules

`ptts` is the engine: text preparation, the flow model, and Mimi for audio.

`ptts-ffi` is the C interface over it and is what Android loads as `libptts_ffi.so`. This fork
adds q4k weights to the files it will open.

`graphon` is speech to text. The app does not use it, but `ptts-ffi` links it, so it builds.

`android/tts-engine` is the app: the service Android binds as a speech engine, the two screens,
the downloader, the text splitter and the rate stretcher.

`android/stt-engine` is upstream's speech to text app. It is not part of this work.

## How the download works

`assets/models/manifest.json` lists every checkpoint and voice with a URL, a byte size and a
SHA-256. `Downloader.fetch` follows the redirect Hugging Face answers with, streams to a temporary
name, checks the byte count and the hash, and only then renames the file into place. A partial or
corrupted file is deleted and refused.

Files live in the app's own storage, so an update keeps them, and a voice already on disk is never
fetched twice.

## Tests

```sh
cd android && ./gradlew :tts-engine:testDownloadReleaseUnitTest
```

Twelve JVM tests: eight on the text splitter, where mixed Arabic and English is decided, and four
on the rate stretcher. They need no device.
