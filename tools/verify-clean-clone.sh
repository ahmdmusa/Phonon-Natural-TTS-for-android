set -x
export RUSTUP_HOME=$HOME/tc/rustup CARGO_HOME=$HOME/tc/cargo PATH=$HOME/tc/cargo/bin:$PATH
export ANDROID_NDK_HOME=$HOME/tc/sdk/ndk/28.2.13676358
export CARGO_TARGET_DIR=/tmp/xn-ptts/target
export JAVA_HOME=$HOME/tc/jdk17 ANDROID_HOME=$HOME/tc/sdk GRADLE_USER_HOME=$HOME/.gradle
export PATH=$JAVA_HOME/bin:$PATH
rm -rf /tmp/clean && git clone -q /tmp/phonon-tts-android.bundle /tmp/clean && cd /tmp/clean && ls
bash android/build.sh 2>&1 | tail -5
cd android && ./gradlew --no-daemon :tts-engine:assembleDownloadRelease 2>&1 | tail -5
ls -la tts-engine/build/outputs/apk/download/release/*.apk
md5sum tts-engine/build/outputs/apk/download/release/*.apk
echo CLEAN_BUILD_DONE
