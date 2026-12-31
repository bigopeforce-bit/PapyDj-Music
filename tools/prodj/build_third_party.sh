#!/usr/bin/env bash
# Build the Android third-party native dependencies for papydj_pro_dj:
#   Oboe (official Google Maven AAR), Rubber Band (upstream meson), Essentia (upstream waf, KISS FFT).
# Outputs headers and per-ABI libraries under app/src/main/cpp/third_party/.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
TP="$ROOT/app/src/main/cpp/third_party"
WORK="${PRODJ_BUILD_WORK:-/tmp/opencode/prodj-third-party}"
ABIS=(arm64-v8a x86_64)
API=26
OBOE_VERSION=1.9.0

ANDROID_SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$ROOT/.android-sdk}}"
NDK="${ANDROID_NDK_HOME:-$ANDROID_SDK/ndk/27.0.12077973}"
TOOLCHAIN="$NDK/toolchains/llvm/prebuilt/linux-x86_64"

if [[ ! -x "$TOOLCHAIN/bin/clang" ]]; then
  echo "NDK clang not found at $TOOLCHAIN/bin/clang (set ANDROID_SDK_ROOT / ANDROID_NDK_HOME)" >&2
  exit 1
fi

mkdir -p "$WORK" "$TP"/{oboe,essentia,rubberband}/{include,lib}

abi_target() {
  case "$1" in
    arm64-v8a) echo "aarch64-linux-android" ;;
    x86_64) echo "x86_64-linux-android" ;;
    *) echo "unsupported ABI: $1" >&2; exit 1 ;;
  esac
}

abi_cpu_family() {
  case "$1" in
    arm64-v8a) echo "aarch64" ;;
    x86_64) echo "x86_64" ;;
  esac
}

echo "==> Oboe $OBOE_VERSION (official AAR)"
if [[ ! -f "$WORK/oboe.aar" ]]; then
  curl -fsSL "https://dl.google.com/dl/android/maven2/com/google/oboe/oboe/$OBOE_VERSION/oboe-$OBOE_VERSION.aar" -o "$WORK/oboe.aar"
fi
rm -rf "$WORK/oboe" && mkdir -p "$WORK/oboe"
unzip -oq "$WORK/oboe.aar" -d "$WORK/oboe"
cp -R "$WORK/oboe/prefab/modules/oboe/include/." "$TP/oboe/include/"
for abi in "${ABIS[@]}"; do
  mkdir -p "$TP/oboe/lib/$abi"
  cp "$WORK/oboe/prefab/modules/oboe/libs/android.$abi/liboboe.so" "$TP/oboe/lib/$abi/liboboe.so"
done

echo "==> Rubber Band (upstream meson, static)"
python3 -m pip install --quiet --disable-pip-version-check meson ninja
if [[ ! -d "$WORK/rubberband/.git" ]]; then
  git clone --quiet --depth 1 https://github.com/breakfastquay/rubberband.git "$WORK/rubberband"
fi
mkdir -p "$TP/rubberband/include"
cp -R "$WORK/rubberband/rubberband" "$TP/rubberband/include/"
for abi in "${ABIS[@]}"; do
  target="$(abi_target "$abi")"
  cat > "$WORK/rb-cross-$abi.ini" <<EOF
[binaries]
c = '$TOOLCHAIN/bin/${target}${API}-clang'
cpp = '$TOOLCHAIN/bin/${target}${API}-clang++'
ar = '$TOOLCHAIN/bin/llvm-ar'
strip = '$TOOLCHAIN/bin/llvm-strip'

[host_machine]
system = 'android'
cpu_family = '$(abi_cpu_family "$abi")'
cpu = '$(abi_cpu_family "$abi")'
endian = 'little'

[properties]
sys_root = '$TOOLCHAIN/sysroot'
EOF
  rm -rf "$WORK/rb-build-$abi"
  meson setup "$WORK/rb-build-$abi" "$WORK/rubberband" \
    --cross-file "$WORK/rb-cross-$abi.ini" \
    -Ddefault_library=static -Dfft=builtin -Dresampler=builtin \
    -Djni=disabled -Dcmdline=disabled -Dtests=disabled -Dvamp=disabled \
    -Dladspa=disabled -Dlv2=disabled
  meson compile -C "$WORK/rb-build-$abi" >/dev/null
  mkdir -p "$TP/rubberband/lib/$abi"
  cp "$WORK/rb-build-$abi/librubberband.a" "$TP/rubberband/lib/$abi/librubberband.a"
