#!/usr/bin/env bash
# Revisa los aparatos conectados: captura cada pantalla y junta errores y estado en capturas/.
set -uo pipefail
raiz="$(cd "$(dirname "$0")" && pwd)"; source "$raiz/herramientas/comun.sh"
d="$raiz/capturas"; p="$paquete"; mkdir -p "$d"
mapfile -t lista < <(aparatos)
[ "${#lista[@]}" -gt 0 ] || { echo "No veo ningún aparato por USB."; exit 1; }
: > "$d/estado.txt"; : > "$d/errores.txt"
for s in "${lista[@]}"; do
  a() { adb -s "$s" "$@" </dev/null; }
  modelo="$(a shell getprop ro.product.model | tr -d '\r' | tr -c 'A-Za-z0-9\n' '-')"
  a shell pm path $p | grep -q package || { echo "$modelo no tiene la app; se omite."; continue; }
  a shell input keyevent KEYCODE_WAKEUP
  # Tablet: 600 dp o más en el lado corto, igual que decide la app.
  ancho=$(a shell wm size | grep -oE '[0-9]+x[0-9]+' | tail -1 | awk -F x '{print ($1<$2)?$1:$2}'); puntos=$(a shell wm density | grep -oE '[0-9]+' | tail -1)
  paginas="0 1 2"; [ $((ancho * 160 / puntos)) -ge 600 ] && paginas="0 1"
  espera=14
  for n in $paginas; do
    a shell am start -n "$p/.MainActivity" --ei pagina $n >/dev/null; sleep $espera; espera=2
    a exec-out screencap -p > "$d/$modelo-$n.png"
  done
  {
    echo "== $modelo, Android $(a shell getprop ro.build.version.release)"
    a shell wm size; a shell wm density
    a shell dumpsys battery | grep -E "^  (level|temperature|health):"
    a shell dumpsys package $p | grep -m1 versionName
    a shell dumpsys meminfo $p | grep -m1 "TOTAL PSS"
    a shell dumpsys gfxinfo $p | grep -E "Total frames|Janky frames:|90th" | head -3
  } >> "$d/estado.txt" 2>&1
  { echo "== $modelo"; a logcat -d -s AndroidRuntime:E; } >> "$d/errores.txt" 2>&1
done
{
  echo "== agente"; systemctl --user is-active panel-agente; journalctl --user -u panel-agente -n 40 --no-pager -o cat
  echo "== claude"; grep -q panel-agente/ganchos "$HOME/.claude/settings.json" 2>/dev/null && echo "ganchos puestos" || echo "ganchos no puestos"
} >> "$d/estado.txt" 2>&1
echo "Listo: revisa la carpeta capturas/"
