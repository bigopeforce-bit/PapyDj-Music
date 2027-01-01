#!/usr/bin/env bash
# Build the Android third-party native dependencies for papydj_pro_dj:
#   Oboe (official Google Maven AAR), Rubber Band (upstream meson), Essentia (upstream waf, KISS FFT).
# Outputs headers and per-ABI libraries under app/src/main/cpp/third_party/.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
TP="$ROOT/app/src/main/cpp/third_party"
WORK="${PRODJ_BUILD_WORK:-/tmp/opencode/prodj-third-party}"
ABIS=(arm64-v8a x86_64)
API=26
OBOE_VERSION=1.9.0

ANDROID_SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$ROOT/.android-sdk}}"
if [[ -z "${ANDROID_NDK_HOME:-}" ]]; then
  if [[ -d "$ANDROID_SDK/ndk/27.0.12077973" ]]; then
    NDK="$ANDROID_SDK/ndk/27.0.12077973"
  else
    NDK="$(ls -1 "$ANDROID_SDK/ndk" 2>/dev/null | sort -V | tail -1)"
  fi
fi
NDK="${ANDROID_NDK_HOME:-$NDK}"
TOOLCHAIN="$NDK/toolchains/llvm/prebuilt/linux-x86_64"

if [[ ! -x "$TOOLCHAIN/bin/clang" ]]; then
  echo "NDK clang not found at $TOOLCHAIN/bin/clang (set ANDROID_SDK_ROOT / ANDROID_NDK_HOME)" >&2
  ls -la "$ANDROID_SDK" 2>/dev/null || true
  find "$ANDROID_SDK/ndk" -maxdepth 4 -name clang 2>/dev/null | head -5 || true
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
if [[ ! -f "$WORK/rubberband.tar.gz" ]]; then
  curl -fsSL "https://github.com/breakfastquay/rubberband/archive/refs/heads/master.tar.gz" -o "$WORK/rubberband.tar.gz"
fi
rm -rf "$WORK/rubberband" && mkdir -p "$WORK/rubberband"
tar -xzf "$WORK/rubberband.tar.gz" -C "$WORK/rubberband" --strip-components=1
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
  rm -rf "$WORK/rb-build-$abi"
done

echo "==> Essentia (upstream waf, static, KISS FFT, minimal algorithm set)"
if ! pkg-config --exists eigen3; then
  echo "eigen3 headers are required (install libeigen3-dev)" >&2
  exit 1
fi
if [[ ! -f "$WORK/essentia.tar.gz" ]]; then
  curl -fsSL "https://github.com/MTG/essentia/archive/refs/heads/master.tar.gz" -o "$WORK/essentia.tar.gz"
fi
rm -rf "$WORK/essentia" && mkdir -p "$WORK/essentia"
tar -xzf "$WORK/essentia.tar.gz" -C "$WORK/essentia" --strip-components=1
# Transitive closure of RhythmExtractor2013 (multifeature) and KeyExtractor,
# computed from Essentia's AlgorithmFactory::create() calls. Building only these
# keeps CI disk usage and build time low instead of compiling all 283 algos.
ESSENTIA_ALGOS="AutoCorrelation,BeatTrackerDegara,BeatTrackerMultiFeature,BpmRubato,CartesianToPolar,ERBBands,FFT,Flux,FrameCutter,HFC,HPCP,IIR,Key,KeyExtractor,Magnitude,MelBands,MovingAverage,NoiseAdder,OnsetDetection,OnsetDetectionGlobal,PeakDetection,RhythmExtractor2013,Scale,SpectralPeaks,SpectralWhitening,Spectrum,TempoTapDegara,TempoTapMaxAgreement,TriangularBands,Windowing"
EIGEN_INC="$(pkg-config --variable=includedir eigen3 || true)"
if [[ ! -d "$EIGEN_INC/Eigen" ]]; then
  EIGEN_INC="/usr/include/eigen3"
fi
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
exec "$TOOLCHAIN/bin/${target}${API}-clang++" --target=${target}${API} --sysroot="$TOOLCHAIN/sysroot" "\$@"
EOF
  ln -sf "$TOOLCHAIN/bin/llvm-ar" "$wrapper/ar"
  ln -sf "$TOOLCHAIN/bin/llvm-ranlib" "$wrapper/ranlib"
  chmod +x "$wrapper/clang" "$wrapper/clang++"
  echo "==> waf wrapper for $abi:"
  ls -la "$wrapper"
  echo "==> wrapper sanity (clang / clang++):"
  if "$wrapper/clang" --version >/dev/null 2>&1; then echo "clang ok"; else echo "clang broken"; fi
  if "$wrapper/clang++" --version >/dev/null 2>&1; then echo "clang++ ok"; else echo "clang++ broken"; fi

  (
    cd "$WORK/essentia"
    export PATH="$wrapper:$PATH"
    export CXXFLAGS="-fPIC -std=c++11 -I$EIGEN_INC"
    export CFLAGS="-fPIC"
    rm -rf build
    ./waf configure --cross-compile-android --build-static --lightweight= --fft=KISS \
      --mode=default --include-algos="$ESSENTIA_ALGOS" \
      --ignore-algos=Spline,CubicSpline,NNLSChroma,SNR --prefix="$TP/essentia" || cp -f build/config.log "$RUNNER_TEMP/waf-config.log" 2>/dev/null || true
    ./waf -j2 || cp -f build/config.log "$RUNNER_TEMP/waf-config.log" 2>/dev/null || true
  )
  mkdir -p "$TP/essentia/lib/$abi"
  cp "$WORK/essentia/build/src/libessentia.a" "$TP/essentia/lib/$abi/libessentia.a"
  if [[ ! -d "$TP/essentia/include/essentia" ]]; then
    mkdir -p "$TP/essentia/include"
    cp -R "$WORK/essentia/src/essentia" "$TP/essentia/include/"
    cp "$WORK/essentia/src/version.h" "$TP/essentia/include/essentia/"
    # essentia/types.h includes Eigen headers; ship them so the JNI adapter
    # can compile without host include paths.
    cp -R "$EIGEN_INC/Eigen" "$EIGEN_INC/unsupported" "$TP/essentia/include/"
  fi
  rm -rf "$WORK/essentia/build"
done

echo "==> Pro DJ third-party libraries ready at $TP"
find "$TP" -name '*.a' -o -name '*.so' | sort
for abi in "${ABIS[@]}"; do
  for required in \
    "oboe/include/oboe/Oboe.h" \
    "oboe/lib/$abi/liboboe.so" \
    "essentia/include/essentia/essentia.h" \
    "essentia/lib/$abi/libessentia.a" \
    "rubberband/include/rubberband/RubberBandStretcher.h" \
    "rubberband/lib/$abi/librubberband.a"; do
    if [[ ! -e "$TP/$required" ]]; then
      echo "missing required third-party artifact: $TP/$required" >&2
      exit 1
    fi
  done
done
echo "==> disk usage after third-party build:"
df -h / /tmp || true
