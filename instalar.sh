#!/usr/bin/env bash
# Instala el agente en la laptop y la app en la tablet o el teléfono conectado por USB, y los vincula.
set -euo pipefail
raiz="$(cd "$(dirname "$0")" && pwd)"; source "$raiz/herramientas/comun.sh"

command -v adb >/dev/null || { echo "Falta adb. Viene en el paquete android-tools (Arch, Fedora) o adb (Debian, Ubuntu)"; exit 1; }
adb start-server >/dev/null 2>&1
mapfile -t lista < <(aparatos)
if [ "${#lista[@]}" -eq 0 ]; then
  adb devices
  echo "No veo ningún aparato. Desbloquéalo, acepta «¿Permitir depuración por USB?» y vuelve a correr esto."; exit 1
fi
if [ -z "${ANDROID_SERIAL:-}" ] && [ "${#lista[@]}" -gt 1 ]; then
  adb devices -l; echo "Hay varios aparatos. Deja conectado solo el que vas a instalar, o elige uno:  ANDROID_SERIAL=serie ./instalar.sh"; exit 1
fi
export ANDROID_SERIAL="${ANDROID_SERIAL:-${lista[0]}}"

buscar_apk
echo "1/4 Agente de la laptop"
"$raiz/agente/instalar.sh"
echo "2/4 App en $(adb shell getprop ro.product.model | tr -d '\r') (Android $(adb shell getprop ro.build.version.release | tr -d '\r'))"
adb install -r "$apk"

echo "3/4 Vincular"
sleep 2
codigo="$("$agente" emparejar)"
puerto="$("$agente" puerto)"
adb reverse tcp:8770 "tcp:$puerto" >/dev/null
adb logcat -c || true
adb shell am start -n "$paquete/.MainActivity" --es codigo "$codigo" >/dev/null
echo "   Código: $codigo  (ya está escrito en el aparato: toca «Vincular»)"
read -r -p "   Cuando el aparato diga «Vinculada», presiona Enter. " _ || true

echo "4/4 Claude Code"
if grep -q panel-agente/ganchos "$HOME/.claude/settings.json" 2>/dev/null; then echo "   Ya estaba conectado."
elif [ -d "$HOME/.claude" ]; then
  echo "   Para aprobar permisos desde aquí hay que agregar un gancho y la statusline en ~/.claude/settings.json (se guarda una copia)."
  pregunta "   ¿Lo agrego?" && python3 "${XDG_DATA_HOME:-$HOME/.local/share}/panel-agente/ganchos/conectar_claude.py" || true
else echo "   No encontré ~/.claude; se omite."; fi

"$raiz/revisar.sh" || true

if systemctl is-active -q ufw 2>/dev/null; then
  red="$(ip -4 route show scope link | awk '$1 ~ /^(192\.168|10|172)\./ && $3 !~ /^(docker|br-|veth|virbr|tailscale)/{print $1; exit}')"
  echo; echo "Tienes el cortafuegos ufw activo. Para usarlo por wifi, permite solo tu red:"
  echo "   sudo ufw allow from ${red:-192.168.1.0/24} to any port $puerto proto tcp"
  echo "   sudo ufw allow from ${red:-192.168.1.0/24} to any port 8771 proto udp"
fi
cat <<'F'

Listo. Lo que falte se configura cuando quieras:
  ~/.local/bin/panel-agente editar      tus ajustes: NAS, discos, apps de la tele
  ~/.local/bin/panel-agente entrar zimaos      discos del NAS
  ~/.local/bin/panel-agente entrar smartlife   luz de la habitación
F
