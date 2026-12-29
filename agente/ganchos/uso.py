#!/usr/bin/env python3
"""Statusline de Claude Code: manda los límites a la tablet y muestra tu statusline de siempre."""
import json, os, socket, subprocess, sys
from pathlib import Path

crudo = sys.stdin.read()
try: lim = json.loads(crudo).get("rate_limits") or {}
except (ValueError, AttributeError): lim = {}
if lim:
    try:
        s = socket.socket(socket.AF_UNIX); s.settimeout(0.4)
        s.connect(os.path.join(os.environ.get("XDG_RUNTIME_DIR") or f"/run/user/{os.getuid()}", "panel-agente.sock"))
        s.sendall(json.dumps({"t": "uso", "limites": lim}).encode() + b"\n")
        s.recv(16)
    except OSError: pass
try:
    base = Path(os.environ.get("XDG_CONFIG_HOME") or Path.home() / ".config")
    orig = json.loads((base / "panel-agente/privado.json").read_text()).get("statusline_original")
except (OSError, ValueError): orig = ""
if orig:  # la orden que ya tenías en tu propio settings.json
    sys.exit(subprocess.run(orig, shell=True, input=crudo, text=True).returncode)
partes = [f"{n} {100 - v['used_percentage']:.0f}%" for k, n in (("five_hour", "5 h"), ("seven_day", "semana"))
          if isinstance((v := lim.get(k) or {}).get("used_percentage"), (int, float))]
print("Queda " + " · ".join(partes) if partes else "")
