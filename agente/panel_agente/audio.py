"""Volumen, micrófonos y salidas de audio con pactl (PipeWire o PulseAudio)."""
import re
from .util import correr, correr_json

PERFIL = re.compile(r"\s*(?:Est[ée]reo|Mono|Anal[óo]gico|Digital|Analog(?:ue)?|Stereo|Controller|High Definition Audio)\b", re.I)


def _corto(x):
    """«Audio Interno Estéreo analógico» -> «Audio Interno»; una salida HDMI se llama como lo que es."""
    largo = x.get("description") or x["name"]
    if "hdmi" in (x["name"] + largo).lower(): return "Monitor por HDMI"
    if x["name"].startswith("bluez"): return largo
    return PERFIL.sub("", largo).strip(" -()") or largo


def _volumen(x):
    v = [int(c["value_percent"].strip("% ")) for c in (x.get("volume") or {}).values()]
    return round(sum(v) / len(v)) if v else 0


def _lista(tipo, actual):
    r = []
    for x in correr_json("pactl", "--format=json", "list", tipo) or []:
        if tipo == "sources" and (x.get("monitor_source") or x["name"].endswith(".monitor")):
            continue
        # Un puerto marcado como no disponible es un conector sin nada enchufado.
        puertos = {p.get("name"): p for p in x.get("ports") or []}
        p = puertos.get(x.get("active_port"))
        if p and p.get("availability") == "not available" and x["name"] != actual:
            continue
        r.append({"id": x["name"], "nombre": _corto(x), "largo": x.get("description") or x["name"], "actual": x["name"] == actual,
                  "vol": _volumen(x), "mudo": bool(x.get("mute"))})
    cuenta = [x["nombre"] for x in r]
    for x in r:  # dos iguales: vuelven a su nombre completo
        if cuenta.count(x["nombre"]) > 1: x["nombre"] = x["largo"]
    return sorted(r, key=lambda d: d["nombre"].lower())


class Audio:
    def __init__(self):
        self.salidas, self.entradas = [], []

    def estado(self):
        self.salidas = _lista("sinks", (correr("pactl", "get-default-sink") or "").strip())
        self.entradas = _lista("sources", (correr("pactl", "get-default-source") or "").strip())
        s = next((x for x in self.salidas if x["actual"]), None)
        m = next((x for x in self.entradas if x["actual"]), None)
        corto = lambda l: [{k: x[k] for k in ("id", "nombre", "actual")} for x in l]
        return {"vol": s["vol"] if s else None, "mudo": bool(s and s["mudo"]),
                "mic": None if not m else not m["mudo"], "salidas": corto(self.salidas), "entradas": corto(self.entradas)}

    def volumen(self, v):
        return correr("pactl", "set-sink-volume", "@DEFAULT_SINK@", f"{max(0, min(100, int(v)))}%") is not None

    def mudo(self):
        return correr("pactl", "set-sink-mute", "@DEFAULT_SINK@", "toggle") is not None

    def mic(self, activo):
        return correr("pactl", "set-source-mute", "@DEFAULT_SOURCE@", "0" if activo else "1") is not None

    def elegir(self, tipo, ident):
        lista = self.salidas if tipo == "salida" else self.entradas
        if ident not in [x["id"] for x in lista]:
            return False
        return correr("pactl", "set-default-sink" if tipo == "salida" else "set-default-source", ident) is not None
