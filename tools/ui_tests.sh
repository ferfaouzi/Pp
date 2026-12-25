#!/bin/sh
# Tests sur l'appareil visible par adb. Attention : les données de l'application de test (.debug) sont effacées.
# Chaque parcours part d'une application vierge. Captures : build/screens. Code de sortie non nul si un test échoue.
cd "$(dirname "$0")/../android" || exit 1
P=tn.tunisoum.app.debug; R=$P.test/androidx.test.runner.AndroidJUnitRunner; bad=0
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest || exit 1
adb install -r -g app/build/outputs/apk/debug/app-debug.apk && adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk || exit 1
mkdir -p build/screens
run() { out=$(adb shell am instrument -w -e "$1" "$2" "$R"); echo "$out" | grep -q '^OK (' && echo "OK     $2" || { echo "ÉCHEC  $2"; echo "$out"; bad=1; }; }
adb shell pm clear $P >/dev/null; run package tn.tunisoum.app.data
for t in $(sed -n 's/.*@Test fun \([A-Za-z]*\).*/\1/p' app/src/sharedTest/java/tn/tunisoum/app/ScreensTest.kt); do
    adb shell pm clear $P >/dev/null; run class "tn.tunisoum.app.ScreensTest#$t"
    adb pull "/sdcard/Android/data/$P/files/screens/." build/screens/ >/dev/null 2>&1
done
exit $bad
