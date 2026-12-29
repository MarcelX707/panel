"""Control remoto web para una tele LG webOS. Sirve la página y traduce sus botones al protocolo de la tele."""
import asyncio, ipaddress, json, os, socket, time
from urllib.parse import urlsplit
import aiohttp
from aiohttp import web

HERE = os.path.dirname(os.path.abspath(__file__))
TV_IP = os.environ.get("TV_IP", "")      # obligatoria: la de tu tele
TV_MAC = os.environ.get("TV_MAC", "")    # para encenderla por red
if not TV_IP: raise SystemExit("Falta TV_IP. Copia .env.ejemplo a .env y pon los datos de tu tele.")
# Botones de la página web, «Nombre=id» separados por punto y coma. Los de la app van en ajustes.toml.
APPS = [[i.strip(), n.strip()] for n, _, i in (x.partition("=") for x in os.environ.get("TV_APPS", "").split(";")) if i.strip()] or [
    ["com.webos.app.livetv", "Antena"], ["youtube.leanback.v4", "YouTube"], ["netflix", "Netflix"],
    ["com.webos.app.hdmi1", "HDMI 1"], ["com.webos.app.hdmi2", "HDMI 2"], ["com.webos.app.hdmi3", "HDMI 3"]]
TV_URL = os.environ.get("TV_URL", f"wss://{TV_IP}:3001")
PORT = int(os.environ.get("PORT", "8765"))
KEY = os.path.join(os.environ.get("DATA_DIR", os.path.join(HERE, "data")), "tv.key")
# App que se abre sola al encender la tele (vacío = ninguna). Solo si estuvo desconectada un rato
# y está en el menú o la antena, para no interrumpir lo que alguien ya esté viendo.
AUTO_APP = os.environ.get("AUTO_APP", "")
AUTO_AFTER = float(os.environ.get("AUTO_AFTER", "45"))
IDLE_APPS = {"", "com.webos.app.home", "com.webos.app.fullhome", "com.webos.app.livetv"}
# Salidas de sonido de webOS: óptica, HDMI ARC, parlantes de la tele, audífonos, línea y Bluetooth.
OUTPUTS = {"external_optical", "external_arc", "tv_speaker", "headphone", "lineout", "bt_soundbar", "tv_external_speaker"}
KEYS = set("UP DOWN LEFT RIGHT ENTER BACK HOME EXIT MENU INFO GUIDE VOLUMEUP VOLUMEDOWN CHANNELUP CHANNELDOWN "
           "PLAY PAUSE STOP REWIND FASTFORWARD RED GREEN YELLOW BLUE 0 1 2 3 4 5 6 7 8 9 DASH".split())
PERMS = ["LAUNCH", "CLOSE", "CONTROL_AUDIO", "CONTROL_POWER", "CONTROL_INPUT_TEXT", "CONTROL_MOUSE_AND_KEYBOARD",
         "CONTROL_INPUT_MEDIA_PLAYBACK", "CONTROL_INPUT_TV", "READ_INSTALLED_APPS", "READ_RUNNING_APPS", "READ_APP_STATUS"]


