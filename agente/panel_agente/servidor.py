"""Servidor HTTPS para la tablet y el teléfono, y socket local para los ganchos de Claude Code."""
import ipaddress, json, os, secrets, shutil, socket, ssl, subprocess, threading, time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from . import config, tema
from .apps import Apps
from .audio import Audio
from .claude import Claude
from .habitacion import Habitacion
from .medios import Medios
from .zimaos import ZimaOS
from .util import SOCKET, correr, correr_json

PAQUETE = "casa.panel"
CUERPO_MAX = 8192


def avisar(*t):
    print(*t, flush=True)


def ips_lan():
    r = []
    for i in correr_json("ip", "-j", "-4", "addr", "show", "up", "scope", "global") or []:
        if i.get("ifname", "").startswith(("docker", "br-", "veth", "virbr", "tailscale", "tun", "wg")):
            continue
        r += [a["local"] for a in i.get("addr_info", []) if ipaddress.ip_address(a["local"]).is_private]
    return r


class Panel:
    def __init__(self):
        self.medios, self.audio, self.apps = Medios(), Audio(), Apps()
        self.claude, self.habitacion = Claude(), Habitacion()
        self.cambio, self.estado, self.version, self.clientes = threading.Condition(), None, 0, 0
        self.apurar = threading.Event()
        self.zimaos = ZimaOS(lambda: self.clientes > 0).iniciar()
        self.codigo, self.codigo_vence, self.intentos = None, 0, 0
        self.lan, self.nombre = ips_lan(), socket.gethostname()
        self._apps = []

    # Solo se mide mientras hay una tablet mirando: sin ella el agente casi no gasta.
    def medir(self):
        n = 0
        while True:
            if not self.clientes:
                n = 0
                time.sleep(0.3)
                continue
            try:
                if n % 2 == 0: self._apps = self.apps.estado()
                if n % 30 == 0:
                    self.lan = ips_lan()
                    self.claude.actualizar(config.ajustes()["claude"]["uso_cada_min"])
                e = {"t": "estado", "nombre": self.nombre, "lan": self.lan, "medios": self.medios.estado(self.apps.titulos),
                     "audio": self.audio.estado(), "apps": self._apps, "claude": self.claude.estado(),
                     "habitacion": self.habitacion.estado(), "nas": self.zimaos.estado()}
                with self.cambio:
                    self.estado, self.version = e, self.version + 1
                    self.cambio.notify_all()
            except Exception as ex:  # una lectura rara no debe tumbar el panel
                avisar("lectura fallida:", type(ex).__name__, ex)
            n += 1
            self.apurar.wait(1); self.apurar.clear()

    def accion(self, m):
        a, i = m.get("a"), str(m.get("id") or "")
        if a == "media": r = self.medios.orden(i, m.get("op"), m.get("v"))
        elif a == "abrir": r = self.medios.abrir(i)
        elif a == "volumen": r = self.audio.volumen(m["v"])
        elif a == "mudo": r = self.audio.mudo()
        elif a == "mic": r = self.audio.mic(bool(m["v"]))
        elif a in ("entrada", "salida"): r = self.audio.elegir(a, i)
        elif a == "cerrar": r = self.apps.cerrar(i)
        elif a == "forzar": r = self.apps.forzar(i)
        elif a == "permiso": r = self.claude.responder(i, m.get("v") is True)
        elif a == "uso": r = self.claude.actualizar()
        elif a == "habitacion": r = self.habitacion.poner(bool(m["v"]))
        else: r = False
        self.apurar.set()
        return bool(r)

    # --- emparejar: solo por el cable, con un código que dura tres minutos --
    def nuevo_codigo(self):
        self.codigo, self.codigo_vence, self.intentos = f"{secrets.randbelow(10**6):06d}", time.monotonic() + 180, 0
        return self.codigo

    def emparejar(self, codigo, tablet):
        if not self.codigo or time.monotonic() > self.codigo_vence or self.intentos >= 5:
            return None
        self.intentos += 1
        if not secrets.compare_digest(str(codigo).encode(), self.codigo.encode()):
            return None
        self.codigo = None
        avisar("aparato vinculado")
        return {"token": config.nuevo_token(tablet), "huella": config.huella(), "nombre": self.nombre,
                "puerto": config.ajustes()["laptop"]["puerto"], "busqueda": config.ajustes()["laptop"]["puerto_busqueda"],
                "lan": [] if config.ajustes()["laptop"]["solo_usb"] else ips_lan()}


