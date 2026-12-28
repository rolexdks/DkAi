#!/usr/bin/env bash
# Builds an audio-only FFmpeg command line program for DK Voice Studio.
#
#   tools/ffmpeg/build_ffmpeg.sh <target> <out_dir>
#   target = host | arm64-v8a | armeabi-v7a | x86_64
#
# - FFmpeg (LGPL 2.1+, no --enable-gpl / --enable-nonfree) + LAME (LGPL) for MP3.
#   Nothing GPL is linked, so the result stays LGPL.
# - Not FFmpegKit (retired): plain FFmpeg sources from ffmpeg.org, built here with the NDK.
# - Android: the program is copied into the APK as lib/<abi>/libdkffmpeg.so (the app runs it from its
#   native folder, the same way as the downloader's libpython.so). 16 KB page aligned.
# - host: a normal Linux build, used by the unit tests to run the real filter chains.
set -euo pipefail

TARGET="${1:?target}"
OUT="${2:?out dir}"
FFMPEG_VER="${FFMPEG_VER:-7.1.2}"
LAME_VER="3.100"
API=26
HERE="$(cd "$(dirname "$0")" && pwd)"
WORK="${WORK:-$HERE/.work}"
mkdir -p "$WORK" "$OUT"
OUT="$(cd "$OUT" && pwd)"
JOBS="$(nproc 2>/dev/null || echo 4)"

fetch() { # url... -> file (first mirror that works)
  local dst="$1"; shift
  [ -s "$dst" ] && return 0
  for u in "$@"; do
    if curl -fsSL --retry 3 --connect-timeout 20 -o "$dst.tmp" "$u"; then mv "$dst.tmp" "$dst"; return 0; fi
  done
  echo "download failed: $*" >&2; return 1
}

fetch "$WORK/ffmpeg-$FFMPEG_VER.tar.xz" \
  "https://ffmpeg.org/releases/ffmpeg-$FFMPEG_VER.tar.xz" \
  "https://www.ffmpeg.org/releases/ffmpeg-$FFMPEG_VER.tar.xz"
fetch "$WORK/lame-$LAME_VER.tar.gz" \
  "https://deb.debian.org/debian/pool/main/l/lame/lame_$LAME_VER.orig.tar.gz" \
  "https://downloads.sourceforge.net/project/lame/lame/$LAME_VER/lame-$LAME_VER.tar.gz"

B="$WORK/build-$TARGET"
rm -rf "$B"; mkdir -p "$B"
tar -xf "$WORK/ffmpeg-$FFMPEG_VER.tar.xz" -C "$B"
tar -xf "$WORK/lame-$LAME_VER.tar.gz" -C "$B"
FF="$B/ffmpeg-$FFMPEG_VER"
LM="$B/lame-$LAME_VER"
PREFIX="$B/prefix"

CROSS=()
if [ "$TARGET" = "host" ]; then
  CC=gcc; AR=ar; RANLIB=ranlib; STRIP=strip
  LAME_HOST=()
  EXTRA_LD=""
  # nasm is optional on the host (the tests only need correct audio, not the fastest)
  command -v nasm >/dev/null || CROSS=(--disable-x86asm)
else
  NDK="${ANDROID_NDK_HOME:-${ANDROID_NDK_LATEST_HOME:-}}"
  [ -d "$NDK" ] || { echo "ANDROID_NDK_HOME not set" >&2; exit 1; }
  TC="$NDK/toolchains/llvm/prebuilt/linux-x86_64"
  case "$TARGET" in
    arm64-v8a)   TRIPLE=aarch64-linux-android;   CLANG=aarch64-linux-android$API-clang;   ARCH=aarch64; CPU=armv8-a; ASM=() ;;
    armeabi-v7a) TRIPLE=arm-linux-androideabi;   CLANG=armv7a-linux-androideabi$API-clang; ARCH=arm;     CPU=armv7-a; ASM=(--enable-neon) ;;
    x86_64)      TRIPLE=x86_64-linux-android;    CLANG=x86_64-linux-android$API-clang;    ARCH=x86_64;  CPU=x86-64;  ASM=(--disable-x86asm) ;;
    *) echo "unknown target $TARGET" >&2; exit 1 ;;
  esac
  CC="$TC/bin/$CLANG"; AR="$TC/bin/llvm-ar"; RANLIB="$TC/bin/llvm-ranlib"; STRIP="$TC/bin/llvm-strip"
  LAME_HOST=(--host="$TRIPLE")
  EXTRA_LD="-Wl,-z,max-page-size=16384 -Wl,-z,common-page-size=16384"
  CROSS=(--enable-cross-compile --target-os=android --arch="$ARCH" --cpu="$CPU" --cc="$CC" --cxx="$CC++"
         --ar="$AR" --ranlib="$RANLIB" --strip="$STRIP" --nm="$TC/bin/llvm-nm" --sysroot="$TC/sysroot"
         --enable-pic "${ASM[@]}")
