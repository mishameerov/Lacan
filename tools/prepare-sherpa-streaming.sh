#!/bin/sh
# Sherpa-ONNX Apache-2.0 fork; ONNX Runtime MIT. Sources and dependency
# license texts are retained in .tools/sherpa-streaming and packaged in AAR assets.
# CPU/greedy-search, arm64-v8a only. Use filesystem models, modelType=gigaam_v4.
# Requires Android SDK 36, NDK 27.2.12479018, CMake >=3.24, Gradle 8.13,
# JDK 21 and network access on the first run. Override paths with environment.
set -eu
cd "$(dirname "$0")/.."
ROOT=$PWD
WORK="$ROOT/.tools/sherpa-streaming"
REV=411c7c3ed6232348add92537fdfd61f7f5b6588d
SOURCE="$WORK/sherpa-onnx-$REV"
SDK=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}
NDK=${ANDROID_NDK:-$SDK/ndk/27.2.12479018}
CMAKE=${CMAKE:-$WORK/host/bin/cmake}
GRADLE=${GRADLE:-$ROOT/.tools/gradle-8.13/bin/gradle}
JAVA_HOME=${JAVA_HOME:-$ROOT/.tools/jdk21/Contents/Home}
export JAVA_HOME
export GRADLE_USER_HOME=${GRADLE_USER_HOME:-$ROOT/.tools/gradle-home}
mkdir -p "$WORK" "$ROOT/app/libs"
if [ ! -x "$CMAKE" ]; then
  python3 -m venv "$WORK/host"
  if [ "$(uname -s)" = Darwin ]; then
    wheel="$WORK/cmake-3.31.10-py3-none-macosx_10_10_universal2.whl"
    [ -f "$wheel" ] || curl -fL --retry 3 https://files.pythonhosted.org/packages/99/3b/6ed408a99709808df4014bead522e075f0e8d1100e6d886eb5bc30fee04e/cmake-3.31.10-py3-none-macosx_10_10_universal2.whl -o "$wheel"
    echo "ad697643a00d9ba85179590a383c4f7401169b55ebf4b8b2938daf28c6bdeb6d  $wheel" | shasum -a 256 -c -
    "$WORK/host/bin/pip" install --no-index "$wheel"
  else
    "$WORK/host/bin/pip" install 'cmake==3.31.10'
  fi
fi
if [ ! -f "$WORK/source.tar.gz" ]; then
  curl -fL --retry 3 "https://codeload.github.com/ai-babai/sherpa-onnx/tar.gz/$REV" -o "$WORK/source.tar.gz.part"
  mv "$WORK/source.tar.gz.part" "$WORK/source.tar.gz"
fi
echo "fe65abc166974694672b07915bbbc02c486b326e80a8a37d9a9b592097ffbf6d  $WORK/source.tar.gz" | shasum -a 256 -c -
[ -f "$SOURCE/CMakeLists.txt" ] || tar -xzf "$WORK/source.tar.gz" -C "$WORK"
# Local JNI safety patch: translate C++/ORT failures into Java exceptions.
# Keep the verified upstream archive unchanged and apply idempotently to checkout.
python3 - "$SOURCE" <<'PY'
import pathlib, sys
root = pathlib.Path(sys.argv[1]) / 'sherpa-onnx/jni'
def wrap(path, name, fallback=''):
    text = path.read_text()
    marker = 'Java_com_k2fsa_sherpa_onnx_' + name + '('
    start = text.index(marker)
    opening = text.index('{', start)
    depth, end = 1, opening + 1
    while depth:
        depth += (text[end] == '{') - (text[end] == '}')
        end += 1
    body = text[opening+1:end-1]
    if 'Lacan JNI exception boundary' in body:
        return
    signature = text[start:opening].replace('JNIEnv * /*env*/', 'JNIEnv *env')
    patched = ('{ // Lacan JNI exception boundary\n  try {' + body +
               '\n  } catch (const std::exception &e) {\n' +
               '    RethrowCxxExceptionAsJava(env, e, "' + name + ' failed");\n' +
               ('    return ' + fallback + ';\n' if fallback else '') +
               '  }\n}')
    path.write_text(text[:start] + signature + patched + text[end:])
