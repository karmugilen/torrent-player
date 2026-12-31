#!/usr/bin/env bash
# Builds the built-in player's native libraries from source for arm64-v8a:
# dav1d, FFmpeg (LGPL build), FreeType, FriBidi, HarfBuzz, libass, libplacebo,
# mpv (-Dgpl=false) and the JNI wrapper libplayer.so (wrapper/, from
# libmpv-android 0.4.1, MIT). Based on libmpv-android's buildscripts.
#
# Sources go in android/mpv/deps/<name>. Missing ones are cloned at the pinned
# tags below; the F-Droid recipe fills deps/ from srclibs first, so its build
# fetches nothing. Results are copied to android/app/src/main/jniLibs/arm64-v8a.
#
# Needs ANDROID_NDK_HOME (NDK 28.2.13676358), meson, ninja, pkg-config, make,
# autoconf/automake/libtool (libass) and python3.
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
ABI="${MPV_ABI:-arm64-v8a}"
DEPS="$HERE/deps"
WORK="$HERE/build/$ABI"
PREFIX="$WORK/prefix"
OUT="$HERE/../app/src/main/jniLibs/$ABI"
NDK="${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-${ANDROID_HOME:-}/ndk/28.2.13676358}}"
[ -d "$NDK" ] || { echo "Android NDK not found; set ANDROID_NDK_HOME" >&2; exit 1; }

# Pinned versions (tag names). Keep in step with webtor.app.yml srclibs and NOTICE.md.
V_DAV1D=1.4.3
V_FFMPEG=n7.1
V_FREETYPE=VER-2-13-3
V_FRIBIDI=v1.0.16
V_HARFBUZZ=10.0.1
V_LIBASS=0.17.3
V_LIBPLACEBO=v7.349.0
V_MPV=v0.39.0

LIBS=(libavcodec.so libavfilter.so libavformat.so libavutil.so
      libswresample.so libswscale.so libmpv.so libplayer.so libc++_shared.so)

API=26
case "$ABI" in
    arm64-v8a)
        TRIPLE=aarch64-linux-android
        CLANG_TRIPLE=aarch64-linux-android
        SYSROOT_TRIPLE=aarch64-linux-android
        MESON_CPU_FAMILY=aarch64
        MESON_CPU=aarch64
        FFMPEG_ARCH=aarch64
        FFMPEG_CPU=armv8-a
        FFMPEG_EXTRA=()
        DAV1D_EXTRA=(-Dstack_alignment=16)
        PAGE_LDFLAGS="-Wl,-z,max-page-size=16384"
        MESON_LINK_ARGS="['-Wl,-z,max-page-size=16384']"
        ;;
    armeabi-v7a)
        TRIPLE=arm-linux-androideabi
        CLANG_TRIPLE=armv7a-linux-androideabi
        SYSROOT_TRIPLE=arm-linux-androideabi
        MESON_CPU_FAMILY=arm
        MESON_CPU=armv7-a
        FFMPEG_ARCH=arm
        FFMPEG_CPU=armv7-a
        FFMPEG_EXTRA=(--enable-neon)
        DAV1D_EXTRA=()
        PAGE_LDFLAGS=""
        MESON_LINK_ARGS="[]"
        ;;
    *)
        echo "Unsupported MPV_ABI $ABI" >&2
        exit 1
        ;;
esac
TOOLCHAIN="$NDK/toolchains/llvm/prebuilt/linux-x86_64"
export PATH="$TOOLCHAIN/bin:$PATH"
CC="$CLANG_TRIPLE$API-clang"
CXX="$CLANG_TRIPLE$API-clang++"
CORES="${CORES:-$(nproc)}"

# Skip the build when nothing that affects it changed and the outputs exist.
STAMP_KEY="$(cat "$0" "$HERE"/wrapper/* | sha256sum | cut -d' ' -f1) $(basename "$NDK") $ABI"
complete() { for l in "${LIBS[@]}"; do [ -f "$OUT/$l" ] || return 1; done; }
if [ -f "$WORK/stamp" ] && [ "$(cat "$WORK/stamp")" = "$STAMP_KEY" ] && complete; then
    echo "Player libraries up to date"
    exit 0
fi

