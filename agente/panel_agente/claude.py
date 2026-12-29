"""Permisos y límites de Claude Code. Nada se aprueba solo: sin respuesta, decide la terminal."""
import json, os, re, secrets, shutil, subprocess, tempfile, threading, time
from datetime import datetime, timedelta
from pathlib import Path
from .util import XDG_CACHE, escribir_privado, leer_json

USO = XDG_CACHE / "panel-agente" / "uso.json"
TITULOS = {"Bash": "Ejecutar un comando", "Edit": "Editar un archivo", "MultiEdit": "Editar un archivo",
           "Write": "Escribir un archivo", "NotebookEdit": "Editar un cuaderno", "Read": "Leer un archivo",
           "WebFetch": "Abrir una página", "WebSearch": "Buscar en la web"}

VENTANAS = ("five_hour", "seven_day")


def _programa():
    casa = Path.home()
    for p in (shutil.which("claude"), casa / ".local/bin/claude", casa / ".claude/local/claude", casa / ".npm-global/bin/claude", casa / ".bun/bin/claude"):
        if p and os.access(p, os.X_OK): return str(p)
    return None


def _correr(*extra):
    """Salida de «claude -p» sin herramientas, sin tus ajustes ni ganchos y sin guardar la conversación."""
    prog = _programa()
    # Sin claves de API en el entorno: así usa tu sesión y nunca cobra aparte.
    env = {k: v for k, v in os.environ.items() if not k.startswith("ANTHROPIC_")}
    env["PATH"] = f"{Path(prog).parent}:{env.get('PATH', '/usr/bin')}"
    env["MAX_THINKING_TOKENS"] = "0"
    with tempfile.TemporaryDirectory() as d:
        return subprocess.run([prog, "-p", *extra, "--tools", "", "--strict-mcp-config", "--setting-sources", "", "--no-session-persistence"],
                              cwd=d, env=env, stdin=subprocess.DEVNULL, capture_output=True, text=True, timeout=90).stdout


def consultar(mensaje=True):
    """Uso del plan según el propio Claude Code: (límites, None) o (None, motivo).

    Primero lee /usage, que no gasta nada. Si esa versión no muestra ahí los porcentajes y [mensaje] lo permite,
    manda una pregunta mínima al modelo más liviano: su respuesta trae los límites (rate_limit_event)."""
    if not _programa(): return None, "Falta Claude Code en la laptop"
    try:
        lim = de_usage(_correr("/usage", "--output-format", "text"))
        if lim: return lim, None
        if not mensaje: return None, None
        return interpretar(_correr("Responde solo: ok", "--model", "haiku", "--output-format", "stream-json", "--verbose",
                                   "--system-prompt", "Responde solo: ok"))
    except subprocess.TimeoutExpired: return None, "Claude Code no respondió"
    except OSError: return None, "No se pudo abrir Claude Code"


MESES = {m: i for i, m in enumerate("jan feb mar apr may jun jul aug sep oct nov dec".split(), 1)}


def _instante(t, ahora=None):
    """«4:40pm» o «Jan 3, 10am» -> segundos Unix; -1 si no se entiende."""
    m = re.search(r"(?:([A-Z][a-z]{2})[a-z]* (\d{1,2})(?:,| at)? *)?(\d{1,2})(?::(\d\d))? ?([ap])m", t)
    if not m: return -1
    ahora = ahora or datetime.now()
    mes, dia, h, mi, ap = m.groups()
    r = ahora.replace(hour=int(h) % 12 + (12 if ap == "p" else 0), minute=int(mi or 0), second=0, microsecond=0)
    if mes and mes.lower() in MESES:
        r = r.replace(month=MESES[mes.lower()], day=int(dia))
        if (ahora - r).days > 30: r = r.replace(year=r.year + 1)
    elif r <= ahora: r += timedelta(days=1)
    return int(r.timestamp())


def de_usage(texto):
    lim = {}
    for clave, titulo in (("five_hour", r"Current session"), ("seven_day", r"Current week \(all models\)")):
        m = re.search(titulo + r"[^%]{0,80}?(\d+(?:\.\d+)?)% used([^\n]*(?:\n[^\n%]*[Rr]esets[^\n]*)?)", texto or "")
        if m: lim[clave] = {"used_percentage": float(m[1]), "resets_at": _instante(m[2])}
    return lim


