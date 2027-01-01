#!/usr/bin/env bash
# Builds the PS3 core for PlaySurf: libarmsx3-core.so (ARMSX3, RPCS3 for ARM64) and its JNI
# glue libarmsx3-jni.so, for arm64-v8a. Runs on Linux (WSL on Windows).
#
#   scripts/build-core.sh            # clone/update, patch, configure, build, stage
#
# The ARMSX3 commit is pinned in core/armsx3.rev; PlaySurf's own changes to it are the
# patches in core/patches/, applied in order. The build tree lives outside the repository
# ($WORK, default ~/playsurf-build): the sources with submodules are ~4 GB, the build more.
#
# Output: android/app/src/main/jniLibs/arm64-v8a/{libarmsx3-core.so,libarmsx3-jni.so},
# stripped, and dist/core-version.txt. Then build the APK with scripts/build-apk.sh.
set -euo pipefail

REPO="$(cd "$(dirname "$0")/.." && pwd)"
WORK="${WORK:-$HOME/playsurf-build}"
SRC="$WORK/ARMSX3"
JOBS="${JOBS:-$(nproc)}"
REV="$(tr -d ' \n' < "$REPO/core/armsx3.rev")"

# Versions the ARMSX3 CI uses (.github/workflows/armsx3.yml). NDK 29, not 28: clang 19
# fails rpcs3_emu with -Wreturn-type (see android/configure.sh upstream).
NDK_VERSION=29.0.14206865
NDK_ZIP=android-ndk-r29-linux.zip
CMAKE_VERSION=3.30.5
ANDROID_API=33
ARM_MARCH=armv8.2-a+dotprod+fp16
LIBRASHADER_PIN=87e8a97b50516d997defeaa168173dcd185d4022
ADRENOTOOLS_PIN=8fae8ce254dfc1344527e05301e43f37dea2df80

mkdir -p "$WORK/dl"

# ------------------------------------------------------------------ toolchain

SDK="$WORK/sdk"
NDK="$SDK/ndk/$NDK_VERSION"
CM="$SDK/cmake/$CMAKE_VERSION/bin"
if [ ! -x "$NDK/ndk-build" ]; then
    echo "== NDK $NDK_VERSION"
    [ -f "$WORK/dl/$NDK_ZIP" ] || curl -fL --retry 3 -o "$WORK/dl/$NDK_ZIP" "https://dl.google.com/android/repository/$NDK_ZIP"
    rm -rf "$WORK/ndk-unpack" && mkdir -p "$WORK/ndk-unpack" "$SDK/ndk"
    unzip -q "$WORK/dl/$NDK_ZIP" -d "$WORK/ndk-unpack"
    mv "$WORK/ndk-unpack"/android-ndk-* "$NDK"
    rmdir "$WORK/ndk-unpack"
fi
if [ ! -x "$CM/cmake" ]; then
    echo "== CMake $CMAKE_VERSION"
    tgz="cmake-$CMAKE_VERSION-linux-x86_64.tar.gz"
    [ -f "$WORK/dl/$tgz" ] || curl -fL --retry 3 -o "$WORK/dl/$tgz" "https://github.com/Kitware/CMake/releases/download/v$CMAKE_VERSION/$tgz"
    mkdir -p "$SDK/cmake/$CMAKE_VERSION"
    tar -xzf "$WORK/dl/$tgz" -C "$SDK/cmake/$CMAKE_VERSION" --strip-components=1
fi
# upstream's configure.sh takes ninja from the same folder as cmake
[ -x "$CM/ninja" ] || ln -sf "$(command -v ninja)" "$CM/ninja"

# ------------------------------------------------------------------ sources

if [ ! -d "$SRC/.git" ]; then
    git clone https://github.com/ARMSX2/ARMSX3.git "$SRC"
fi
cd "$SRC"
if [ "$(git rev-parse HEAD)" != "$REV" ]; then
    echo "== ARMSX3 $REV"
    git fetch --depth 1 origin "$REV"
    git reset -q --hard "$REV"
    rm -f .playsurf-patches
