# Lo que comparten los scripts. Se usa con «source».
paquete=casa.panel
agente="$HOME/.local/bin/panel-agente"
pregunta() { local r; read -r -p "$1 [s/N] " r || r=; [[ "$r" == [sS]* ]]; }
aparatos() { adb devices | awk -F'\t' '$2=="device"{print $1}'; }

# Deja en $apk la app lista para instalar: la que ya tengas, o una compilada aquí.
buscar_apk() {
  apk="$raiz/Panel.apk"
  sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}"
  if [ -f "$apk" ]; then
    [ -z "$(find "$raiz/android/app" -path '*/build' -prune -o -type f -newer "$apk" -print -quit)" ] && return
    if [ ! -d "$sdk" ]; then echo "Aviso: cambiaste la app, pero sin el SDK de Android se instala el Panel.apk que ya había."; return; fi
  fi
  if [ -d "$sdk" ] && command -v javac >/dev/null; then
    echo "Compilando la app…"
    (cd "$raiz/android" && ANDROID_HOME="$sdk" ./gradlew -q assembleDebug) && cp "$raiz/android/app/build/outputs/apk/debug/app-debug.apk" "$apk"
  else
    echo "Falta la app. Compílala con Android Studio (abre android/) o instala un JDK 17 y el SDK de Android, y repite."
    echo "También puedes dejar aquí un Panel.apk ya compilado."; exit 1
  fi
}