class TV:
    def __init__(self):
        self.http = self.ws = self.ptr = None
        self.waiting, self.clients, self.n = {}, set(), 0
        self.ptr_lock, self.wake_up = asyncio.Lock(), asyncio.Event()
        self.pair_requested, self.lost_at, self.auto = False, None, None
        self.state = {"on": False, "paired": os.path.exists(KEY), "pairing": False, "app": "", "volume": None, "muted": False, "output": ""}

    async def update(self, **kw):
        if any(self.state.get(k) != v for k, v in kw.items()):
            self.state.update(kw)
            for c in list(self.clients):
                try: await c.send_json(self.state)
                except Exception: self.clients.discard(c)

    async def run(self):
        """Mantiene la conexión. Sin clave solo conecta si alguien pide emparejar, para no mostrar avisos en la tele."""
        while True:
            pairing, self.pair_requested = self.pair_requested, False
            if pairing or os.path.exists(KEY):
                try: await self.session(pairing)
                except (aiohttp.ClientError, OSError, asyncio.TimeoutError, ValueError): pass
                if self.state["on"]:
                    self.lost_at = time.monotonic(); log("tele desconectada")
                if self.auto: self.auto.cancel()
                self.ws = self.ptr = None
                for f in self.waiting.values():
                    if not f.done(): f.set_exception(ConnectionError("La tele se desconectó"))
                self.waiting.clear()
                await self.update(on=False, pairing=False, paired=os.path.exists(KEY), app="")
            self.wake_up.clear()
            if not self.pair_requested:
                try: await asyncio.wait_for(self.wake_up.wait(), 3)
                except asyncio.TimeoutError: pass

    async def session(self, pairing):
        nudge()
        async with asyncio.timeout(5):
            ws = await self.http.ws_connect(TV_URL, ssl=False, heartbeat=10, max_msg_size=0)
        async with ws:
            payload = {"forcePairing": False, "pairingType": "PIN",
                       "manifest": {"manifestVersion": 1, "appVersion": "1.0", "permissions": PERMS}}
            if os.path.exists(KEY):
                with open(KEY) as f: payload["client-key"] = f.read().strip()
            await ws.send_json({"type": "register", "id": "register", "payload": payload})
            async for raw in ws:
                if raw.type != aiohttp.WSMsgType.TEXT: break
                m = json.loads(raw.data); i, p = m.get("id"), m.get("payload") or {}
                if i == "register":
                    if m["type"] == "registered":
                        self.save(p["client-key"]); self.ws = ws
                        gone = time.monotonic() - self.lost_at if self.lost_at else 0
                        log(f"tele conectada (ausente {gone:.0f} s)")
                        await self.update(on=True, paired=True, pairing=False)
                        if AUTO_APP and gone >= AUTO_AFTER: self.auto = asyncio.create_task(self.auto_open())
                        await ws.send_json({"type": "subscribe", "id": "vol", "uri": "ssap://audio/getVolume"})
                        await ws.send_json({"type": "subscribe", "id": "app", "uri": "ssap://com.webos.applicationManager/getForegroundAppInfo"})
                        await ws.send_json({"type": "subscribe", "id": "out", "uri": "ssap://audio/getSoundOutput"})
                    elif m["type"] == "error": return
                    elif p.get("pairingType"):
                        if not pairing:  # la tele olvidó la clave: se pide emparejar desde la página
                            os.remove(KEY); return
                        self.ws = ws; await self.update(pairing=True)
                elif i == "out" and "soundOutput" in p: await self.update(output=p["soundOutput"])
                elif i == "vol" and "volume" in p:
                    await self.update(volume=p["volume"], muted=bool(p.get("muted", p.get("mute", False))))
                elif i == "app" and "appId" in p: await self.update(app=p["appId"])
                elif i in self.waiting:
                    f = self.waiting.pop(i)
                    if not f.done():
                        if m["type"] == "error": f.set_exception(RuntimeError(m.get("error", "Error de la tele")))
                        else: f.set_result(p)

    async def auto_open(self):
        for _ in range(4):
            await asyncio.sleep(3)
            log(f"al encender: app actual '{self.state['app']}'")
            if self.state["app"] not in IDLE_APPS: return
            try: await self.call("system.launcher/launch", {"id": AUTO_APP})
            except Exception as e: log(f"no se pudo abrir {AUTO_APP}: {e}")

    def save(self, key):
        os.makedirs(os.path.dirname(KEY), exist_ok=True)
        with os.fdopen(os.open(KEY, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600), "w") as f: f.write(key)

    async def call(self, uri, payload=None):
        if not self.ws: raise ConnectionError("La tele está apagada o sin conexión")
        self.n += 1; i = str(self.n); f = self.waiting[i] = asyncio.get_running_loop().create_future()
        try:
            await self.ws.send_json({"type": "request", "id": i, "uri": "ssap://" + uri, "payload": payload or {}})
            return await asyncio.wait_for(f, 6)
        finally: self.waiting.pop(i, None)

    async def pointer(self, text):
        async with self.ptr_lock:
            for last in (False, True):  # la tele cierra este canal cuando quiere: se reabre y se reintenta una vez
                try:
                    if not self.ptr or self.ptr.closed:
                        path = (await self.call("com.webos.service.networkinput/getPointerInputSocket"))["socketPath"]
                        self.ptr = await self.http.ws_connect(path, ssl=False)
                        self.reader = asyncio.create_task(self.drain(self.ptr))
                    return await self.ptr.send_str(text + "\n\n")
                except (aiohttp.ClientError, OSError):
                    self.ptr = None
                    if last or not self.ws: raise

    async def drain(self, ptr):
        """Leer el canal es lo que permite enterarse de que la tele lo cerró."""
        async for _ in ptr: pass
        if self.ptr is ptr: self.ptr = None

    async def handle(self, m):
        t = m.get("t")
        if t == "key" and m.get("k") in KEYS: await self.pointer(f"type:button\nname:{m['k']}")
        elif t == "move": await self.pointer(f"type:move\ndx:{clamp(m.get('x'))}\ndy:{clamp(m.get('y'))}\ndown:0")
        elif t == "scroll": await self.pointer(f"type:scroll\ndx:0\ndy:{clamp(m.get('y'))}")
        elif t == "click": await self.pointer("type:click")
        elif t == "mute": await self.call("audio/setMute", {"mute": not self.state["muted"]})
        elif t == "output" and m.get("v") in OUTPUTS:
            await self.call("audio/changeSoundOutput", {"output": m["v"]})
            r = await self.call("audio/getSoundOutput")
            await self.update(output=r.get("soundOutput", ""))
        elif t == "app": await self.call("system.launcher/launch", {"id": str(m.get("id"))[:100]})
        elif t == "text": await self.call("com.webos.service.ime/insertText", {"text": str(m.get("s"))[:500], "replace": False})
        elif t == "del": await self.call("com.webos.service.ime/deleteCharacters", {"count": 1})
        elif t == "enter": await self.call("com.webos.service.ime/sendEnterKey")
        elif t == "off": await self.call("system/turnOff")
        elif t == "wake": wake(); self.wake_up.set()
        elif t == "pair" and not self.ws: self.pair_requested = True; self.wake_up.set()
        elif t == "pin" and self.state["pairing"]: await self.call("pairing/setPin", {"pin": str(m.get("v"))[:12]})