fetch() { # name url tag [recursive]
    [ -d "$DEPS/$1" ] && return 0
    echo "Fetching $1 $3"
    git clone -q --depth 1 --branch "$3" ${4:+--recurse-submodules --shallow-submodules} "$2" "$DEPS/$1"
}
mkdir -p "$DEPS"
fetch dav1d https://code.videolan.org/videolan/dav1d.git "$V_DAV1D"
fetch ffmpeg https://github.com/FFmpeg/FFmpeg.git "$V_FFMPEG"
fetch freetype https://gitlab.freedesktop.org/freetype/freetype.git "$V_FREETYPE"
fetch fribidi https://github.com/fribidi/fribidi.git "$V_FRIBIDI"
fetch harfbuzz https://github.com/harfbuzz/harfbuzz.git "$V_HARFBUZZ"
fetch libass https://github.com/libass/libass.git "$V_LIBASS"
fetch libplacebo https://code.videolan.org/videolan/libplacebo.git "$V_LIBPLACEBO" recursive
fetch mpv https://github.com/mpv-player/mpv.git "$V_MPV"

rm -rf "$WORK"
mkdir -p "$PREFIX" "$OUT"
# Flat prefix: /usr/local/lib from DESTDIR installs lands in $PREFIX/lib.
ln -s . "$PREFIX/usr"
ln -s . "$PREFIX/local"
export PKG_CONFIG_SYSROOT_DIR="$PREFIX"
export PKG_CONFIG_LIBDIR="$PREFIX/lib/pkgconfig"
unset PKG_CONFIG_PATH
# Same paths for every build, so F-Droid's rebuild matches byte for byte.
export SOURCE_DATE_EPOCH=0
LDFLAGS_COMMON="-Wl,-O1,--icf=safe ${PAGE_LDFLAGS}"

cat >"$WORK/cross.txt" <<EOF
[built-in options]
buildtype = 'release'
default_library = 'static'
wrap_mode = 'nodownload'
c_link_args = ${MESON_LINK_ARGS}
cpp_link_args = ${MESON_LINK_ARGS}
[binaries]
c = '$CC'
cpp = '$CXX'
ar = 'llvm-ar'
nm = 'llvm-nm'
strip = 'llvm-strip'
pkg-config = 'pkg-config'
[host_machine]
system = 'android'
cpu_family = '$MESON_CPU_FAMILY'
cpu = '$MESON_CPU'
endian = 'little'
EOF

meson_build() { # name [options...]
    local name=$1; shift
    echo "Building $name ($ABI)"
    (cd "$DEPS/$name" &&
        env -u CC -u CXX meson setup "$WORK/$name" --cross-file "$WORK/cross.txt" "$@" >"$WORK/$name.log" 2>&1 &&
        ninja -C "$WORK/$name" -j"$CORES" >>"$WORK/$name.log" 2>&1 &&
        DESTDIR="$PREFIX" ninja -C "$WORK/$name" install >>"$WORK/$name.log" 2>&1) ||
        { tail -40 "$WORK/$name.log"; echo "$name failed; log: $WORK/$name.log" >&2; exit 1; }
}

meson_build dav1d -Denable_tests=false -Denable_tools=false -Db_lto=true "${DAV1D_EXTRA[@]}"

