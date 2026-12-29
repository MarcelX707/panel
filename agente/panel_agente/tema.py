"""La paleta viva de Ryoku: la tablet la recibe tal cual y la convierte en los roles de Lithic."""
from .util import XDG_CACHE, XDG_CONFIG, leer_json

COLORES = XDG_CACHE / "ryoku" / "colors.json"
SHELL, MATUGEN, TEMA = (XDG_CONFIG / "ryoku" / f for f in ("shell.json", "matugen.json", "theme.json"))


def firma():
    r = []
    for f in (COLORES, SHELL, MATUGEN, TEMA):
        try: r.append(f.stat().st_mtime_ns)
        except OSError: r.append(0)
    return tuple(r)


def leer():
    shell = leer_json(SHELL)
    t = shell.get("theme") if isinstance(shell.get("theme"), dict) else {}
    sigue = leer_json(TEMA).get("followWallpaper", True) is not False
    paleta = leer_json(COLORES) if sigue else {}
    if isinstance(shell.get("themePalette"), dict):  # un esquema con nombre va encima del fondo
        paleta = {**paleta, **shell["themePalette"]}
    colores = {k: v for k, v in paleta.items() if isinstance(v, str) and v.startswith("#")}
    return {"colores": colores, "origen": t.get("colours") or "ryoku", "contraste": t.get("contrast") or "standard",
            "tinte": t.get("tint") or "off", "modo": leer_json(MATUGEN).get("mode") or "dark",
            "glosa": shell.get("showJapaneseGloss") is not False}
