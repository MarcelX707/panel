#!/usr/bin/env bash
# Crea tu firma para la app, en android/firma/ (git la ignora). Guárdala: sin ella no podrás
# actualizar la app sin desinstalarla antes.
set -euo pipefail
d="$(cd "$(dirname "$0")/../android" && pwd)/firma"
[ ! -e "$d/panel.jks" ] || { echo "Ya tienes una firma en $d"; exit 0; }
command -v keytool >/dev/null || { echo "Falta keytool; viene con el JDK."; exit 1; }
umask 077; mkdir -p "$d"
CLAVE="$(python3 -c 'import secrets; print(secrets.token_urlsafe(24))')"; export CLAVE
keytool -genkeypair -keystore "$d/panel.jks" -storepass:env CLAVE -keypass:env CLAVE -alias panel -keyalg RSA -keysize 3072 -validity 10000 -dname "CN=Panel" 2>/dev/null
echo "clave=$CLAVE" > "$d/firma.properties"
echo "Firma creada en $d"
