#!/usr/bin/env bash
# Test zdieľania, upozornení a widgetu v emulátore Androidu proti emulátoru Firebase.
set -u
mkdir -p spustenie
adb install -r app-debug.apk && adb install -r app-debug-androidTest.apk || exit 1
adb shell pm grant sk.kvz.priestor android.permission.POST_NOTIFICATIONS
adb logcat -c
firebase/test/node_modules/.bin/firebase emulators:exec --only auth,firestore --project td-app-67ad6 \
  "adb shell am instrument -w sk.kvz.priestor.test/androidx.test.runner.AndroidJUnitRunner" | tee spustenie/test.txt
adb pull /sdcard/Android/data/sk.kvz.priestor/files spustenie/obrazovky || true
adb logcat -d > spustenie/logcat-funkcie.txt
grep -q '^OK (' spustenie/test.txt || { grep -E 'Repo|SyncWorker|AndroidRuntime|Glance' spustenie/logcat-funkcie.txt | tail -40; exit 1; }
