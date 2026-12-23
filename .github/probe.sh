#!/bin/bash
# Временная проверка надёжности на эмуляторе
O=shots; mkdir -p $O; exec > $O/run.txt 2>&1
adb() { timeout 60 $(type -P adb) "$@"; }
P=com.danik.vpn; A=$P/.ui.MainActivity
shot() { adb exec-out screencap -p > $O/$1.png; echo "== shot $1 $(date +%T)"; }
ui() { adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb exec-out cat /sdcard/u.xml; }
texts() { ui | grep -oE '(text|content-desc)="[^"]+"' | sort -u | tr '\n' ' '; echo; }
tap() {
  local b=$(ui | tr '>' '\n' | grep -E "(text|content-desc)=\"($1)\"" | tail -1 | grep -oE 'bounds="[^"]+"' | grep -oE '[0-9]+' | tr '\n' ' ')
  set -- "$1" $b
  [ -z "$2" ] && { echo "НЕТ КНОПКИ: $1"; texts; return 1; }
  adb shell input tap $((($2+$4)/2)) $((($3+$5)/2)); echo "tap $1"
}
ip() {
  adb shell "(printf 'GET /cdn-cgi/trace HTTP/1.0\r\nHost: www.cloudflare.com\r\n\r\n'; sleep 3) | nc -w 6 104.16.123.96 80" 2>&1 | tr -d '\r' | grep -E '^(ip|warp|loc)=|rror|nc:' | tr '\n' ' ' | sed 's/^/ADDR4 /'; echo
}
rules() { adb shell ip rule | grep -E 'tun' | tr '\n' ';'; echo; }
tun() { adb shell "ip addr show" | grep -E 'tun[0-9]+:' | cut -c1-60; }
adb logcat -c; $(type -P adb) logcat > $O/logcat.txt 2>/dev/null &
adb install -r app/build/outputs/apk/release/app-release.apk
adb shell am start -W -n $A >/dev/null; sleep 4
tap 'Connect'; sleep 3; tap 'Allow' && sleep 3; tap 'OK'; sleep 7; shot r1-on; texts; ip
echo "### быстрые нажатия: 7 переключений и смена серверов"
for i in 1 2 3 4 5 6 7; do tap 'Connect|Disconnect|Cancel' >/dev/null; done
sleep 8; texts; tun; ip
for s in USA Global USA Global USA Global; do tap $s > /dev/null; done
sleep 9; texts; tun; ip
on() { ui | grep -q 'Protected' && return; tap 'Connect'; for i in 1 2 3 4 5 6; do sleep 3; ui | grep -q 'Protected' && return; done; echo "НЕ ПОДКЛЮЧИЛСЯ"; texts; }
echo "### мимо VPN: одно приложение"
on; tap 'Settings'; sleep 1; tap 'Apps'; sleep 1; tap 'Except'; sleep 3; tap 'Clock|Chrome'; sleep 6; rules; ip; shot r2-except
echo "### только одно приложение (adb должен идти напрямую)"
tap 'Only'; sleep 6; rules; ip; shot r3-only
tap 'All'; sleep 6; rules; ip
adb shell input keyevent BACK; sleep 1
echo "### домашняя сеть напрямую"
tap 'Direct access to home network'; sleep 7; ip; tun; adb shell ip route get 192.168.1.1 uid 2000; adb shell ip route get 8.8.8.8 uid 2000; adb shell ip route get 1.1.1.1 uid 2000
tap 'Direct access to home network'; sleep 5; adb shell ip route get 192.168.1.1 uid 2000
adb shell input keyevent BACK; sleep 1; texts
echo "### процесс убит"
adb root >/dev/null 2>&1; sleep 3; adb wait-for-device; pkill -f "adb logcat"; $(type -P adb) logcat -T 1 >> $O/logcat.txt 2>/dev/null &
sleep 1; adb shell pidof $P; tun; date +%T; adb shell 'kill -9 $(pidof com.danik.vpn)'
for i in 1 2 3 4 5 6 7 8 9 10 11 12 13; do sleep 10; x=$(tun); echo "$(date +%T) pid=$(adb shell pidof $P | tr -d '\r') $x"; [ -n "$x" ] && break; done; sleep 4; ip
adb shell am start -n $A >/dev/null; sleep 4; texts
tap 'Settings'; sleep 1; tap 'Connect on launch'; tap 'Connect when the phone starts'; sleep 1; shot r4-settings; adb shell input keyevent BACK
echo "### плитка"
adb shell am start -n $A >/dev/null; sleep 5; texts
adb shell cmd statusbar add-tile $P/.service.VpnTile; sleep 2
adb shell cmd statusbar click-tile $P/.service.VpnTile; sleep 5; echo "после первого нажатия:"; tun
adb shell cmd statusbar click-tile $P/.service.VpnTile; sleep 7; echo "после второго:"; tun
adb shell cmd statusbar expand-settings; sleep 2; shot r5-tile; adb shell cmd statusbar collapse
echo "### Wi-Fi -> мобильная сеть -> Wi-Fi"
on; adb shell dumpsys connectivity | grep -oE 'NetworkAgentInfo ?\{?.{0,60}(WIFI|MOBILE|CELLULAR|VPN)' | cut -c1-90 | sort -u | head -5
date +%T; adb shell svc wifi disable; sleep 4; for i in 1 2 3; do ip; date +%T; done; texts
adb shell svc wifi enable; sleep 12; ip; date +%T; texts
echo "### сеть пропала совсем и вернулась"
adb shell svc wifi disable; adb shell svc data disable; sleep 10; texts; tun
adb shell svc wifi enable; adb shell svc data enable; date +%T; sleep 12; texts; ip
adb shell 'printf "iptables -I INPUT -p udp -s 162.159.192.140 -j DROP" > /data/local/tmp/in-I; printf "iptables -D INPUT -p udp -s 162.159.192.140 -j DROP" > /data/local/tmp/in-D; printf "iptables -I OUTPUT -p udp -d 162.159.192.140 -j DROP" > /data/local/tmp/out-I; printf "iptables -D OUTPUT -p udp -d 162.159.192.140 -j DROP" > /data/local/tmp/out-D'
silence() {
  echo "### сервер замолчал: $1"
  adb shell sh /data/local/tmp/$1-I; date +%T
  for i in 1 2 3 4 5; do ip; date +%T; texts; done; tun; shot r7-$1
  adb shell sh /data/local/tmp/$1-D; date +%T
  for i in 1 2 3 4 5 6; do sleep 5; date +%T; texts; ui | grep -q Protected && break; done; ip
}
silence in; silence out
echo "### остановка и вход"
adb shell am force-stop $P; sleep 3; echo "force-stop:"; tun; ip
adb shell am start -n $A >/dev/null; sleep 8; echo "автоподключение при входе:"; tun; texts; ip
echo "### перезагрузка"
adb reboot; sleep 10; adb wait-for-device; for i in $(seq 90); do [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ] && break; sleep 2; done
$(type -P adb) logcat > $O/logcat2.txt 2>/dev/null &
for i in $(seq 12); do sleep 10; date +%T; adb shell pidof $P; x=$(tun); echo "$x"; [ -n "$x" ] && break; done; sleep 8; ip; shot r6-boot
echo "### долгая работа: 4 минуты с выключенным экраном"
on; adb shell input keyevent 26; for i in 1 2 3 4; do sleep 50; date +%T; ip; done; adb shell input keyevent 224; adb shell wm dismiss-keyguard; adb shell input keyevent 82; sleep 2; date +%T; ip; texts
sleep 2; kill $(jobs -p); pkill -f "adb logcat"
cat $O/logcat.txt $O/logcat2.txt | grep -B1 -A14 'FATAL EXCEPTION' | grep -A14 "$P" | head -60
grep -hE 'DanikVPN|ANR in|panic|SIGSEGV|Fatal signal' $O/logcat*.txt | grep -iE 'danik|panic|signal' | head -30
gzip -f $O/logcat*.txt
