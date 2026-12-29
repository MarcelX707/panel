#!/usr/bin/env bash
# Instala el agente como servicio de tu usuario. No usa sudo.
set -euo pipefail
aqui="$(cd "$(dirname "$0")" && pwd)"
destino="${XDG_DATA_HOME:-$HOME/.local/share}/panel-agente"
for p in python3 openssl busctl pactl; do command -v $p >/dev/null || { echo "Falta $p. Instálalo con tu gestor de paquetes y vuelve a correr esto."; exit 1; }; done

python3 -c "import sys; sys.exit(sys.version_info < (3, 11))" || { echo "Hace falta Python 3.11 o más nuevo."; exit 1; }

systemctl --user stop panel-agente 2>/dev/null || true   # que no escriba mientras se actualiza
mkdir -p "$destino"
cp -r "$aqui/panel_agente" "$aqui/ganchos" "$destino/"
[ -x "$destino/venv/bin/python" ] || python3 -m venv "$destino/venv"
"$destino/venv/bin/pip" install -q --disable-pip-version-check tinytuya tuya-device-sharing-sdk qrcode || echo "Aviso: no pude instalar las bibliotecas de Tuya; la luz de la habitación queda pendiente."

# Tus ajustes viven fuera del proyecto. La primera vez salen de mis-ajustes.toml (git lo ignora) o de la plantilla.
plantilla="$aqui/../mis-ajustes.toml"; [ -f "$plantilla" ] || plantilla="$aqui/../ajustes.ejemplo.toml"
nuevo=; [ -e "${XDG_CONFIG_HOME:-$HOME/.config}/panel-agente/ajustes.toml" ] || nuevo=1
(cd "$destino" && venv/bin/python -m panel_agente preparar "$plantilla")
if [ -n "$nuevo" ] && [ "$plantilla" = "$aqui/../ajustes.ejemplo.toml" ] && [ -t 0 ]; then
  read -r -p "Dirección IP de tu NAS (Enter si no tienes): " ip || ip=
  [ -z "$ip" ] || (cd "$destino" && venv/bin/python -m panel_agente nas "$ip")
fi

unidad="${XDG_CONFIG_HOME:-$HOME/.config}/systemd/user/panel-agente.service"
mkdir -p "$(dirname "$unidad")"
cat > "$unidad" <<U
[Unit]
Description=Agente del panel de la casa
After=pipewire-pulse.service

[Service]
WorkingDirectory=$destino
ExecStart=$destino/venv/bin/python -m panel_agente servir
Restart=on-failure
RestartSec=3
NoNewPrivileges=yes

[Install]
WantedBy=default.target
U
systemctl --user daemon-reload
systemctl --user enable -q panel-agente
systemctl --user restart panel-agente

mkdir -p "$HOME/.local/bin"
printf '#!/bin/sh\ncd "%s" && exec "%s/venv/bin/python" -m panel_agente "$@"\n' "$destino" "$destino" > "$HOME/.local/bin/panel-agente"
chmod +x "$HOME/.local/bin/panel-agente"
echo "Agente instalado y corriendo. Tus ajustes: ~/.local/bin/panel-agente editar"
