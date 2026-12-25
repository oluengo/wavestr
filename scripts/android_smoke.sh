#!/usr/bin/env bash
# Prueba de arranque en un emulador (CI): instala el APK, abre la app, espera y busca cierres.
# Deja el resultado como anotaciones de GitHub Actions (cada una, varias líneas unidas con %0A).
set -u
join() { head -${1:-30} | sed 's/%/%25/g' | sed ':a;N;$!ba;s/\n/%0A/g'; }
apk=$(ls ${APK_DIR:-dist}/*.apk | head -1)
bt=$(ls -d "$ANDROID_HOME"/build-tools/* 2>/dev/null | sort -V | tail -1)
pkg=$("$bt/aapt2" dump packagename "$apk" 2>/dev/null | head -1)
act=$("$bt/aapt2" dump badging "$apk" 2>/dev/null | sed -n "s/^launchable-activity: name='\([^']*\)'.*/\1/p" | head -1)
echo "::notice::Android: APK $(basename "$apk") · paquete=$pkg · actividad=$act"
adb install -r -g "$apk" || { echo "::error::Android: no se ha podido instalar el APK"; exit 1; }
# WAV-003: pregunta de la primera vez, Ajustes › Actualizaciones y «Buscar ahora» (en cualquiera de los 3 idiomas).
dump() { adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb shell cat /sdcard/ui.xml; }
# tap "texto1|texto2…": pulsa el primer nodo cuyo texto coincide exactamente.
tap() {
  local xy; xy=$(dump | python3 -c '
import re,sys
names=sys.argv[1].split("|"); x=sys.stdin.read()
for n in re.finditer(r"<node [^>]*>", x):
    t=re.search(r" text=\"([^\"]*)\"", n.group(0)); b=re.search(r"bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", n.group(0))
    if t and b and t.group(1) in names:
        a=list(map(int,b.groups())); print((a[0]+a[2])//2, (a[1]+a[3])//2); break' "$1")
  [ -n "$xy" ] || return 1
  adb shell input tap $xy; sleep 2
}
has() { dump | grep -qE "$1"; }
ui_checks() {
  has "Notify you of new versions\?|¿Te aviso de versiones nuevas\?|T'aviso de versions noves\?" \
    && echo "::notice::Android aviso: sale la pregunta de la primera vez" || { echo "::error::Android aviso: no sale la pregunta de la primera vez"; return 1; }
  tap "No" || return 1
  has "Notify you of new versions\?|¿Te aviso de versiones nuevas\?|T'aviso de versions noves\?" && { echo "::error::Android aviso: la pregunta no se cierra con «No»"; return 1; }
  tap "Settings|Ajustes|Configuració" || { echo "::error::Android aviso: no encuentro la pestaña Ajustes"; return 1; }
  tap "Updates|Actualizaciones|Actualitzacions" || { echo "::error::Android aviso: no encuentro Ajustes › Actualizaciones"; return 1; }
  has "Notify me of new versions|Avisar de versiones nuevas|Avisa'm de versions noves" || { echo "::error::Android aviso: falta el selector"; return 1; }
  has "api.github.com" || { echo "::error::Android aviso: falta la nota de GitHub"; return 1; }
  tap "Check now|Buscar ahora|Cerca ara" || { echo "::error::Android aviso: falta «Buscar ahora»"; return 1; }
  sleep 8
  local r; r=$(dump | grep -oE "There is a new version: [^\"]*|Hay una versión nueva: [^\"]*|Hi ha una versió nova: [^\"]*|You are up to date[^\"]*|Estás al día[^\"]*|Estàs al dia[^\"]*|No connection[^\"]*|Sin conexión[^\"]*|Sense connexió[^\"]*" | head -1)
  [ -n "$r" ] && echo "::notice::Android aviso: selector, nota de GitHub y «Buscar ahora» → «$r»" || { echo "::error::Android aviso: «Buscar ahora» no muestra resultado"; return 1; }
}

adb logcat -c
adb shell am start -W -n "$pkg/$act" | join 10 | sed 's/^/::notice::am start%0A/'
sleep 20
adb logcat -d > /tmp/logcat.txt
grep -A30 "FATAL EXCEPTION" /tmp/logcat.txt > /tmp/crash.txt || true
grep -E "Fatal signal|DEBUG   :|backtrace" /tmp/logcat.txt | head -30 >> /tmp/crash.txt || true
if [ -s /tmp/crash.txt ]; then
  echo "::error::Android: la app se cierra al arrancar%0A$(sed 's/^.*\(AndroidRuntime\|DEBUG\|libc\) *: //' /tmp/crash.txt | join 40)"
fi
echo "::notice::Android: log de la app%0A$(grep -iE "$pkg|ActivityManager.*(Start proc|died|crash|kill)|ActivityTaskManager" /tmp/logcat.txt | grep -v resolv | tail -30 | join 30)"
if adb shell pidof "$pkg" > /dev/null; then
  echo "::notice::Android: la app arranca y sigue abierta a los 20 s"
  ui_checks || { echo "::error::Android: falla la prueba del aviso de actualización"; exit 1; }
  [ -s /tmp/crash.txt ] && exit 1 || exit 0
else
  echo "::error::Android: la app no sigue abierta a los 20 s"
  exit 1
fi