class Pedido(BaseHTTPRequestHandler):
    protocol_version, timeout, server_version, sys_version = "HTTP/1.1", 20, "panel", ""
    panel: Panel

    def log_message(self, *a): pass

    def setup(self):
        super().setup()
        self.connection.settimeout(8)
        self.connection.do_handshake()  # aquí y no al aceptar: un cliente lento no frena a los demás
        self.connection.settimeout(20)

    def responder(self, codigo, cuerpo=b"", tipo="application/json"):
        if isinstance(cuerpo, dict): cuerpo = json.dumps(cuerpo, ensure_ascii=False).encode()
        self.send_response(codigo)
        self.send_header("Content-Type", tipo)
        self.send_header("Content-Length", str(len(cuerpo)))
        self.end_headers()
        self.wfile.write(cuerpo)

    def permitido(self):
        ip = ipaddress.ip_address(self.client_address[0])
        t = self.headers.get("Authorization", "")
        if (ip.is_private or ip.is_loopback) and t.startswith("Bearer ") and config.token_valido(t[7:]):
            return True
        self.close_connection = True
        self.responder(401)
        return False

    def do_GET(self):
        if not self.permitido(): return
        if self.path == "/eventos": return self.eventos()
        if self.path.startswith("/caratula/"):
            d = self.panel.medios.caratula(self.path.rsplit("/", 1)[1])
            return self.responder(200, d, "application/octet-stream") if d else self.responder(404)
        self.responder(404)

    def do_POST(self):
        try: n = int(self.headers.get("Content-Length") or 0)
        except ValueError: n = -1
        if not 0 < n <= CUERPO_MAX:
            self.close_connection = True
            return self.responder(413)
        crudo = self.rfile.read(n)
        try: m = json.loads(crudo)
        except ValueError: m = None
        if self.path == "/emparejar":
            local = ipaddress.ip_address(self.client_address[0]).is_loopback
            r = self.panel.emparejar(m.get("codigo", ""), str(m.get("tablet", ""))) if local and isinstance(m, dict) else None
            return self.responder(200, r) if r else self.responder(403)
        if not self.permitido(): return
        if self.path != "/accion" or not isinstance(m, dict): return self.responder(404)
        try: ok = self.panel.accion(m)
        except (KeyError, TypeError, ValueError): ok = False
        self.responder(200, {"ok": ok})

    def eventos(self):
        """Una línea JSON por novedad; la conexión queda abierta."""
        p = self.panel
        self.close_connection = True
        self.send_response(200)
        self.send_header("Content-Type", "application/x-ndjson")
        self.end_headers()
        enviar = lambda d: (self.wfile.write(json.dumps(d, ensure_ascii=False).encode() + b"\n"), self.wfile.flush())
        with p.cambio: p.clientes += 1; visto = p.version
        avisar("aparato conectado")
        firma = casa = None
        try:
            while True:
                f = tema.firma()
                if f != firma:
                    firma = f
                    enviar({"t": "tema", **tema.leer()})
                if (n := config.para_app()) != casa:
                    casa = n
                    enviar({"t": "ajustes", **casa})
                with p.cambio:
                    hay = p.cambio.wait_for(lambda: p.version != visto, 4)
                    e, visto = p.estado, p.version
                enviar(e if hay else {"t": "vivo"})
        except (OSError, ssl.SSLError):
            pass
        finally:
            with p.cambio: p.clientes -= 1
            avisar("aparato desconectado")