done

echo "==> Essentia (upstream waf, static, KISS FFT, minimal algorithm set)"
if ! pkg-config --exists eigen3; then
  echo "eigen3 headers are required (install libeigen3-dev)" >&2
  exit 1
fi
if [[ ! -d "$WORK/essentia/.git" ]]; then
  git clone --quiet --depth 1 https://github.com/MTG/essentia.git "$WORK/essentia"
fi
# Transitive closure of RhythmExtractor2013 (multifeature) and KeyExtractor,
# computed from Essentia's AlgorithmFactory::create() calls. Building only these
# keeps CI disk usage and build time low instead of compiling all 283 algos.
ESSENTIA_ALGOS="AutoCorrelation,BeatTrackerDegara,BeatTrackerMultiFeature,BpmRubato,CartesianToPolar,ERBBands,FFT,Flux,FrameCutter,HFC,HPCP,IIR,Key,KeyExtractor,Magnitude,MelBands,MovingAverage,NoiseAdder,OnsetDetection,OnsetDetectionGlobal,PeakDetection,RhythmExtractor2013,Scale,SpectralPeaks,SpectralWhitening,Spectrum,TempoTapDegara,TempoTapMaxAgreement,TriangularBands,Windowing"
# Copy Eigen headers to a non-/usr path so NDK's --sysroot does not rewrite -I.
EIGEN_INC="$(pkg-config --variable=includedir eigen3)"
rm -rf "$WORK/eigen" "$WORK/pc" && mkdir -p "$WORK/eigen/include/eigen3" "$WORK/pc"
cp -R "$EIGEN_INC/." "$WORK/eigen/include/eigen3/"
cat > "$WORK/pc/eigen3.pc" <<EOF
prefix=$WORK/eigen
includedir=\${prefix}/include/eigen3
Name: eigen3
Description: Eigen header-only linear algebra
Version: 3.4.0
Cflags: -I\${includedir}
EOF
for abi in "${ABIS[@]}"; do
  target="$(abi_target "$abi")"
  wrapper="$WORK/waf-bin-$abi"
  rm -rf "$wrapper" && mkdir -p "$wrapper"
  cat > "$wrapper/clang" <<EOF
#!/usr/bin/env bash
exec "$TOOLCHAIN/bin/${target}${API}-clang" --target=${target}${API} --sysroot="$TOOLCHAIN/sysroot" "\$@"
EOF
  cat > "$wrapper/clang++" <<EOF
#!/usr/bin/env bash
exec "$TOOLCHAIN/bin/${target}${API}-clang++" --target=${target}${API} --sysroot="$TOOLCHAIN/sysroot" -std=c++11 "\$@"
EOF
  ln -sf "$TOOLCHAIN/bin/llvm-ar" "$wrapper/ar"
  ln -sf "$TOOLCHAIN/bin/llvm-ranlib" "$wrapper/ranlib"
  chmod +x "$wrapper/clang" "$wrapper/clang++"

  (
    cd "$WORK/essentia"
    export PATH="$wrapper:$PATH"
    export PKG_CONFIG_PATH="$WORK/pc"
    export CXXFLAGS="-fPIC -std=c++11 -I$WORK/eigen/include/eigen3"
    export CFLAGS="-fPIC"
    rm -rf build
    ./waf configure --cross-compile-android --build-static --lightweight= --fft=KISS \
      --mode=default --include-algos="$ESSENTIA_ALGOS" \
      --ignore-algos=Spline,CubicSpline,NNLSChroma,SNR --prefix="$TP/essentia"
    ./waf -j2
  )
  mkdir -p "$TP/essentia/lib/$abi"
  cp "$WORK/essentia/build/src/libessentia.a" "$TP/essentia/lib/$abi/libessentia.a"
  if [[ ! -d "$TP/essentia/include/essentia" ]]; then
    mkdir -p "$TP/essentia/include"
    cp -R "$WORK/essentia/src/essentia" "$TP/essentia/include/"
    cp "$WORK/essentia/src/version.h" "$TP/essentia/include/essentia/"
  fi
  rm -rf "$WORK/essentia/build"
done

echo "==> Pro DJ third-party libraries ready at $TP"
find "$TP" -name '*.a' -o -name '*.so' | sort
