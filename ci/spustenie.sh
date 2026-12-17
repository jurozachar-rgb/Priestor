#!/usr/bin/env bash
# Overí v emulátore, že sa aplikácia spustí a nespadne: hlavná obrazovka, kontrola na pozadí, výber obsahu widgetu.
set -u
P=sk.kvz.priestor
mkdir -p spustenie
adb install -r "$1" || exit 1
adb logcat -c
adb shell pm grant $P android.permission.POST_NOTIFICATIONS
adb shell am start -W -n $P/.MainActivity
sleep 15
adb exec-out screencap -p > spustenie/1-start.png
adb shell input keyevent KEYCODE_HOME
sleep 5
adb shell am start -W -n $P/.widget.WidgetConfigActivity --ei appWidgetId 1
sleep 5
adb exec-out screencap -p > spustenie/2-widget.png
adb shell dumpsys jobscheduler $P > spustenie/jobs.txt
adb shell dumpsys appwidget | grep -i priestor > spustenie/widget.txt
adb logcat -d > spustenie/logcat.txt
echo "--- widget v systéme:"; cat spustenie/widget.txt
echo "--- práca na pozadí:"; grep -E 'WM-WorkerWrapper|SyncWorker|IdleCheck' spustenie/logcat.txt | head -20
if grep -A15 "FATAL EXCEPTION" spustenie/logcat.txt | grep -q "$P"; then
  echo "Aplikácia spadla:"; grep -A40 "FATAL EXCEPTION" spustenie/logcat.txt; exit 1
fi
grep -q PriestorWidgetReceiver spustenie/widget.txt || { echo "Systém widget nepozná."; exit 1; }
adb shell pidof $P > /dev/null || { echo "Aplikácia nebeží."; exit 1; }
echo "Spustenie v poriadku."