fi

# ---- LAME (static, encoder only)
( cd "$LM"
  # lame 3.100 lists a symbol that does not exist; newer linkers refuse it
  sed -i '/lame_init_old/d' include/libmp3lame.sym || true
  CC="$CC" AR="$AR" RANLIB="$RANLIB" CFLAGS="-O2 -fPIC" ./configure "${LAME_HOST[@]}" --prefix="$PREFIX" \
     --disable-shared --enable-static --disable-frontend --disable-decoder --disable-gtktest >/dev/null
  make -j"$JOBS" >/dev/null && make install >/dev/null )

# ---- every audio filter of this FFmpeg version (af_*, asrc_*, asink_*), nothing video
AFILTERS="$(grep -oE 'ff_(af|asrc|asink)_[a-z0-9_]+' "$FF/libavfilter/allfilters.c" | sed -E 's/ff_(af|asrc|asink)_//' | sort -u | grep -vE '^(azmq|ladspa|lv2|bs2b|rubberband|sofalizer|lilv|chromaprint|resample)$' | paste -sd, -)"

DEMUX="mov,matroska,ogg,mp3,wav,w64,flac,aac,amr,avi,mpegts,caf,aiff,ac3,eac3,f32le,s16le"
DEC="aac,aac_latm,aac_fixed,mp3,mp3float,mp2,mp2float,mp1,opus,vorbis,flac,alac,ac3,eac3,amrnb,amrwb,\
pcm_s16le,pcm_s16be,pcm_s24le,pcm_s24be,pcm_s32le,pcm_s32be,pcm_f32le,pcm_f32be,pcm_f64le,pcm_u8,pcm_alaw,pcm_mulaw,\
adpcm_ima_wav,adpcm_ms,wmav1,wmav2"
ENC="pcm_s16le,pcm_s24le,pcm_f32le,aac,libmp3lame,flac"
MUX="wav,w64,mp3,ipod,mp4,mov,flac,adts,null,f32le,s16le"
PARSE="aac,aac_latm,mpegaudio,flac,opus,vorbis,ac3,amr"

( cd "$FF"
  ./configure --prefix="$PREFIX" "${CROSS[@]}" \
    --disable-everything --disable-autodetect --disable-doc --disable-debug --disable-network \
    --disable-ffplay --disable-ffprobe --enable-ffmpeg --disable-avdevice --disable-swscale \
    --enable-static --disable-shared --enable-swresample \
    --enable-protocol=file,pipe \
    --enable-demuxer="$DEMUX" --enable-decoder="$DEC" --enable-encoder="$ENC" --enable-muxer="$MUX" \
    --enable-parser="$PARSE" --enable-bsf=aac_adtstoasc \
    --enable-filter="$AFILTERS" \
    --enable-libmp3lame \
    --extra-cflags="-O2 -I$PREFIX/include" --extra-ldflags="-L$PREFIX/lib $EXTRA_LD" --extra-libs="-lm" \
    > "$B/configure.log" 2>&1 || { tail -40 "$B/configure.log"; exit 1; }
  # GPL / nonfree must stay off
  if grep -qE '^#define CONFIG_GPL 1|^#define CONFIG_NONFREE 1' config.h; then echo "GPL / nonfree got enabled" >&2; exit 1; fi
  make -j"$JOBS" ffmpeg >/dev/null 2>"$B/make.err" || { tail -40 "$B/make.err"; exit 1; } )

if [ "$TARGET" = "host" ]; then
  cp "$FF/ffmpeg" "$OUT/ffmpeg"
else
  cp "$FF/ffmpeg" "$OUT/libdkffmpeg.so"
  "$STRIP" --strip-unneeded "$OUT/libdkffmpeg.so"
fi
# licence texts go next to the program (shown in the app's About screen)
cp "$FF/COPYING.LGPLv2.1" "$OUT/FFMPEG_LICENSE.txt"
cp "$LM/COPYING" "$OUT/LAME_LICENSE.txt"
ls -l "$OUT"
