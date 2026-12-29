#!/usr/bin/env python3
"""Agrega (o quita, con --quitar) los ganchos del panel en ~/.claude/settings.json, con copia de respaldo."""
import json, shutil, sys, time
from pathlib import Path

aqui = Path(__file__).resolve().parent
sys.path.insert(0, str(aqui.parent))
from panel_agente import config

f = Path.home() / ".claude/settings.json"
permiso, uso = f'python3 "{aqui / "permiso.py"}"', f'python3 "{aqui / "uso.py"}"'
s = json.loads(f.read_text()) if f.exists() else {}
if f.exists(): shutil.copy2(f, f.with_name(f"settings.json.antes-panel-{int(time.time())}"))
g = s.setdefault("hooks", {}).setdefault("PermissionRequest", [])
g[:] = [x for x in g if not any(h.get("command") == permiso for h in x.get("hooks", []))]
linea = s.get("statusLine") or {}
if "--quitar" in sys.argv:
    if linea.get("command") == uso:
        orig = config.leer()["statusline_original"]
        if orig: s["statusLine"]["command"] = orig
        else: s.pop("statusLine")
else:
    g.append({"matcher": "*", "hooks": [{"type": "command", "command": permiso, "timeout": 600}]})
    if linea.get("command") != uso:
        config.guardar(statusline_original=linea.get("command") or "")
        s["statusLine"] = {**linea, "type": "command", "command": uso}
if not g: s["hooks"].pop("PermissionRequest")
if not s["hooks"]: s.pop("hooks")
f.parent.mkdir(exist_ok=True)
f.write_text(json.dumps(s, indent=2, ensure_ascii=False) + "\n")
print("Claude Code", "desconectado del panel." if "--quitar" in sys.argv else "conectado al panel.")
