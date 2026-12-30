#!/usr/bin/env bash
set -euo pipefail
# Minimal FFmpeg for arm64-v8a. Requires Android NDK and FFmpeg source in ./ffmpeg.
NDK="${ANDROID_NDK_HOME:?set ANDROID_NDK_HOME}"
API=26
TOOLCHAIN="$NDK/toolchains/llvm/prebuilt/linux-x86_64"
cd ffmpeg
./configure \
  --target-os=android --arch=aarch64 --cpu=armv8-a --enable-cross-compile \
  --cc="$TOOLCHAIN/bin/aarch64-linux-android${API}-clang" \
  --cxx="$TOOLCHAIN/bin/aarch64-linux-android${API}-clang++" \
  --ar="$TOOLCHAIN/bin/llvm-ar" --ranlib="$TOOLCHAIN/bin/llvm-ranlib" \
  --strip="$TOOLCHAIN/bin/llvm-strip" --nm="$TOOLCHAIN/bin/llvm-nm" \
  --disable-everything --disable-programs --disable-doc --disable-avdevice \
  --disable-avfilter --disable-swresample --disable-postproc --disable-network \
  --enable-small --enable-pic --enable-shared --disable-static \
  --enable-decoder=h263,mpeg4,msmpeg4v3,h264,hevc,vp9,mpeg2video,mpegvideo \
  --enable-decoder=aac,mp3,amrnb,amrwb,ac3,eac3,dca,truehd,alac,flac,mp2,vorbis,opus \
  --enable-parser=h263,mpeg4video,h264,hevc,vp9,mpegvideo,aac,ac3,dca,flac,opus,vorbis \
  --enable-demuxer=mov,avi,matroska,webm,flv,mpegts,mp3,flac,ogg,wav \
  --enable-protocol=file
make -j"$(nproc)"
find . -name '*.so' -exec "$TOOLCHAIN/bin/llvm-strip" --strip-unneeded {} \;