class Servidor(ThreadingHTTPServer):
    daemon_threads, allow_reuse_address = True, True

    def handle_error(self, request, client_address): pass  # cortes de red y saludos TLS a medias


def ganchos(panel):
    """Socket privado de tu usuario: por aquí llegan Claude Code y la orden «emparejar»."""
    SOCKET.unlink(missing_ok=True)
    s = socket.socket(socket.AF_UNIX)
    viejo = os.umask(0o177)
    try: s.bind(str(SOCKET))
    finally: os.umask(viejo)
    s.listen(16)

    def atender(c):
        with c:
            c.settimeout(5)
            try: m = json.loads(c.makefile("rb").readline(2_000_000))
            except (OSError, ValueError): return
            r = {}
            if m.get("t") == "uso":
                panel.claude.guardar_uso(m.get("limites")); panel.apurar.set()
            elif m.get("t") == "codigo":
                r = {"codigo": panel.nuevo_codigo()}
            elif m.get("t") == "permiso" and panel.clientes:  # sin tablet mirando no se hace esperar
                def sigue():
                    try: return c.recv(1, socket.MSG_PEEK | socket.MSG_DONTWAIT) != b""
                    except BlockingIOError: return True
                    except OSError: return False
                panel.apurar.set()
                r = {"r": panel.claude.pedir(m.get("d") or {}, config.ajustes()["claude"]["espera_permiso"], sigue)}
                panel.apurar.set()
            try: c.sendall(json.dumps(r).encode() + b"\n")
            except OSError: pass
    while True:
        c, _ = s.accept()
        threading.Thread(target=atender, args=(c,), daemon=True).start()


def puente_usb(puerto):
    """Mantiene el túnel del cable cada vez que se enchufa la tablet."""
    if not shutil.which("adb"):
        return avisar("sin adb: la conexión por cable no estará disponible")
    hechos = {}
    while True:
        for l in (correr("adb", "devices", espera=15) or "").splitlines()[1:]:
            serie, _, est = l.partition("\t")
            if est.strip() != "device": continue
            if serie not in hechos:
                hechos[serie] = PAQUETE in (correr("adb", "-s", serie, "shell", "pm", "path", PAQUETE, espera=10) or "")
                if not hechos[serie]:
                    hechos.pop(serie); continue
            if f"tcp:{puerto}" not in (correr("adb", "-s", serie, "reverse", "--list") or ""):
                correr("adb", "-s", serie, "reverse", f"tcp:{puerto}", f"tcp:{puerto}")
        time.sleep(8)


def busqueda(puerto_udp, puerto):
    """Responde «aquí estoy» si la IP de la laptop cambió. La tablet valida igual el certificado."""
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    try: s.bind(("0.0.0.0", puerto_udp))
    except OSError as e: return avisar("búsqueda en la red no disponible:", e)
    while True:
        d, de = s.recvfrom(64)
        if d == b"panel?" and ipaddress.ip_address(de[0]).is_private:
            s.sendto(f"panel {puerto}".encode(), de)


def servir():
    config.preparar()
    config.asegurar_certificado()
    c, panel = config.ajustes()["laptop"], Panel()
    Pedido.panel = panel
    srv = Servidor(("127.0.0.1" if c["solo_usb"] else "0.0.0.0", c["puerto"]), Pedido)
    ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    ctx.minimum_version = ssl.TLSVersion.TLSv1_2
    ctx.load_cert_chain(config.CERT, config.LLAVE)
    srv.socket = ctx.wrap_socket(srv.socket, server_side=True, do_handshake_on_connect=False)
    for f, a in ((panel.medir, ()), (ganchos, (panel,)), (puente_usb, (c["puerto"],))):
        threading.Thread(target=f, args=a, daemon=True).start()
    if not c["solo_usb"]:
        threading.Thread(target=busqueda, args=(c["puerto_busqueda"], c["puerto"]), daemon=True).start()
    avisar(f"agente listo en el puerto {c['puerto']}", "(solo USB)" if c["solo_usb"] else "")
    srv.serve_forever()
