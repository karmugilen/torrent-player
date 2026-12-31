#!/usr/bin/env bash
# Builds the desktop apps' own libmpv from source: the versions the Android app uses
# (android/mpv/build.sh), so every platform plays with the same player. FFmpeg and the
# subtitle libraries are linked into the one file.
#
#   desktop/packaging/mpv.sh <prefix> [linux|windows|windows-arm64]
#
# linux:   lib/libmpv.so.2, with VA-API and NVDEC decoding, PulseAudio (which PipeWire also
#          answers) and ALSA. Ubuntu's libmpv is older and brings over 100 MB of codecs
#          and tools the player never uses.
# windows: bin/libmpv-2.dll and lib/mpv.def, cross-built with mingw-w64 on Linux, with
#          D3D11VA, DXVA2 and NVDEC decoding and WASAPI. Needs no other DLL.
# windows-arm64: the same for Windows on ARM (no NVDEC), with llvm-mingw's compilers on PATH
#          (GCC has no Windows ARM target in Ubuntu).
#
# MPV_DEPS: where the sources are or get cloned (default <prefix>/src).
# Needs meson >= 1.3, ninja, cmake, nasm, autoconf, automake, libtool, gperf and the packages
# listed in .github/workflows/desktop.yml.
set -euo pipefail

PREFIX="$(mkdir -p "${1:?usage: mpv.sh <prefix> [linux|windows|windows-arm64]}" && cd "$1" && pwd)"
HERE="$(cd "$(dirname "$0")" && pwd)"
TARGET="${2:-linux}"
case "$TARGET" in
  windows) ARCH=x86_64 ;;
  windows-arm64) TARGET=windows ARCH=aarch64 ;;
  *) ARCH="$(uname -m)" ;;
esac
ANDROID="$HERE/../../android/mpv/build.sh"
DEPS="${MPV_DEPS:-$PREFIX/src}"
WORK="$PREFIX/build"
CORES="${CORES:-$(nproc)}"
V_NVCODEC=n12.2.72.0
V_WAYLAND=1.22.0
V_WAYLAND_PROTOCOLS=1.36
V_UCHARDET=v0.0.8
V_ZLIB=v1.3.1
V_WINICONV=v0.0.8

# One place for the versions: the Android script.
eval "$(grep -E '^V_[A-Z0-9]+=[A-Za-z0-9._-]+$' "$ANDROID")"

STAMP="$({ cat "$0" "$ANDROID"; echo "$ARCH"; } | sha256sum | cut -d' ' -f1)"
case "$TARGET" in
  linux) RESULT="$PREFIX/lib/libmpv.so.2" ;;
  windows) RESULT="$PREFIX/bin/libmpv-2.dll" ;;
  *) echo "mpv.sh: unknown target $TARGET" >&2; exit 1 ;;
esac
if [ -f "$RESULT" ] && [ "$(cat "$PREFIX/stamp" 2>/dev/null)" = "$STAMP" ]; then
  echo "libmpv is up to date"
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
fetch nv-codec-headers https://github.com/FFmpeg/nv-codec-headers.git "$V_NVCODEC"
fetch uchardet https://gitlab.freedesktop.org/uchardet/uchardet.git "$V_UCHARDET"
[ "$TARGET" = linux ] || fetch zlib https://github.com/madler/zlib.git "$V_ZLIB"
[ "$TARGET" = linux ] || fetch win-iconv https://github.com/win-iconv/win-iconv.git "$V_WINICONV"
[ "$TARGET" = windows ] || fetch wayland https://gitlab.freedesktop.org/wayland/wayland.git "$V_WAYLAND"
[ "$TARGET" = windows ] || fetch wayland-protocols https://gitlab.freedesktop.org/wayland/wayland-protocols.git "$V_WAYLAND_PROTOCOLS"

