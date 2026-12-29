"""Reproductores por MPRIS, usando busctl (viene con systemd, no hay que instalar nada)."""
import hashlib, shutil, urllib.parse, urllib.request
from . import config
from .util import correr, correr_json, lanzar

PREFIJO = "org.mpris.MediaPlayer2."
RUTA, IFAZ = "/org/mpris/MediaPlayer2", "org.mpris.MediaPlayer2.Player"
NOMBRES = {"spotify": "Spotify", "youtube": "YouTube", "vlc": "VLC", "mpv": "mpv", "firefox": "Firefox",
           "chromium": "Chromium", "chrome": "Chrome", "zen": "Zen", "ryotunes": "RyoTunes"}
NAVEGADORES = ("chrom", "firefox", "zen", "brave", "vivaldi", "librewolf", "helium", "edge", "opera")
MAX_ARTE = 6_000_000


def _plano(v):
    """busctl envuelve los valores como {"type":…, "data":…}."""
    if isinstance(v, dict) and set(v) == {"type", "data"}:
        return _plano(v["data"])
    if isinstance(v, dict):
        return {k: _plano(x) for k, x in v.items()}
    return [_plano(x) for x in v] if isinstance(v, list) else v


def _texto(v):
    return ", ".join(map(str, v)) if isinstance(v, list) else str(v or "")


class Medios:
    def __init__(self):
        self.buses, self.arte, self.en_youtube = {}, {}, set()

    def _es_youtube(self, bus, base, url, titulo, ventanas):
        """Chromium no dice la dirección: se deduce del título de la ventana y se recuerda al cambiar de pestaña."""
        if "youtube.com" in url or "youtu.be" in url or titulo.endswith(" - YouTube"):
            return True
        if not titulo or not base.startswith(NAVEGADORES):
            return False
        titulo = " ".join(titulo.split())
        for v in (" ".join(x.split()) for x in ventanas):
            if titulo in v:
                (self.en_youtube.add if "YouTube" in v.replace(titulo, "") else self.en_youtube.discard)(bus)
        return bus in self.en_youtube

    def estado(self, ventanas=()):
        nombres = correr_json("busctl", "--user", "--json=short", "list") or []
        buses, vistos = [], {}
        for n in nombres:
            b = n.get("name", "")
            if b.startswith(PREFIJO) and "playerctld" not in b:
                buses.append(b)
        lista = []
        for b in sorted(buses):
            r = correr_json("busctl", "--user", "--json=short", "call", b, RUTA,
                            "org.freedesktop.DBus.Properties", "GetAll", "s", IFAZ)
            try:
                p = _plano(r["data"][0])
            except (TypeError, KeyError, IndexError):
                continue
            m = p.get("Metadata") or {}
            base = b[len(PREFIJO):].split(".")[0].lower()
            url, titulo = str(m.get("xesam:url") or ""), _texto(m.get("xesam:title"))
            clave = "youtube" if self._es_youtube(b, base, url, titulo, ventanas) else base
            if clave in vistos and p.get("PlaybackStatus") != "Playing":
                continue
            arte = str(m.get("mpris:artUrl") or "")
            vistos[clave] = {
                "id": clave, "nombre": NOMBRES.get(clave, clave.capitalize()),
                "estado": {"Playing": "suena", "Paused": "pausa"}.get(p.get("PlaybackStatus"), "nada"),
                "titulo": titulo.removesuffix(" - YouTube"), "artista": _texto(m.get("xesam:artist")),
                "pos": max(0, int(p.get("Position") or 0)) // 1000,
                "dur": max(0, int(m.get("mpris:length") or 0)) // 1000,
                "arte": hashlib.sha1(arte.encode()).hexdigest()[:16] if arte else "",
                "salta": bool(p.get("CanSeek")), "_bus": b, "_url": arte, "_pista": str(m.get("mpris:trackid") or ""),
            }
        self.en_youtube &= set(buses)
        self.buses = {k: v for k, v in vistos.items()}
        self.arte = {v["arte"]: v["_url"] for v in vistos.values() if v["arte"]}
        lista = [{k: x for k, x in v.items() if k[0] != "_"} for v in vistos.values()]
        orden = [str(x) for x in config.ajustes()["laptop"]["reproductores"]]
        for k in orden:  # los de siempre aparecen aunque estén cerrados: al tocarlos se abren
            if k not in vistos and self._orden_abrir(k):
                lista.append({"id": k, "nombre": NOMBRES.get(k, k.capitalize()), "estado": "cerrado"})
        return sorted(lista, key=lambda x: (orden.index(x["id"]) if x["id"] in orden else 99, x["nombre"]))

    @staticmethod
    def _orden_abrir(k):
        if k == "youtube":
            return ["xdg-open", "https://www.youtube.com"] if shutil.which("xdg-open") else None
        for prog in {"spotify": ["spotify", "spotify-launcher"], "vlc": ["vlc"]}.get(k, [k]):
            if shutil.which(prog):
                return [prog]
        return None

    def abrir(self, k):
        orden = self._orden_abrir(k) if k in config.ajustes()["laptop"]["reproductores"] else None
        return bool(orden) and lanzar(*orden)

    def orden(self, k, op, valor=None):
        r = self.buses.get(k)
        if not r:
            return False
        metodo = {"play_pause": "PlayPause", "next": "Next", "prev": "Previous"}.get(op)
        base = ["busctl", "--user", "call", r["_bus"], RUTA, IFAZ]
        if metodo:
            return correr(*base, metodo) is not None
        if op == "seek" and r["_pista"].startswith("/"):
            return correr(*base, "SetPosition", "ox", r["_pista"], str(int(valor) * 1000)) is not None
        return False

    def caratula(self, clave):
        """Bytes de la carátula. Solo URLs que anunció un reproductor, y solo si es una imagen."""
        url = self.arte.get(clave, "")
        try:
            if url.startswith("file://"):
                with open(urllib.parse.unquote(urllib.parse.urlsplit(url).path), "rb") as f:
                    d = f.read(MAX_ARTE)
            elif url.startswith("https://"):
                with urllib.request.urlopen(url, timeout=5) as f:
                    d = f.read(MAX_ARTE)
            else:
                return None
        except (OSError, ValueError):
            return None
        es_imagen = d[:3] == b"\xff\xd8\xff" or d[:8] == b"\x89PNG\r\n\x1a\n" or (d[:4] == b"RIFF" and d[8:12] == b"WEBP")
        return d if es_imagen else None