echo "Building ffmpeg ($ABI)"
mkdir -p "$WORK/ffmpeg"
(cd "$WORK/ffmpeg" && "$DEPS/ffmpeg/configure" \
    --target-os=android --enable-cross-compile --cross-prefix=$TRIPLE- --cc="$CC" \
    --ar=llvm-ar --ranlib=llvm-ranlib --nm=llvm-nm --strip=llvm-strip \
    --arch=$FFMPEG_ARCH --cpu=$FFMPEG_CPU "${FFMPEG_EXTRA[@]}" --pkg-config=pkg-config \
    --extra-cflags="-I$PREFIX/include" --extra-ldflags="-L$PREFIX/lib $LDFLAGS_COMMON" \
    --enable-jni --enable-mediacodec --enable-libdav1d --disable-vulkan \
    --disable-static --enable-shared \
    --disable-stripping --disable-doc --disable-programs \
    --disable-avdevice --enable-avfilter --disable-v4l2-m2m --disable-everything \
    '--enable-decoder=h264,h264_mediacodec,hevc,hevc_mediacodec,vp8,vp8_mediacodec,vp9,vp9_mediacodec,av1,av1_mediacodec,libdav1d,mpeg1video,mpeg2video,mpeg2_mediacodec,mpeg4,mpeg4_mediacodec,msmpeg4v1,msmpeg4v2,msmpeg4v3,vc1,wmv1,wmv2,wmv3,mjpeg,png,webp,h263,flv,theora,rv10,rv20,rv30,rv40,vp6,vp6f,vp6a,aac,aac_latm,ac3,eac3,dca,opus,vorbis,flac,mp3,mp3float,mp2,mp2float,mp1,truehd,mlp,alac,wmav1,wmav2,wmapro,wmavoice,wmalossless,cook,amrnb,amrwb,adpcm_ima_wav,adpcm_ms,adpcm_ima_qt,pcm_bluray,pcm_dvd,pcm_*,ass,ssa,srt,subrip,webvtt,movtext,pgssub,dvdsub,text,microdvd,sami,dvbsub,subviewer,subviewer1,realtext,jacosub,mpl2,pjs,vplayer,stl,xsub,ccaption' \
    --enable-demuxer=matroska,mov,mpegts,mpegtsraw,mpegps,mpegvideo,avi,ogg,flv,live_flv,asf,asf_o,rm,wav,flac,mp3,aac,ac3,eac3,dts,h264,hevc,srt,ass,webvtt,subviewer,subviewer1,microdvd,sami,realtext,jacosub,mpl2,pjs,vplayer,stl,vobsub,sup,hls,concat,image2,image2pipe,aiff,caf,ivf,m4v,mjpeg \
    --enable-parser=h264,hevc,vp8,vp9,av1,mpegvideo,mpeg4video,mpegaudio,aac,aac_latm,ac3,dca,opus,vorbis,flac,vc1,mjpeg,png,webp,mlp,dvdsub,dvbsub,rv34,cook \
    --enable-protocol=file,http,https,tcp,tls,pipe,fd,data,crypto,httpproxy,async,cache,subfile \
    --enable-bsf=h264_mp4toannexb,hevc_mp4toannexb,aac_adtstoasc,vp9_superframe,vp9_superframe_split,av1_frame_split,av1_frame_merge,av1_metadata,extract_extradata,mpeg4_unpack_bframes,dts2pts,null >"$WORK/ffmpeg.log" 2>&1 &&
    make -j"$CORES" >>"$WORK/ffmpeg.log" 2>&1 &&
    make DESTDIR="$PREFIX" install >>"$WORK/ffmpeg.log" 2>&1) ||
    { tail -40 "$WORK/ffmpeg.log"; echo "ffmpeg failed; log: $WORK/ffmpeg.log" >&2; exit 1; }

meson_build freetype -Dharfbuzz=disabled -Dbrotli=disabled -Dbzip2=disabled -Dpng=disabled
meson_build fribidi -Dtests=false -Ddocs=false -Dbin=false
meson_build harfbuzz -Dtests=disabled -Ddocs=disabled -Dutilities=disabled -Dglib=disabled \
    -Dgobject=disabled -Dicu=disabled -Dcairo=disabled -Dchafa=disabled

echo "Building libass"
rm -rf "$WORK/libass-src"
cp -a "$DEPS/libass" "$WORK/libass-src"
(cd "$WORK/libass-src" && ./autogen.sh && mkdir -p _build && cd _build &&
    ../configure --host=$TRIPLE --with-pic --enable-static --disable-shared \
        --disable-require-system-font-provider --prefix=/usr/local \
        CC="$CC" CXX="$CXX" AR=llvm-ar RANLIB=llvm-ranlib &&
    make -j"$CORES" && make DESTDIR="$PREFIX" install) >"$WORK/libass.log" 2>&1 ||
    { tail -40 "$WORK/libass.log"; echo "libass failed; log: $WORK/libass.log" >&2; exit 1; }

meson_build libplacebo -Dvulkan=disabled -Ddemos=false -Dtests=false
# Static libplacebo needs libc++ when linked into libmpv.so.
sed -i '/^Libs:/ s|$| -lc++|' "$PREFIX/lib/pkgconfig/libplacebo.pc"

meson_build mpv --default-library shared -Dgpl=false -Dbuild-date=false \
    -Diconv=disabled -Dlua=disabled -Djavascript=disabled -Dlibavdevice=disabled -Dlibmpv=true -Dcplayer=false \
    -Dmanpage-build=disabled -Dhtml-build=disabled -Dpdf-build=disabled

echo "Building libplayer (JNI wrapper)"
"$CXX" -shared -fPIC -O2 -std=c++11 -Werror -I"$PREFIX/include" \
    "$HERE"/wrapper/*.cpp -L"$PREFIX/lib" -lmpv -lavcodec -llog \
    $LDFLAGS_COMMON -Wl,-soname,libplayer.so -o "$WORK/libplayer.so"

for l in "${LIBS[@]}"; do
    case "$l" in
        libplayer.so) src="$WORK/libplayer.so" ;;
        libc++_shared.so) src="$TOOLCHAIN/sysroot/usr/lib/$SYSROOT_TRIPLE/libc++_shared.so" ;;
        *) src="$PREFIX/lib/$l" ;;
    esac
    cp -L "$src" "$OUT/$l"
done
rm -f "$OUT/libavdevice.so"
echo "$STAMP_KEY" >"$WORK/stamp"
ls -l "${LIBS[@]/#/$OUT/}"