rm -rf "$WORK" "${PREFIX:?}/lib" "$PREFIX/include" "${PREFIX:?}/bin"
mkdir -p "$WORK"
export PKG_CONFIG_PATH="$PREFIX/lib/pkgconfig:$PREFIX/share/pkgconfig"
export CFLAGS="-O2 -ffunction-sections -fdata-sections -fvisibility=hidden" CXXFLAGS="-O2 -ffunction-sections -fdata-sections"
MESON_CROSS=() CMAKE_CROSS=() CONFIGURE_CROSS=()
if [ "$TARGET" = windows ]; then
  HOST=$ARCH-w64-mingw32
  if [ "$ARCH" = aarch64 ]; then
    T_CC=$HOST-clang T_CXX=$HOST-clang++ T_AR=$HOST-ar CXXLIB="-l:libc++.a -l:libunwind.a" HIDE=
  else
    T_CC=$HOST-gcc-posix T_CXX=$HOST-g++-posix T_AR=$HOST-gcc-ar-posix CXXLIB=-l:libstdc++.a HIDE=-Wl,--exclude-libs,ALL
  fi
  export PKG_CONFIG_LIBDIR="$PREFIX/lib/pkgconfig"
  # Windows 10 and later, as Qt 6.
  # No -fdata-sections: with it mingw's ld writes 20 MB of zeroes into the file.
  export CFLAGS="-O2 -ffunction-sections -fvisibility=hidden -D_WIN32_WINNT=0x0A00"
  export CXXFLAGS="-O2 -ffunction-sections -D_WIN32_WINNT=0x0A00"
  export CPPFLAGS="-I$PREFIX/include" LDFLAGS="-L$PREFIX/lib"
  cat >"$WORK/cross.txt" <<EOF
[binaries]
c = '$T_CC'
cpp = '$T_CXX'
ar = '$T_AR'
nm = '$HOST-nm'
strip = '$HOST-strip'
windres = '$HOST-windres'
dlltool = '$HOST-dlltool'
pkg-config = 'pkg-config'
[host_machine]
system = 'windows'
cpu_family = '$ARCH'
cpu = '$ARCH'
endian = 'little'
EOF
  MESON_CROSS=(--cross-file "$WORK/cross.txt")
  CMAKE_CROSS=(-DCMAKE_SYSTEM_NAME=Windows -DCMAKE_SYSTEM_PROCESSOR=$ARCH -DCMAKE_C_COMPILER=$T_CC -DCMAKE_CXX_COMPILER=$T_CXX
    -DCMAKE_RC_COMPILER=$HOST-windres "-DCMAKE_FIND_ROOT_PATH=$PREFIX")
  CONFIGURE_CROSS=(--host=$HOST CC=$T_CC CXX=$T_CXX)
fi

run() { # name command...
  local name=$1; shift
  echo "Building $name"
  "$@" >"$WORK/$name.log" 2>&1 || { tail -40 "$WORK/$name.log"; echo "$name failed; log: $WORK/$name.log" >&2; exit 1; }
}
meson_lib() { # name [options...]
  local name=$1; shift
  run "$name" sh -ec 'src=$1 out=$2 prefix=$3 cores=$4; shift 4
    meson setup "$out" "$src" --prefix "$prefix" --libdir lib --buildtype release \
      --default-library static --wrap-mode nodownload "$@"
    ninja -C "$out" -j"$cores" install' _ "$DEPS/$name" "$WORK/$name" "$PREFIX" "$CORES" "${MESON_CROSS[@]}" "$@"
}
cmake_lib() { # name [options...]
  local name=$1; shift
  run "$name" sh -ec 'src=$1 out=$2 prefix=$3 cores=$4; shift 4
    cmake -S "$src" -B "$out" -G Ninja -DCMAKE_BUILD_TYPE=Release "-DCMAKE_INSTALL_PREFIX=$prefix" \
      -DCMAKE_INSTALL_LIBDIR=lib -DBUILD_SHARED_LIBS=OFF -DCMAKE_POSITION_INDEPENDENT_CODE=ON \
      -DCMAKE_POLICY_VERSION_MINIMUM=3.5 "$@"
    ninja -C "$out" -j"$cores" install' _ "$DEPS/$name" "$WORK/$name" "$PREFIX" "$CORES" "${CMAKE_CROSS[@]}" "$@"
}

