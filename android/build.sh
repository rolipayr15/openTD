#!/bin/bash
set -euo pipefail
cd android
bin="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin"
tools="$ANDROID_HOME/build-tools/35.0.0"
sdk="$ANDROID_HOME/platforms/android-35/android.jar"
mkdir -p lib/arm64-v8a classes assets
javac --release 8 -d checks Catalog.java Library.java MapStore.java CatalogTest.java
java -ea -cp checks org.opentd.beta.CatalogTest
python3 demo.py
unzip -o beacon.zip beacon.vox
unzip -o bridge.zip bridge.vox main.lua
cp bridge.zip beacon.zip LUA-LICENSE.txt ../LICENSE assets/
curl --retry 3 -fsSL https://www.lua.org/ftp/lua-5.1.5.tar.gz -o lua.tar.gz
echo '2640fc56a795f29d28ef15e13c34a47e223960b0240e8cb0a82d9b0738695333  lua.tar.gz' | sha256sum -c
tar xzf lua.tar.gz
src=lua-5.1.5/src
make -C "$src" generic
(cd ../telemetry && ../android/lua-5.1.5/src/lua test.lua && ../android/lua-5.1.5/src/lua test_export.lua)
files=("$src"/{lapi,lcode,ldebug,ldo,ldump,lfunc,lgc,llex,lmem,lobject,lopcodes,lparser,lstate,lstring,ltable,ltm,lundump,lvm,lzio,lauxlib}.c)
gcc -O2 -c "${files[@]}"
g++ -std=c++17 -I"$src" -DHOST engine.cpp ../volume.cpp *.o -o test-engine
./test-engine
"$bin/aarch64-linux-android24-clang" -O2 -fPIC -c "${files[@]}"
"$bin/aarch64-linux-android24-clang++" -std=c++17 -I"$src" -static-libstdc++ -shared -O2 -fPIC -Wl,-z,max-page-size=16384 engine.cpp ../volume.cpp *.o -lGLESv3 -o lib/arm64-v8a/libopentd.so
javac --release 8 -classpath "$sdk" -d classes Catalog.java Library.java MapStore.java Studio.java Launcher.java Home.java
"$tools/d8" --min-api 24 --lib "$sdk" --output . classes/org/opentd/beta/*.class
"$tools/aapt" package -f -M AndroidManifest.xml -I "$sdk" -A assets -F base.apk
zip -q base.apk classes.dex lib/arm64-v8a/libopentd.so
"$tools/zipalign" -f 4 base.apk aligned.apk
