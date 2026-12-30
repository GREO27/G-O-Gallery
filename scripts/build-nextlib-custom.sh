#!/usr/bin/env bash
sudo apt-get update && sudo apt-get install -y meson ninja-build nasm pkg-config gperf
set -euo pipefail
rm -rf nextlib-custom
git clone --depth 1 https://github.com/anilbeesetti/nextlib.git nextlib-custom
cd nextlib-custom
NDK_VERSION=$(sed -n 's/^ndk = "\(.*\)"/\1/p' gradle/libs.versions.toml)
CMAKE_VERSION=$(sed -n 's/^cmake = "\(.*\)"/\1/p' gradle/libs.versions.toml)
yes | "$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" --licenses >/dev/null || true
"$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" "ndk;$NDK_VERSION" "cmake;$CMAKE_VERSION"
sed -i 's/ENABLED_DECODERS="/ENABLED_DECODERS="h263 msmpeg4v3 /' ffmpeg/setup.sh
sed -i 's/ANDROID_ABIS="x86 x86_64 armeabi-v7a arm64-v8a"/ANDROID_ABIS="arm64-v8a"/' ffmpeg/setup.sh
sed -i 's/abiFilters += listOf("x86", "x86_64", "armeabi-v7a", "arm64-v8a")/abiFilters += listOf("arm64-v8a")/' media3ext/build.gradle.kts mediainfo/build.gradle.kts
sed -i 's/androidCompileSdk = "37"/androidCompileSdk = "36"/; s/1.12.0-rc02/1.11.1/g' gradle/libs.versions.toml
python3 - <<'PY'
import pathlib
p=pathlib.Path('media3ext/src/main/java/io/github/anilbeesetti/nextlib/media3ext/ffdecoder/FfmpegLibrary.java')
t=p.read_text()
t=t.replace('case MimeTypes.VIDEO_MP4V -> "mpeg4";','case MimeTypes.VIDEO_MP4V -> "mpeg4";\n      case MimeTypes.VIDEO_H263 -> "h263";')
p.write_text(t)
PY
python3 <<'PYEOF'
import pathlib,re
for f in pathlib.Path('.').rglob('SidecarCueTimeline.kt'):
    s=f.read_text()
    s=re.sub(r'fun wrap.*?\n    }','fun wrap(parser: SubtitleParser): SubtitleParser = parser',s,flags=re.S)
    f.write_text(s)
PYEOF
find . -name package-info.java -delete
for d in h263 mpeg4 msmpeg4v3 amrnb amrwb; do grep -q "$d" ffmpeg/setup.sh || { echo "Missing decoder $d"; exit 1; }; done
grep -q 'VIDEO_H263 -> "h263"' media3ext/src/main/java/io/github/anilbeesetti/nextlib/media3ext/ffdecoder/FfmpegLibrary.java
grep -q 'VIDEO_MP4V -> "mpeg4"' media3ext/src/main/java/io/github/anilbeesetti/nextlib/media3ext/ffdecoder/FfmpegLibrary.java
grep -q 'AUDIO_AMR_NB' media3ext/src/main/java/io/github/anilbeesetti/nextlib/media3ext/ffdecoder/FfmpegLibrary.java
grep -q 'AUDIO_AMR_WB' media3ext/src/main/java/io/github/anilbeesetti/nextlib/media3ext/ffdecoder/FfmpegLibrary.java
./gradlew :media3ext:assembleRelease :mediainfo:assembleRelease --stacktrace
strings media3ext/build/intermediates/cxx/Release/*/obj/arm64-v8a/libavcodec.so 2>/dev/null | grep -q h263 || find . -name libavcodec.so -exec strings {} \; | grep -q h263
mkdir -p ../custom-aar
cp media3ext/build/outputs/aar/*release.aar ../custom-aar/nextlib-custom.aar
cp mediainfo/build/outputs/aar/*release.aar ../custom-aar/nextlib-mediainfo.aar