if [ "$TARGET" = windows ]; then
  zlib() { cd "$DEPS/zlib" && make -f win32/Makefile.gcc clean && make -f win32/Makefile.gcc PREFIX="$HOST-" CC="$T_CC" \
    BINARY_PATH="$PREFIX/bin" INCLUDE_PATH="$PREFIX/include" LIBRARY_PATH="$PREFIX/lib" libz.a install; }
  run zlib bash -ec "$(declare -f zlib); $(declare -p DEPS PREFIX HOST T_CC); zlib"
  # One source file; its own build makes only a DLL.
  winiconv() { cd "$WORK" && $T_CC $CFLAGS -c "$DEPS/win-iconv/win_iconv.c" -o win_iconv.o &&
    mkdir -p "$PREFIX/lib" "$PREFIX/include" && $HOST-ar rcs "$PREFIX/lib/libiconv.a" win_iconv.o && cp "$DEPS/win-iconv/iconv.h" "$PREFIX/include/"; }
  run win-iconv bash -ec "$(declare -f winiconv); $(declare -p WORK DEPS PREFIX HOST T_CC CFLAGS); winiconv"
fi
NV=(--enable-ffnvcodec --enable-nvdec --enable-cuvid)
[ "$ARCH" = x86_64 ] || NV=()
run nv-codec-headers make -C "$DEPS/nv-codec-headers" PREFIX="$PREFIX" install
meson_lib dav1d -Denable_tests=false -Denable_tools=false

cmake_lib uchardet -DBUILD_BINARY=OFF

HAS_TLS=0
HAS_XML2=0
if [ "$TARGET" = windows ]; then
  FF=(--enable-cross-compile --target-os=mingw32 --arch=$ARCH --cross-prefix=$HOST- --cc=$T_CC
    --cxx=$T_CXX --pkg-config=pkg-config --pkg-config-flags=--static --enable-d3d11va --enable-dxva2
    --enable-schannel)
  HAS_TLS=1
else
  FF=(--enable-pic --enable-vaapi --enable-libdrm)
  if pkg-config --exists gnutls; then FF+=(--enable-gnutls); HAS_TLS=1; fi
  if pkg-config --exists libxml-2.0; then FF+=(--enable-libxml2); HAS_XML2=1; fi