recognizer = root / 'online-recognizer.cc'
for name, fallback in [('OnlineRecognizer_decode', ''),
                       ('OnlineRecognizer_getResult', 'nullptr'),
                       ('OnlineRecognizer_isReady', 'JNI_FALSE'),
                       ('OnlineRecognizer_reset', '')]:
    wrap(recognizer, name, fallback)
stream = root / 'online-stream.cc'
wrap(stream, 'OnlineStream_inputFinished')
text = stream.read_text()
old = '  stream->AcceptWaveform(sample_rate, p, n);'
if 'OnlineStream_acceptWaveform failed' not in text:
    assert old in text
    text = text.replace(old, '''  try {
    stream->AcceptWaveform(sample_rate, p, n);
  } catch (const std::exception &e) {
    env->ReleaseFloatArrayElements(samples, p, JNI_ABORT);
    RethrowCxxExceptionAsJava(env, e, "OnlineStream_acceptWaveform failed");
    return;
  }''', 1)
    stream.write_text(text)
PY
# Upstream CMake pins every FetchContent archive by SHA256, including ORT
# 1.28.2 (01518867f78241138b6aa25925802e843a4fa9085af8d303d49e35bbb52aff4d).
"$CMAKE" -S "$SOURCE" -B "$WORK/build" -G Ninja \
  -DCMAKE_MAKE_PROGRAM="$SDK/cmake/3.22.1/bin/ninja" \
  -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-26 \
  -DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON \
  -DCMAKE_SHARED_LINKER_FLAGS=-Wl,-z,max-page-size=16384 \
  -DCMAKE_BUILD_TYPE=Release -DBUILD_SHARED_LIBS=ON \
  -DSHERPA_ONNX_ENABLE_JNI=ON -DSHERPA_ONNX_ENABLE_TTS=OFF \
  -DSHERPA_ONNX_ENABLE_SPEAKER_DIARIZATION=OFF \
  -DSHERPA_ONNX_ENABLE_BINARY=OFF -DSHERPA_ONNX_ENABLE_C_API=OFF \
  -DSHERPA_ONNX_ENABLE_PORTAUDIO=OFF -DSHERPA_ONNX_ENABLE_WEBSOCKET=OFF
"$CMAKE" --build "$WORK/build" --target sherpa-onnx-jni --parallel "${JOBS:-4}"
PACKAGE="$WORK/aar"
mkdir -p "$PACKAGE/src/main/jniLibs/arm64-v8a" "$PACKAGE/src/main/assets/licenses/sherpa-streaming"
# Includes the ONNX Runtime MIT license and third-party attribution texts.
cp "$ROOT/THIRD_PARTY_NOTICES.md" "$PACKAGE/src/main/assets/licenses/sherpa-streaming/Lacan-THIRD_PARTY_NOTICES.md"
cp "$WORK/build/lib/libsherpa-onnx-jni.so" "$PACKAGE/src/main/jniLibs/arm64-v8a/"
cp "$WORK/build/_deps/onnxruntime-src/jni/arm64-v8a/libonnxruntime.so" "$PACKAGE/src/main/jniLibs/arm64-v8a/"
# The core and decoder dependencies are statically linked by this source build.
# Assert the dynamic closure rather than shipping an AAR with missing libraries.
python3 - "$PACKAGE/src/main/jniLibs/arm64-v8a" "$NDK/toolchains/llvm/prebuilt/darwin-x86_64/bin/llvm-readelf" <<'PY'
import pathlib, re, subprocess, sys
root = pathlib.Path(sys.argv[1])
system = {'libc.so', 'libm.so', 'libdl.so', 'liblog.so', 'libandroid.so', 'libz.so'}
for library in root.glob('*.so'):
    output = subprocess.check_output([sys.argv[2], '-d', str(library)], text=True)
    needed = re.findall(r'\(NEEDED\).*?\[(.*?)\]', output)
    for dependency in needed:
        assert dependency in system or (root / dependency).is_file(), (library.name, dependency)
    print(library.name, 'NEEDED:', ', '.join(needed))
