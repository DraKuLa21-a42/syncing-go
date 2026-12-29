#!/usr/bin/env bash
# Ставить APK на емулятор, імітує папки месенджерів і перевіряє, що ядро їх бачить.
set -uo pipefail
apk=$1
pkg=io.github.drakula21a42.syncthing
s=/sdcard
fail() { echo "ПОМИЛКА: $1"; adb logcat -d -s STClient AndroidRuntime | tail -60; exit 1; }
wait_log() { # шаблон, секунди
  for _ in $(seq "$2"); do adb logcat -d -s STClient | grep -q "$1" && return 0; sleep 1; done
  return 1
}

adb install -r "$apk" || exit 1
for d in "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images" Pictures/Telegram Pictures/Viber; do
  adb shell "mkdir -p '$s/$d' && echo test > '$s/$d/a.jpg' && echo test > '$s/$d/b.jpg'"
done
adb shell appops set --uid $pkg MANAGE_EXTERNAL_STORAGE allow
adb shell pm grant $pkg android.permission.POST_NOTIFICATIONS || true
adb logcat -c
adb shell am start -W -n $pkg/.MainActivity
wait_log "API готовий" 60 || fail "ядро не запустилося"
wait_log "Viber:" 30 || fail "немає звіту про папки"
sleep 2
log=$(adb logcat -d -s STClient)
echo "$log"
for p in Android/media/com.whatsapp Pictures/Telegram Pictures/Viber; do
  grep -q "$p: файлів 2, ядро бачить: так" <<<"$log" || fail "не видно $p"
done

# Вбите ядро має піднятися саме.
adb logcat -c
adb root >/dev/null 2>&1; adb wait-for-device
adb shell pkill -9 -f libsyncthing.so
wait_log "API готовий" 60 || fail "ядро не перезапустилося після збою"
echo "УСПІХ: ядро працює, папки видно, перезапуск після збою працює"
