"""Dos archivos en ~/.config/panel-agente/, los dos solo legibles por tu usuario:

ajustes.toml   lo que eliges tú: direcciones, apps de la tele, discos. Se edita a mano.
privado.json   claves, pases y aparatos vinculados. Lo escribe el agente; no se comparte.
"""
import hashlib, json, re, secrets, ssl, subprocess, threading, tomllib
from pathlib import Path
from .util import XDG_CONFIG, escribir_privado, leer_json

DIR = XDG_CONFIG / "panel-agente"
AJUSTES, PRIVADO, CERT, LLAVE = DIR / "ajustes.toml", DIR / "privado.json", DIR / "cert.pem", DIR / "llave.pem"
VIEJO = DIR / "config.json"  # hasta la versión 1.4 todo iba en un solo archivo

APPS = [{"nombre": n, "id": i} for n, i in (
    ("Antena", "com.webos.app.livetv"), ("YouTube", "youtube.leanback.v4"), ("Netflix", "netflix"), ("Jellyfin", "org.jellyfin.webos"),
    ("Prime Video", "amazon"), ("Disney+", "com.disney.disneyplus-prod"), ("Spotify", "spotify-beta"), ("Navegador", "com.webos.app.browser"))]
BASE = {
    "laptop": {"puerto": 8770, "puerto_busqueda": 8771, "solo_usb": False, "reproductores": ["spotify", "youtube", "vlc"]},
    "nas": {"direccion": "", "puerto_glances": 61208, "discos": [], "consumo_base": 30, "consumo_cpu": 50},
    "tele": {"direccion": "", "puerto": 8765, "apps": APPS, "inicio": [],
             "sonido": [{"nombre": "Soundbar", "id": "external_optical"}, {"nombre": "Parlantes", "id": "tv_speaker"}]},
    "claude": {"espera_permiso": 45, "uso_cada_min": 15},
}
SECRETOS = {
    "tokens": {},               # nombre del aparato -> sha256 de su token
    "statusline_original": "",  # orden de tu statusline anterior, si tenías una
    "zimaos": {},               # pase renovable de ZimaOS (nunca la contraseña)
    "tuya": {},                 # id, clave, ip, version, dps
}
_candado = threading.RLock()
_cache = (None, BASE)


def ajustes():
    """ajustes.toml sobre los valores por defecto. Un valor de otro tipo se ignora; un archivo roto no detiene al agente."""
    global _cache
    try: firma = AJUSTES.stat().st_mtime_ns
    except OSError: return BASE
    if firma == _cache[0]: return _cache[1]
    try: leido = tomllib.loads(AJUSTES.read_text())
    except (OSError, ValueError) as e:
        print("ajustes.toml tiene un error y no se aplica:", e, flush=True)
        _cache = (firma, _cache[1]); return _cache[1]
    r = {s: {k: (v if type(v := (leido.get(s) or {}).get(k, d)) is type(d) else d) for k, d in base.items()} for s, base in BASE.items()}
    for k in ("apps", "sonido"):
        r["tele"][k] = [{"nombre": str(x["nombre"]), "id": str(x["id"])} for x in r["tele"][k] if isinstance(x, dict) and x.get("nombre") and x.get("id")]
    _cache = (firma, r)
    return r


def fijar(seccion, clave, valor):
    """Cambia un valor de ajustes.toml sin tocar el resto ni los comentarios."""
    if not AJUSTES.exists(): escribir_privado(AJUSTES, "")
    v = json.dumps(valor, ensure_ascii=False)
    lineas, dentro, fin = AJUSTES.read_text().splitlines(), False, None
    for i, l in enumerate(lineas):
        if m := re.match(r"\s*\[(\w+)\]", l): dentro = m[1] == seccion
        if dentro: fin = i
        if dentro and (m := re.match(rf"(\s*{clave}\s*=\s*)(\"[^\"]*\"|[^\s#]+)(.*)$", l)):
            lineas[i] = m[1] + v + m[3]; break
    else:
        if fin is None: lineas += ["", f"[{seccion}]"]; fin = len(lineas) - 1
        lineas.insert(fin + 1, f"{clave} = {v}")
    escribir_privado(AJUSTES, "\n".join(lineas) + "\n")


def leer():
    with _candado: return {**SECRETOS, **leer_json(PRIVADO)}


def guardar(**cambios):
    with _candado:
        c = {**leer(), **cambios}
        escribir_privado(PRIVADO, json.dumps(c, indent=2, ensure_ascii=False) + "\n")
        return c


def preparar(plantilla=None):
    """Primera vez, o paso desde el archivo único de antes."""
    DIR.mkdir(parents=True, exist_ok=True, mode=0o700)
    viejo = leer_json(VIEJO)
    if not AJUSTES.exists() and plantilla and Path(plantilla).is_file():
        escribir_privado(AJUSTES, Path(plantilla).read_text())
    if viejo and not PRIVADO.exists():
        guardar(**{k: viejo[k] for k in SECRETOS if k in viejo})
        for s, k, v in (("laptop", "solo_usb", viejo.get("solo_usb")), ("nas", "direccion", viejo.get("nas")),
                        ("claude", "uso_cada_min", viejo.get("uso_cada_min")), ("claude", "espera_permiso", viejo.get("espera_permiso"))):
            if v is not None: fijar(s, k, v)
        VIEJO.unlink()  # ya está repartido: no se deja una copia de las claves


def asegurar_certificado():
    if CERT.exists() and LLAVE.exists(): return
    DIR.mkdir(parents=True, exist_ok=True, mode=0o700)
    subprocess.run(["openssl", "req", "-x509", "-newkey", "ec", "-pkeyopt", "ec_paramgen_curve:prime256v1",
                    "-nodes", "-keyout", str(LLAVE), "-out", str(CERT), "-days", "3650",
                    "-subj", "/CN=panel-agente"], check=True, capture_output=True)
    LLAVE.chmod(0o600)


def huella():
    return hashlib.sha256(ssl.PEM_cert_to_DER_cert(CERT.read_text())).hexdigest()


def nuevo_token(aparato):
    token = secrets.token_urlsafe(32)
    with _candado:
        guardar(tokens={**leer()["tokens"], aparato[:60] or "aparato": hashlib.sha256(token.encode()).hexdigest()})
    return token


def token_valido(token):
    h = hashlib.sha256(token.encode()).hexdigest()
    return any([secrets.compare_digest(h, v) for v in leer()["tokens"].values()])


def para_app():
    """Lo que la app necesita saber de esta casa. Nada de privado.json sale por aquí."""
    a = ajustes(); n, t = a["nas"], a["tele"]
    apps = t["apps"][:8]
    cortas = [x for nombre in t["inicio"] for x in t["apps"] if x["nombre"] == nombre][:4] or apps[:4]
    return {"nas": n["direccion"], "glances": n["puerto_glances"], "discos": [str(x) for x in n["discos"]][:4],
            "consumo_base": n["consumo_base"], "consumo_cpu": n["consumo_cpu"], "tele": t["direccion"] or n["direccion"],
            "puerto_tele": t["puerto"], "apps": apps, "cortas": cortas, "sonido": t["sonido"][:2]}
