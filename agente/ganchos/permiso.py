#!/usr/bin/env python3
"""Gancho PermissionRequest de Claude Code: pregunta en la tablet.
Si algo falla o nadie responde, no imprime nada y Claude Code pregunta en la terminal como siempre."""
import json, os, socket, sys

SIN_TABLET = {"AskUserQuestion", "ExitPlanMode"}  # estas necesitan elegir en la terminal
try:
    d = json.load(sys.stdin)
    if d.get("tool_name") in SIN_TABLET: sys.exit(0)
    s = socket.socket(socket.AF_UNIX)
    s.settimeout(2)
    s.connect(os.path.join(os.environ.get("XDG_RUNTIME_DIR") or f"/run/user/{os.getuid()}", "panel-agente.sock"))
    s.settimeout(580)
    s.sendall(json.dumps({"t": "permiso", "d": {k: d.get(k) for k in ("tool_name", "tool_input", "cwd")}}).encode() + b"\n")
    r = json.loads(s.makefile().readline()).get("r")
except (OSError, ValueError, AttributeError):
    sys.exit(0)
if r in ("permitir", "rechazar"):
    dec = {"behavior": "allow"} if r == "permitir" else {"behavior": "deny", "message": "Rechazado desde la tablet."}
    print(json.dumps({"hookSpecificOutput": {"hookEventName": "PermissionRequest", "decision": dec}}))