fi
ffmpeg() {
  mkdir -p "$WORK/ffmpeg" && cd "$WORK/ffmpeg"
  # --disable-everything + allowlist drops hundreds of unused legacy/game/broadcast codecs
  # and containers; --enable-hwaccels and --enable-bsfs keep hwdec and packet framing working.
  # The encoders write thumbnails/screenshots; the filters are the ones mpv adds by itself.
  local decoders="h264,hevc,av1,libdav1d,vp8,vp9,mpeg1video,mpeg2video,mpeg4,msmpeg4v1,msmpeg4v2,msmpeg4v3,wmv1,wmv2,wmv3,vc1,theora,flv,h263,h263i,h263p,rv30,rv40,prores,ffv1,huffyuv,utvideo,rawvideo,mjpeg,png,webp,bmp,gif,tiff"
  decoders+=",aac,aac_latm,ac3,eac3,dca,truehd,mlp,opus,vorbis,flac,alac,ape,wavpack,tta,tak,mp1,mp1float,mp2,mp2float,mp3,mp3float,mp3adu,mp3adufloat,mp3on4,mp3on4float,wmav1,wmav2,wmapro,wmavoice,wmalossless,amrnb,amrwb,cook,sipr,ra_144,ra_288,pcm_s16le,pcm_s16be,pcm_s24le,pcm_s24be,pcm_s32le,pcm_s32be,pcm_u8,pcm_s8,pcm_f32le,pcm_f32be,pcm_f64le,pcm_f64be,pcm_alaw,pcm_mulaw,pcm_bluray,pcm_dvd,pcm_s16le_planar,adpcm_ms,adpcm_ima_wav,adpcm_ima_qt,adpcm_swf"
  decoders+=",ass,ssa,subrip,srt,text,movtext,webvtt,pgssub,dvdsub,dvbsub,xsub,ccaption,microdvd,mpl2,pjs,realtext,sami,stl,subviewer,subviewer1,vplayer,jacosub"
  local demuxers="matroska,mov,avi,mpegts,mpegps,mpegvideo,flv,live_flv,ogg,asf,asf_o,rm,mp3,flac,wav,aiff,aac,ac3,eac3,dts,dtshd,truehd,mlp,ape,wv,tta,caf,hls,concat,srt,ass,webvtt,vobsub,sup,microdvd,mpl2,pjs,realtext,sami,stl,subviewer,subviewer1,vplayer,jacosub,lrc,image2,mjpeg,image_png_pipe,image_jpeg_pipe,image_webp_pipe,image_bmp_pipe,image_gif_pipe,image_tiff_pipe,gif,h264,hevc,av1,ivf,mxf,nut"
  [ "$HAS_XML2" = 1 ] && demuxers+=",dash"
  local parsers="h264,hevc,av1,vp8,vp9,vp3,mpegvideo,mpeg4video,h263,vc1,rv34,mjpeg,png,webp,bmp,gif,aac,aac_latm,ac3,dca,mlp,opus,vorbis,flac,mpegaudio,cook,sipr,tak,dvdsub,dvbsub"
  local protocols="file,http,httpproxy,tcp,pipe,data,crypto,subfile"
  [ "$HAS_TLS" = 1 ] && protocols+=",https,tls"
  "$DEPS/ffmpeg/configure" --prefix="$PREFIX" --enable-static --disable-shared "${FF[@]}" \
    --disable-autodetect --enable-zlib --enable-libdav1d \
    "${NV[@]}" \
    --disable-debug --disable-doc --disable-programs --disable-everything \
    --enable-hwaccels --enable-bsfs \
    --enable-encoder=mjpeg,png \
    --enable-filter=scale,format,aformat,aresample,bwdif,yadif,rotate,transpose,hflip,vflip \
    --enable-protocol="$protocols" \
    --enable-demuxer="$demuxers" \
    --enable-parser="$parsers" \
    --enable-decoder="$decoders" \
    --extra-cflags="$CFLAGS"
  make -j"$CORES" install
}
run ffmpeg bash -ec "$(declare -f ffmpeg); $(declare -p WORK DEPS PREFIX CORES FF NV CFLAGS HAS_TLS HAS_XML2); ffmpeg"

meson_lib freetype -Dharfbuzz=disabled -Dbrotli=disabled -Dbzip2=disabled -Dpng=disabled
meson_lib fribidi -Dtests=false -Ddocs=false -Dbin=false
meson_lib harfbuzz -Dtests=disabled -Ddocs=disabled -Dutilities=disabled -Dglib=disabled \
  -Dgobject=disabled -Dicu=disabled -Dcairo=disabled -Dchafa=disabled

libass() {
  rm -rf "$WORK/libass" && cp -a "$DEPS/libass" "$WORK/libass" && cd "$WORK/libass"
  ./autogen.sh
  ./configure --prefix="$PREFIX" --with-pic --enable-static --disable-shared "${CONFIGURE_CROSS[@]}"
  make -j"$CORES" install
}
run libass bash -ec "$(declare -f libass); $(declare -p WORK DEPS PREFIX CORES CONFIGURE_CROSS); libass"

meson_lib libplacebo -Dvulkan=disabled -Ddemos=false -Dtests=false -Dlcms=disabled -Dshaderc=disabled \
  -Dglslang=disabled -Dunwind=disabled
sed -i '/^Libs:/ s|$| -lstdc++|' "$PREFIX/lib/pkgconfig/libplacebo.pc"

NVDEC=enabled
[ "$ARCH" = x86_64 ] || NVDEC=disabled
MPV=(--default-library shared -Dlibmpv=true -Dcplayer=false -Dbuild-date=false -Dauto_features=disabled
  -Dgl=enabled -Dplain-gl=enabled -Dcuda-hwaccel=$NVDEC -Dcuda-interop=$NVDEC
  -Diconv=enabled -Duchardet=enabled -Dzlib=enabled)

