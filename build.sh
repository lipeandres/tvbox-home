#!/bin/zsh
# Build tvbox-home.apk with the Android build tools (no Gradle). Usage: ./build.sh [install]
set -e
cd "$(dirname "$0")"
SDK=$HOME/Library/Android/sdk; BT=$SDK/build-tools/35.0.0; AJ=$SDK/platforms/android-35/android.jar
KS=$HOME/.android/debug.keystore
rm -rf build; mkdir -p build/cls
$BT/aapt2 compile --dir res -o build/res.zip
$BT/aapt2 link -o build/base.apk -I $AJ --manifest AndroidManifest.xml --min-sdk-version 23 --target-sdk-version 35 build/res.zip
javac --release 8 -Xlint:-options -cp $AJ -d build/cls src/local/tvbox/home/*.java
$BT/d8 --min-api 23 --lib $AJ --output build $(find build/cls -name '*.class')
cp build/base.apk build/unsigned.apk && (cd build && zip -q unsigned.apk classes.dex)
$BT/zipalign -f 4 build/unsigned.apk build/aligned.apk
$BT/apksigner sign --ks $KS --ks-pass pass:android --key-pass pass:android --out tvbox-home.apk build/aligned.apk 2>/dev/null
ls -la tvbox-home.apk
if [ "$1" = install ]; then adb -s "$(~/.local/bin/tvbox-connect)" install -r tvbox-home.apk; fi