def interpretar(salida):
    lim, error = {}, ""
    for linea in salida.splitlines():
        try: m = json.loads(linea)
        except ValueError: continue
        if not isinstance(m, dict): continue
        if m.get("type") == "rate_limit_event":
            info = m.get("rate_limit_info") or {}
            for k in VENTANAS:
                v = (info.get("unifiedWindows") or {}).get(k) or {}
                if isinstance(v.get("utilization"), (int, float)):  # aquí viene de 0 a 1
                    lim[k] = {"used_percentage": v["utilization"] * 100, "resets_at": v.get("resetsAt") or 0}
        elif m.get("type") == "result" and m.get("is_error"):
            error = str(m.get("result") or "")
    if lim: return lim, None
    bajo = error.lower()
    if "login" in bajo or "authenticat" in bajo or "api key" in bajo: return None, "Abre claude en la laptop e inicia sesión"
    if error: return None, "Claude Code respondió con un error"
    return None, "Actualiza Claude Code en la laptop"


class Claude:
    def __init__(self):
        self.cola, self.candado = {}, threading.Lock()
        self.uso, self.aviso, self.buscando = leer_json(USO), "", False
        self.ultima = self.mensaje = 0.0

    def estado(self):
        with self.candado:
            permisos = [{k: v for k, v in p.items() if k[0] != "_"} for p in self.cola.values()]
        ahora, r = time.time(), {}
        for corto, largo in (("cinco", "five_hour"), ("semana", "seven_day")):
            v = self.uso.get(largo) or {}
            if isinstance(v.get("used_percentage"), (int, float)):
                fin = v.get("resets_at") or 0
                queda = 100 if 0 < fin < ahora else max(0, 100 - v["used_percentage"])
                r[corto] = {"queda": round(queda), "usado": 100 - round(queda), "renueva": fin if fin > ahora or fin < 0 else 0}
        return {**r, "leido": self.uso.get("ts", 0), "aviso": self.aviso, "buscando": self.buscando, "permisos": permisos}

    def actualizar(self, cada_min=None):
        """Consulta el uso en segundo plano: al tocar la tarjeta, o sola cada 5 minutos.
        [cada_min] limita solo el mensaje mínimo que gasta algo; 0 lo deja para cuando toques."""
        ahora = time.time()
        with self.candado:
            if self.buscando or ahora - self.ultima < (20 if cada_min is None else 300): return True
            mensaje = cada_min is None or (cada_min > 0 and ahora - max(self.mensaje, self.uso.get("ts", 0)) >= cada_min * 60)
            self.buscando, self.ultima = True, ahora
            if mensaje: self.mensaje = ahora

        def ir():
            try: lim, aviso = consultar(mensaje)
            except Exception as e: lim, aviso = None, f"No se pudo leer ({type(e).__name__})"
            if lim: self.guardar_uso(lim)
            if lim or aviso: self.aviso = aviso or ""
            self.buscando = False
            print("uso de Claude:", aviso or ("leído" if lim else "sin cambios"), flush=True)
        threading.Thread(target=ir, daemon=True).start()
        return True

    def guardar_uso(self, limites):
        if isinstance(limites, dict) and limites:
            # Una ventana ausente no borra la otra: cada una puede faltar por separado.
            self.uso = {**self.uso, **{k: limites[k] for k in VENTANAS if isinstance(limites.get(k), dict)},
                        "ts": int(time.time())}
            escribir_privado(USO, json.dumps(self.uso))

    def pedir(self, d, espera, sigue):
        """Bloquea hasta que la tablet responda. Devuelve 'permitir', 'rechazar' o None."""
        herr, ent = str(d.get("tool_name") or ""), d.get("tool_input") or {}
        detalle = ent.get("command") or ent.get("file_path") or ent.get("notebook_path") or ent.get("url") or ent.get("query")
        completo = str(detalle) if detalle and herr == "Bash" else json.dumps(ent, ensure_ascii=False, indent=2)
        ident, listo = secrets.token_hex(8), threading.Event()
        p = {"id": ident, "titulo": TITULOS.get(herr) or f"Usar {herr}", "detalle": str(detalle or herr),
             "completo": completo[:20000], "recortado": len(completo) > 20000,
             "proyecto": Path(str(d.get("cwd") or "")).name, "vence": int(time.time() + espera), "_ev": listo, "_r": None}
        with self.candado:
            self.cola[ident] = p
        fin = time.monotonic() + espera
        while time.monotonic() < fin and not listo.wait(0.5):
            if not sigue():  # Claude Code dejó de esperar (respondiste en la terminal)
                break
        with self.candado:
            self.cola.pop(ident, None)
        return p["_r"]

    def responder(self, ident, si):
        with self.candado:
            p = self.cola.get(ident)
            if not p:
                return False
            p["_r"] = "permitir" if si else "rechazar"
        p["_ev"].set()
        return True
