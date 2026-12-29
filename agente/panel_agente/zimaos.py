"""Discos y vatios de la CPU desde el panel de ZimaOS, con las mismas consultas que hace su página.

Entras una vez con tu usuario. La contraseña no se guarda: queda un pase renovable que dura
siete días y se renueva solo mientras la laptop se use."""
import getpass, json, re, threading, time, urllib.error, urllib.request
from . import config

DISCOS = ("/v2/local_storage/storage?system=show", "/v2/local_storage/disk")
MONTAJE = ("mount_point", "mountpoint", "mount_path", "mount", "path")


class SinPase(Exception): pass


def _pedir(nas, ruta, cuerpo=None, pase=None):
    r = urllib.request.Request(f"http://{nas}{ruta}", data=None if cuerpo is None else json.dumps(cuerpo).encode(),
                               headers={"Content-Type": "application/json", **({"Authorization": pase} if pase else {})})
    try:
        with urllib.request.build_opener(urllib.request.ProxyHandler({})).open(r, timeout=8) as f: return json.load(f)
    except urllib.error.HTTPError as e:
        if e.code in (400, 401, 403): raise SinPase from None
        raise


def _numero(d, *claves):
    for k in claves:
        v = d.get(k)
        if isinstance(v, str) and re.fullmatch(r"\d+(\.\d+)?", v): v = float(v)
        if isinstance(v, (int, float)) and not isinstance(v, bool) and v >= 0: return int(v)
    return None


def _objetos(x, arriba=()):
    """Todos los objetos de una respuesta, cada uno con los que lo contienen."""
    if isinstance(x, dict):
        yield x, arriba
        for v in x.values(): yield from _objetos(v, (*arriba, x))
    elif isinstance(x, list):
        for v in x: yield from _objetos(v, arriba)


def _nombre(d):
    rutas = [d[k] for k in MONTAJE if isinstance(d.get(k), str) and d[k].startswith("/") and not d[k].startswith("/dev/")]
    for r in rutas:
        if r == "/DATA" or r.startswith("/DATA/") and "media" not in r: return "ZimaOS-HD"
        if m := re.match(r"(?:/DATA/\.media|/DATA|/var/lib/casaos_data/\.media)?/(?:media/)?([^/]+)$", r): return m[1]
    if rutas and "/" in rutas: return "ZimaOS-HD"
    for k in ("label", "name", "display_name", "drive_name", "disk_name"):
        v = d.get(k)
        if isinstance(v, str) and v: return "ZimaOS-HD" if v.lower() in ("system", "zimaos-hd") else v
    return None


def interpretar(*respuestas):
    """Lista de discos. El formato cambia entre versiones, así que se busca por significado y no por posición."""
    temps, r = {}, {}
    pares = [p for x in respuestas for p in _objetos(x)]
    aparato = lambda d: next((v for v in d.values() if isinstance(v, str) and re.match(r"/dev/(sd[a-z]|nvme\d+n\d+|mmcblk\d+)", v)), "")
    entero = lambda a: re.sub(r"(?<=nvme\dn\d)p\d+$|(?<=mmcblk\d)p\d+$|(?<=sd[a-z])\d+$", "", a)
    for d, _ in pares:
        t = _numero(d, "temperature", "temp")
        if t and 5 <= t <= 90 and aparato(d): temps[entero(aparato(d))] = t  # fuera de ahí es una lectura falsa
    for d, arriba in pares:
        total, libre = _numero(d, "size", "total", "fssize", "total_size"), _numero(d, "avail", "available", "free", "fsavail", "avail_size")
        usado = _numero(d, "used", "fsused", "usage", "used_size")
        if libre is None and total and usado is not None: libre = total - usado
        n = _nombre(d)
        if not total or libre is None or libre > total or not n or n in r: continue
        a = aparato(d) or next((aparato(x) for x in reversed(arriba) if aparato(x)), "")
        t = _numero(d, "temperature", "temp")
        r[n] = {"nombre": n, "total": total, "libre": libre, "temp": t if t and 5 <= t <= 90 else temps.get(entero(a))}
    return list(r.values())


def forma(x):
    """Solo los nombres de los campos y su tipo, sin tus datos: sirve para ajustar la lectura."""
    if isinstance(x, dict): return {k: forma(v) for k, v in x.items()}
    if isinstance(x, list): return [forma(x[0])] if x else []
    return type(x).__name__