fi
git submodule update --init --recursive --depth 1 --jobs 8

pin() { # dir url commit
    if [ "$(git -C "$1" rev-parse HEAD 2>/dev/null)" != "$3" ]; then
        rm -rf "$1"
        git init -q "$1"
        git -C "$1" fetch -q --depth 1 "$2" "$3"
        git -C "$1" checkout -q FETCH_HEAD
        git -C "$1" submodule update -q --init --depth 1
    fi
}
pin 3rdparty/librashader https://github.com/SnowflakePowered/librashader.git "$LIBRASHADER_PIN"
pin android/armsx3-ui/app/src/main/cpp/libadrenotools https://github.com/bylaws/libadrenotools.git "$ADRENOTOOLS_PIN"

# PlaySurf patches: re-applied from a clean tree whenever the set changes
shopt -s nullglob
PATCHES=("$REPO"/core/patches/*.patch)
SUM="$(cat /dev/null "${PATCHES[@]}" | sha256sum | cut -d' ' -f1)"
if [ "$(cat .playsurf-patches 2>/dev/null)" != "$SUM" ]; then
    git reset -q --hard "$REV"
    for p in "${PATCHES[@]}"; do
        echo "== patch $(basename "$p")"
        git apply --whitespace=nowarn "$p"
    done
    echo "$SUM" > .playsurf-patches
fi

# ------------------------------------------------------------------ core

export ANDROID_HOME="$SDK" NDK_VERSION CMAKE_VERSION ANDROID_API
export PATH="$CM:$PATH"
bash android/stamp-git-version.sh
# No C++20 module scanning: RPCS3 has no modules, and the scan puts "@<obj>.modmap" response
# files in the compile commands, which android/spu_codegen_identity.py replays outside ninja.
if [ ! -f build-android/build.ninja ] || ! grep -q '^CMAKE_CXX_SCAN_FOR_MODULES:BOOL=OFF' build-android/CMakeCache.txt; then
    echo "== configure"
    bash android/configure.sh -DARMSX3_ARM_MARCH="$ARM_MARCH" -DCMAKE_CXX_SCAN_FOR_MODULES=OFF
fi
echo "== build core ($JOBS jobs)"
ninja -C build-android -j "$JOBS" android/libarmsx3-core.so

# ------------------------------------------------------------------ JNI glue

echo "== build JNI glue"
"$CM/cmake" -S "$REPO/native" -B "$WORK/build-jni" -G Ninja \
    -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM="android-$ANDROID_API" -DANDROID_STL=c++_static \
    -DCMAKE_BUILD_TYPE=Release -DCMAKE_MAKE_PROGRAM="$CM/ninja" \
    -DARMSX3_DIR="$SRC" > /dev/null
# plus adrenotools' hook libraries, which load a custom Vulkan driver (Turnip)
ninja -C "$WORK/build-jni" -j "$JOBS" armsx3-jni hook_impl main_hook file_redirect_hook gsl_alloc_hook

# ------------------------------------------------------------------ stage

STRIP="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip"
OUT="$REPO/android/app/src/main/jniLibs/arm64-v8a"
mkdir -p "$OUT" "$REPO/dist"
"$STRIP" --strip-unneeded -o "$OUT/libarmsx3-core.so" build-android/android/libarmsx3-core.so
"$STRIP" --strip-unneeded -o "$OUT/libarmsx3-jni.so" "$WORK/build-jni/libarmsx3-jni.so"
for h in hook_impl main_hook file_redirect_hook gsl_alloc_hook; do
    "$STRIP" --strip-unneeded -o "$OUT/lib$h.so" "$(find "$WORK/build-jni" -name "lib$h.so" | head -1)"
done
echo "armsx3 $REV patches $SUM" > "$REPO/dist/core-version.txt"
# the core's own overlay images (button glyphs, save icons), copied to <root>/config/Icons by the app
ASSETS="$REPO/android/app/src/main/assets"
rm -rf "$ASSETS/Icons" && mkdir -p "$ASSETS" && cp -r bin/Icons "$ASSETS/Icons"
ls -lh "$OUT"
