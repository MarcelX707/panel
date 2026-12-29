"""Ayudas comunes: ejecutar programas sin shell y escribir archivos privados."""
import json, os, subprocess, tempfile
from pathlib import Path

XDG_CONFIG = Path(os.environ.get("XDG_CONFIG_HOME") or Path.home() / ".config")
XDG_CACHE = Path(os.environ.get("XDG_CACHE_HOME") or Path.home() / ".cache")
XDG_RUNTIME = Path(os.environ.get("XDG_RUNTIME_DIR") or f"/run/user/{os.getuid()}")
SOCKET = XDG_RUNTIME / "panel-agente.sock"


def correr(*orden, espera=3):
    """Salida estándar de un programa, o None si falla. Nunca pasa por un shell."""
    try:
        r = subprocess.run(orden, capture_output=True, text=True, timeout=espera)
        return r.stdout if r.returncode == 0 else None
    except (OSError, subprocess.TimeoutExpired, UnicodeDecodeError):
        return None


def correr_json(*orden, espera=3):
    salida = correr(*orden, espera=espera)
    try:
        return json.loads(salida) if salida else None
    except ValueError:
        return None


def leer_json(ruta):
    try:
        d = json.loads(Path(ruta).read_text())
        return d if isinstance(d, dict) else {}
    except (OSError, ValueError):
        return {}


def escribir_privado(ruta, texto):
    """Escritura atómica legible solo por el dueño (guarda claves)."""
    ruta = Path(ruta)
    ruta.parent.mkdir(parents=True, exist_ok=True, mode=0o700)
    fd, tmp = tempfile.mkstemp(dir=ruta.parent)
    with os.fdopen(fd, "w") as f:
        f.write(texto)
    os.replace(tmp, ruta)


def entorno_grafico():
    """El servicio puede arrancar antes que el escritorio: se busca la pantalla cada vez."""
    env = dict(os.environ)
    if "WAYLAND_DISPLAY" not in env:
        for s in sorted(XDG_RUNTIME.glob("wayland-*")):
            if not s.name.endswith(".lock"):
                env["WAYLAND_DISPLAY"] = s.name
                break
    return env


def lanzar(*orden):
    """Abre un programa fuera del servicio, para que siga vivo si el agente se reinicia."""
    env = entorno_grafico()
    base = ["systemd-run", "--user", "--collect", "--quiet"]
    for k in ("WAYLAND_DISPLAY", "DISPLAY", "XDG_CURRENT_DESKTOP"):
        if env.get(k):
            base.append(f"--setenv={k}={env[k]}")
    try:
        return subprocess.run([*base, "--", *orden], timeout=5, capture_output=True).returncode == 0
    except (OSError, subprocess.TimeoutExpired):
        return False
