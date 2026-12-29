#!/usr/bin/env bash
# Actualiza el agente y la app en todos los aparatos conectados, sin volver a vincular, y después los revisa.
set -euo pipefail
raiz="$(cd "$(dirname "$0")" && pwd)"; source "$raiz/herramientas/comun.sh"
buscar_apk
"$raiz/agente/instalar.sh"
mapfile -t lista < <(aparatos)
[ "${#lista[@]}" -gt 0 ] || { echo "No veo ningún aparato por USB."; exit 1; }
for s in "${lista[@]}"; do echo "$(adb -s "$s" shell getprop ro.product.model | tr -d '\r'):"; adb -s "$s" install -r "$apk"; done
echo "Uso de Claude:"; "$agente" uso | tee /tmp/panel-uso.txt || true
echo "Discos del NAS:"; "$agente" discos | tee /tmp/panel-discos.txt || true
"$raiz/revisar.sh"
{ echo "== uso"; cat /tmp/panel-uso.txt; echo "== discos"; cat /tmp/panel-discos.txt; } >> "$raiz/capturas/estado.txt" 2>&1
