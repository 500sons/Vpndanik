#!/bin/bash
# Временная проверка: проходит по приложению на эмуляторе и снимает экраны
O=shots; mkdir -p $O; exec > >(tee $O/run.txt) 2>&1
P=com.danik.vpn
shot() { adb exec-out screencap -p > $O/$1.png; echo "== shot $1 $(date +%T)"; }
ui() { adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb exec-out cat /sdcard/u.xml; }
texts() { ui | grep -oE '(text|content-desc)="[^"]+"' | sort -u | tr '\n' ' '; echo; }
tap() { # tap <регулярка по тексту>
  local b=$(ui | tr '>' '\n' | grep -E "(text|content-desc)=\"($1)\"" | tail -1 | grep -oE 'bounds="[^"]+"' | grep -oE '[0-9]+' | tr '\n' ' ')
  set -- "$1" $b
  [ -z "$2" ] && { echo "НЕТ КНОПКИ: $1"; texts; return 1; }
  adb shell input tap $((($2+$4)/2)) $((($3+$5)/2)); echo "tap $1"
}
ip() { # адрес, который видят сайты, со стороны другого приложения (adb shell)
  local a=$(adb shell "printf 'GET /cdn-cgi/trace HTTP/1.0\r\nHost: www.cloudflare.com\r\n\r\n' | nc -w 6 104.16.123.96 80" 2>&1 | tr -d '\r')
  echo "ADDR4 $(echo "$a" | grep -E '^(ip|warp|loc)=' | tr '\n' ' ')"
  [ -z "$a" ] && adb shell "nc -w 5 104.16.123.96 80 </dev/null; echo nc=\$?" 2>&1 | head -3
  adb shell "ping -c 2 -W 3 1.1.1.1; ping -c1 -W 3 www.google.com" 2>&1 | grep -E 'received|unknown|PING' | tr '\n' ' '; echo
  adb shell "cat /proc/net/dev" | grep tun | awk '{print "TUN",$1,"rx",$2,"tx",$10}'
}
adb logcat -c; adb logcat > $O/logcat.txt &
adb install -r app/build/outputs/apk/release/app-release.apk
adb shell cmd locale set-app-locales $P --user 0 --locales ru-RU 2>/dev/null
echo "до VPN:"; ip
adb shell am start -W -n $P/.ui.MainActivity; sleep 5
shot 01-off; texts
tap 'Подключить|Connect'; sleep 3; shot 02-permission; texts
tap 'Allow|Разрешить|ALLOW' && { sleep 3; shot 03-consent; texts; }
tap 'OK|ОК'; sleep 1; shot 04-connecting; sleep 7; shot 05-on; texts
echo "с VPN:"; ip; adb shell ip addr show tun0; adb shell ip rule | grep -E 'tun|unreach|prohibit' | head
adb shell dumpsys activity services $P | grep -iE 'isForeground|types=' 
adb shell cmd statusbar expand-notifications; sleep 2; shot 06-notification; adb shell cmd statusbar collapse; sleep 1
tap 'Настройки|Settings'; sleep 2; shot 07-settings; texts
tap 'Приложения|Apps'; sleep 2; shot 08-apps-all
tap 'Кроме|Except'; sleep 3; shot 09-apps-except; texts
adb shell input keyevent BACK; sleep 1
tap 'DNS'; sleep 2; shot 10-dns; tap 'Cloudflare, 1.1.1.1'; sleep 6
echo "после смены DNS:"; ip
adb shell input swipe 500 1700 500 500 300; sleep 1; shot 11-settings-end; texts
tap 'Светлое|Light'; sleep 1; shot 12-light-settings
adb shell input keyevent BACK; sleep 1; shot 13-light-on; texts
tap 'США|USA|United States|Америка'; sleep 5; shot 14-us; ip; sleep 12; shot 15-failover; texts
echo "после запасного:"; ip
adb shell svc wifi disable; adb shell svc data disable; sleep 14; shot 16-nonet; texts
adb shell svc wifi enable; adb shell svc data enable; sleep 25; shot 17-back; texts; ip
adb shell input keyevent HOME; adb shell am kill $P; sleep 3; echo "свёрнуто:"; ip
adb shell am start -W -n $P/.ui.MainActivity >/dev/null; sleep 3
tap 'Отключить|Disconnect'; sleep 4; shot 18-off; texts
echo "выключен:"; ip; adb shell ip addr show tun0
adb shell settings put system user_rotation 1; adb shell settings put system accelerometer_rotation 0; sleep 4; shot 19-landscape
adb shell settings put system user_rotation 0; adb shell settings put system font_scale 1.5; sleep 4; shot 20-bigfont; adb shell settings put system font_scale 1.0
adb shell input keyevent HOME; sleep 2; adb shell input swipe 500 1900 500 500 300; sleep 3; shot 21-launcher
sleep 1; kill %1; grep -cE 'FATAL EXCEPTION' $O/logcat.txt
grep -A25 'FATAL EXCEPTION' $O/logcat.txt | head -80
grep -iE 'danik|awg|amnezia' $O/logcat.txt | tail -80 > $O/app.txt
gzip -f $O/logcat.txt