def log(t): print(time.strftime("%d/%m %H:%M:%S"), t, flush=True)


def clamp(v): return max(-300, min(300, int(v or 0)))


def wake():
    if not TV_MAC: return log("sin TV_MAC no se puede encender la tele")
    pkt = b"\xff" * 6 + bytes.fromhex(TV_MAC.replace(":", "")) * 16
    with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as s:
        s.setsockopt(socket.SOL_SOCKET, socket.SO_BROADCAST, 1)
        for host in ("255.255.255.255", TV_IP.rsplit(".", 1)[0] + ".255"):
            try: s.sendto(pkt, (host, 9))
            except OSError: pass


def nudge():
    """La tele deja de responder en WiFi cuando está inactiva; una consulta mDNS la vuelve a hacer visible."""
    q = bytes(5) + b"\x01" + bytes(6) + b"\x09LGwebOSTV\x05local\x00\x00\x01\x80\x01"
    with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as s:
        try: s.sendto(q, ("224.0.0.251", 5353))
        except OSError: pass


def local(req):
    """Solo acepta la red local, y solo páginas servidas por este mismo control."""
    try: ip = ipaddress.ip_address(req.remote)
    except ValueError: return False
    name = urlsplit("//" + req.host).hostname or ""
    try: ipaddress.ip_address(name); ok = True
    except ValueError: ok = name == "localhost" or name.endswith(".local")
    origin = req.headers.get("Origin")
    return (ip.is_private or ip.is_loopback) and ok and (origin is None or urlsplit(origin).netloc == req.host)


async def socket_handler(req):
    if not local(req): raise web.HTTPForbidden()
    tv, ws = req.app["tv"], web.WebSocketResponse(heartbeat=20, max_msg_size=4096)
    await ws.prepare(req); tv.clients.add(ws); await ws.send_json(tv.state)
    try:
        async for raw in ws:
            if raw.type != aiohttp.WSMsgType.TEXT: continue
            try: await tv.handle(json.loads(raw.data))
            except asyncio.TimeoutError: await ws.send_json({"error": "La tele no respondió"})
            except Exception as e: await ws.send_json({"error": str(e) or "No se pudo enviar"})
    finally: tv.clients.discard(ws)
    return ws


async def index(req):
    if not local(req): raise web.HTTPForbidden()
    return web.FileResponse(os.path.join(HERE, "static", "index.html"), headers={"Cache-Control": "no-cache"})


async def apps(req):
    if not local(req): raise web.HTTPForbidden()
    return web.json_response(APPS)


async def life(app):
    async with aiohttp.ClientSession() as h:
        app["tv"].http = h; task = asyncio.create_task(app["tv"].run())
        yield
        task.cancel()


async def make():
    app = web.Application(); app["tv"] = TV(); app.cleanup_ctx.append(life)
    app.add_routes([web.get("/", index), web.get("/apps", apps), web.get("/ws", socket_handler)])
    return app

if __name__ == "__main__": web.run_app(make(), port=PORT)