class ZimaOS:
    def __init__(self, mirando=lambda: True):
        self.discos, self.cpu_w, self.aviso, self._antes = [], None, "", None
        self.candado, self.mirando = threading.Lock(), mirando

    def iniciar(self):
        threading.Thread(target=self._vigilar, daemon=True).start()
        return self

    def pase(self, forzar=False):
        with self.candado:
            z = config.leer()["zimaos"]
            if not z.get("renovar"): raise SinPase
            # Se renueva antes de vencer, y cada 12 horas aunque nadie mire, para no perder el acceso.
            if forzar or time.time() > z.get("vence", 0) - 600 or time.time() - z.get("desde", 0) > 43200:
                z = guardar_pase(_pedir(config.ajustes()["nas"]["direccion"], "/v1/users/refresh", {"refresh_token": z["renovar"]}).get("data") or {})
            return z["pase"]

    def pedir(self, ruta):
        nas = config.ajustes()["nas"]["direccion"]
        try: return _pedir(nas, ruta, pase=self.pase())
        except SinPase: return _pedir(nas, ruta, pase=self.pase(forzar=True))

    def _vatios(self):
        """El contador de energía de la CPU viene en microjoules: los vatios salen de dos lecturas."""
        p = ((self.pedir("/v1/sys/utilization").get("data") or {}).get("cpu") or {}).get("power") or {}
        e, t = _numero(p, "value"), _numero(p, "timestamp")
        antes, self._antes = self._antes, (e, t) if e and t else None
        if antes and self._antes and t > antes[1] and e >= antes[0]:
            w = (e - antes[0]) / (t - antes[1]) / 1e6
            self.cpu_w = round(w, 1) if w < 400 else None

    def _vigilar(self):
        n = 0
        while True:
            try:
                if not config.ajustes()["nas"]["direccion"]: self.aviso = "sin nas"
                elif not config.leer()["zimaos"].get("renovar"): self.aviso = "entrar"
                elif self.mirando():
                    self._vatios()
                    if n % 6 == 0: self.discos = interpretar(*map(self.pedir, DISCOS)) or self.discos
                    n += 1; self.aviso = ""
                else: self.pase(); n = 0
            except SinPase: self.aviso = "entrar"
            except (OSError, ValueError, AttributeError): self.aviso = "sin respuesta"
            time.sleep(10)

    def estado(self):
        return {"discos": self.discos, "cpu_w": self.cpu_w, "aviso": self.aviso}


def guardar_pase(d):
    if not d.get("access_token") or not d.get("refresh_token"): raise SinPase
    z = {"pase": d["access_token"], "renovar": d["refresh_token"], "vence": d.get("expires_at") or time.time() + 9000, "desde": time.time()}
    config.guardar(zimaos=z)
    return z


def mostrar():
    z = ZimaOS()
    try: crudo = [z.pedir(r) for r in DISCOS]
    except SinPase: return print("Falta entrar a ZimaOS: ~/.local/bin/panel-agente entrar zimaos")
    except (OSError, ValueError) as e: return print("ZimaOS no respondió:", type(e).__name__)
    l = interpretar(*crudo)
    for d in l: print(f"  {d['nombre']}: {d['libre'] / 1e9:.1f} GB libres de {d['total'] / 1e9:.1f} GB" + (f", {d['temp']}°" if d["temp"] else ""))
    faltan = [n for n in config.ajustes()["nas"]["discos"] if n not in [d["nombre"] for d in l]]
    if faltan: print("  No aparecen:", ", ".join(faltan))
    if faltan or not l:
        print("  Formato recibido (sin datos):"); print(json.dumps([forma(c) for c in crudo])[:4000])


def entrar():
    actual = config.ajustes()["nas"]["direccion"]
    nas = input(f"Dirección del NAS{f' [{actual}]' if actual else ''}: ").strip() or actual
    if not re.fullmatch(r"[0-9A-Za-z.-]{3,80}", nas): return print("Esa dirección no parece válida.")
    usuario = input("Usuario de ZimaOS: ").strip()
    clave = getpass.getpass("Contraseña (no se ve ni se guarda): ")
    try: r = _pedir(nas, "/v1/users/login", {"username": usuario, "password": clave})
    except SinPase: return print("ZimaOS no aceptó ese usuario o contraseña.")
    except (OSError, ValueError) as e: return print("ZimaOS no respondió:", type(e).__name__)
    if nas != config.ajustes()["nas"]["direccion"]: config.fijar("nas", "direccion", nas)
    try: guardar_pase((r.get("data") or {}).get("token") or {})
    except SinPase: return print("ZimaOS no aceptó la entrada:", r.get("message") or "respuesta desconocida")
    print("Listo. Esto es lo que lee el panel:"); mostrar()