if [ "$TARGET" = windows ]; then
  # On ARM, Windows' MemoryBarrier() is a macro, and mpv calls an OpenGL function of that name.
  gl="$DEPS/mpv/video/out/opengl/ra_gl.c"
  [ "$ARCH" != aarch64 ] || grep -q '^#undef MemoryBarrier' "$gl" ||
    sed -i 's/^#include "ra_gl.h"$/&\n#undef MemoryBarrier/' "$gl"
  export LDFLAGS="$LDFLAGS -Wl,--gc-sections $HIDE -static -static-libgcc -static-libstdc++"
  # By name, or the linker takes the DLL version of the C++ library.
  sed -i "s/-lstdc++/$CXXLIB/g" "$PREFIX"/lib/pkgconfig/*.pc
  meson_lib mpv "${MPV[@]}" -Dgpl=false -Dwin32-threads=enabled -Dd3d-hwaccel=enabled -Dd3d9-hwaccel=enabled \
    -Dgl-win32=enabled -Dgl-dxinterop=enabled -Dgl-dxinterop-d3d9=enabled -Dwasapi=enabled
  $HOST-strip --strip-unneeded "$RESULT"
  # What MSVC's lib.exe needs to make mpv.lib.
  exports="$($HOST-objdump -p "$RESULT" | awk '$NF ~ /^mpv_[a-z0-9_]+$/ {print $NF}' | sort -u)"
  [ -n "$exports" ] || { echo "libmpv-2.dll exports nothing" >&2; exit 1; }
  printf 'LIBRARY libmpv-2.dll\nEXPORTS\n%s\n' "$exports" >"$PREFIX/lib/mpv.def"
  # Only Windows' own DLLs may be left.
  others="$($HOST-objdump -p "$RESULT" | awk '/DLL Name:/ {print tolower($3)}' | grep -E '^lib|^zlib|vulkan|d3dcompiler' || true)"
  [ -z "$others" ] || { echo "libmpv-2.dll needs other DLLs: $others" >&2; exit 1; }
else
  # mpv compiles against a newer libwayland-client than Ubuntu 22.04 has. Only the headers and
  # the scanner matter: the app uses the system's library, like Qt does.
  meson_lib wayland --default-library shared -Dtests=false -Ddocumentation=false -Ddtd_validation=false
  meson_lib wayland-protocols -Dtests=false

  # x11 needs mpv's GPL parts, as in Ubuntu's libmpv; FFmpeg itself stays LGPL.
  export LDFLAGS="-Wl,--gc-sections -Wl,--exclude-libs,ALL -Wl,-Bsymbolic"
  meson_lib mpv "${MPV[@]}" -Dgpl=true -Degl=enabled -Dgbm=enabled -Ddrm=enabled \
    -Dx11=enabled -Dwayland=enabled -Degl-x11=enabled -Degl-wayland=enabled \
    -Dvaapi=enabled -Dvaapi-x11=enabled -Dvaapi-wayland=enabled -Dvaapi-drm=enabled \
    -Dpulse=enabled -Dalsa=enabled
  missing="$(comm -23 \
    <(nm -D --undefined-only "$PREFIX/lib/libmpv.so.2" | awk '$2 ~ /^wl_/ {print $2}' | sort -u) \
    <(for l in client cursor egl; do nm -D --defined-only "$(cc -print-file-name=libwayland-$l.so)"; done | awk 'NF == 3 {print $3}' | sort -u))"
  [ -z "$missing" ] || { echo "libmpv needs a newer Wayland library than this system's: $missing" >&2; exit 1; }
  strip --strip-unneeded "$(readlink -f "$PREFIX/lib/libmpv.so.2")"
  # Everything is inside the one library: apps that link it need nothing else.
  sed -i '/^Requires/d; /^Libs.private/d' "$PREFIX/lib/pkgconfig/mpv.pc"
fi
echo "$STAMP" >"$PREFIX/stamp"
ls -lL "$RESULT"