PY
"$NDK/toolchains/llvm/prebuilt/darwin-x86_64/bin/llvm-strip" --strip-unneeded "$PACKAGE"/src/main/jniLibs/arm64-v8a/*.so
# Reject any dependency with a 4KB-only LOAD segment, including prebuilt ORT.
python3 - "$PACKAGE" <<'PY'
import pathlib, struct, sys
for path in pathlib.Path(sys.argv[1]).rglob('*.so'):
    data = path.read_bytes()
    assert data[:6] == b'\x7fELF\x02\x01', path
    offset = struct.unpack_from('<Q', data, 32)[0]
    size, count = struct.unpack_from('<HH', data, 54)
    for index in range(count):
        header = struct.unpack_from('<IIQQQQQQ', data, offset + index * size)
        if header[0] == 1:
            assert header[7] >= 16384, (path, header[7])
            assert (header[2] - header[3]) % 16384 == 0, path
    print('16KB ELF verified:', path.name)
PY
cat > "$PACKAGE/settings.gradle.kts" <<'EOF'
pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositories { google(); mavenCentral() } }
rootProject.name = "sherpa-streaming"
EOF
cat > "$PACKAGE/build.gradle.kts" <<EOF
plugins {
    id("com.android.library") version "8.13.2"
    kotlin("android") version "2.2.21"
}
android {
    namespace = "com.k2fsa.sherpa.onnx"
    compileSdk = 36
    defaultConfig { minSdk = 26; consumerProguardFiles("consumer-rules.pro") }
    sourceSets["main"].java.srcDir("$SOURCE/sherpa-onnx/kotlin-api")
    compileOptions { sourceCompatibility = JavaVersion.VERSION_1_8; targetCompatibility = JavaVersion.VERSION_1_8 }
    kotlinOptions { jvmTarget = "1.8" }
}
EOF
printf 'sdk.dir=%s\n' "$SDK" > "$PACKAGE/local.properties"
printf '<manifest />\n' > "$PACKAGE/src/main/AndroidManifest.xml"
# Native code looks up config classes and fields by their JVM names.
printf '%s\n' '-keep class com.k2fsa.sherpa.onnx.** { *; }' > "$PACKAGE/consumer-rules.pro"
python3 - "$SOURCE" "$WORK/build/_deps" "$PACKAGE/src/main/assets/licenses/sherpa-streaming" <<'PY'
import pathlib, shutil, sys
destination = pathlib.Path(sys.argv[3])
roots = [pathlib.Path(sys.argv[1])] + sorted(pathlib.Path(sys.argv[2]).glob('*-src'))
for root in roots:
    for pattern in ('LICENSE*', 'COPYING*', 'NOTICE*', 'ThirdPartyNotices*'):
        for source in root.glob(pattern):
            if source.is_file():
                shutil.copyfile(source, destination / (root.name + '-' + source.name))
(destination / 'BUILD.txt').write_text('ai-babai/sherpa-onnx commit 411c7c3ed6232348add92537fdfd61f7f5b6588d\nONNX Runtime 1.28.2; CPU arm64-v8a; Android API 26; 16KB ELF alignment\nTTS and speaker diarization disabled.\n')
PY
"$GRADLE" -p "$PACKAGE" --no-daemon --console=plain assembleRelease
cp "$PACKAGE/build/outputs/aar/sherpa-streaming-release.aar" "$ROOT/app/libs/sherpa-onnx-gigaam-v4.aar"
shasum -a 256 "$ROOT/app/libs/sherpa-onnx-gigaam-v4.aar"
