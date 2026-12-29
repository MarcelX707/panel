"""Vincula el interruptor de Smart Life: entras con un QR desde el teléfono y se guarda solo la clave local.

Usa la biblioteca oficial de Tuya con el registro público de Home Assistant, por eso el teléfono
muestra ese nombre. Al terminar se cierra esa sesión: la luz se maneja por tu red, sin la nube.
"""
import ipaddress, socket, time
from concurrent.futures import ThreadPoolExecutor
from . import config
from .util import correr_json

CLIENTE, ESQUEMA = "HA_3y9q4ak7g4ephrvke", "haauthorize"
VERSIONES = ("3.3", "3.4", "3.5", "3.1")
PUERTO = 6668


def _abierto(ip):
    try:
        with socket.create_connection((ip, PUERTO), 1.2): return ip
    except OSError: return None


def candidatos():
    """Equipos de tu propia red que hablan el protocolo de Tuya."""
    ips = set()
    for i in correr_json("ip", "-j", "-4", "addr", "show", "up", "scope", "global") or []:
        if i.get("ifname", "").startswith(("docker", "br-", "veth", "virbr", "tailscale", "tun", "wg")): continue
        for a in i.get("addr_info", []):
            red = ipaddress.ip_interface(f"{a['local']}/{max(22, a.get('prefixlen', 24))}").network
            if red.is_private: ips |= {str(x) for x in red.hosts()} - {a["local"]}
    with ThreadPoolExecutor(128) as e: return [x for x in e.map(_abierto, sorted(ips)) if x]


def leer(t):
    """Botones de encendido que informa el aparato, {} si no contesta con esa clave."""
    import tinytuya
    try:
        d = tinytuya.OutletDevice(t["id"], t["ip"], t["clave"], version=float(t["version"]))
        d.set_socketTimeout(2.5); d.set_socketRetryLimit(1)
        r = d.status() or {}
    except Exception:  # la biblioteca lanza de todo con una versión equivocada
        return {}
    return {k: v for k, v in (r.get("dps") or {}).items() if isinstance(v, bool)} if isinstance(r, dict) else {}


def ubicar(ident, clave, dps, ips=None, versiones=VERSIONES):
    """Busca en la red el aparato que responde a esa clave: da igual si el router le cambia la IP."""
    for ip in candidatos() if ips is None else ips:
        for v in versiones:
            t = {"id": ident, "clave": clave, "ip": ip, "version": v, "dps": dps}
            if dps in leer(t): return t
    return None


def _elegir(titulo, opciones):
    if len(opciones) == 1: return 0
    print(titulo)
    for n, o in enumerate(opciones, 1): print(f"  {n}. {o}")
    while True:
        r = input("Número: ").strip()
        if r.isdigit() and 1 <= int(r) <= len(opciones): return int(r) - 1


def vincular():
    try:
        import qrcode
        from tuya_sharing import LoginControl, Manager
    except ImportError:
        return print("Faltan bibliotecas. Corre ./agente/instalar.sh con internet y repite.")
    print("En el teléfono: Smart Life > Yo > engranaje > Cuenta y seguridad > Código de usuario.")
    codigo = input("Código de usuario: ").strip()
    login = LoginControl()
    r = login.qr_code(CLIENTE, ESQUEMA, codigo)
    if not r.get("success"): return print("Smart Life no aceptó ese código:", r.get("msg") or r.get("code"))
    token = r["result"]["qrcode"]
    q = qrcode.QRCode(border=2); q.add_data(f"tuyaSmart--qrLogin?token={token}"); q.print_ascii(invert=True)
    print("Escanéalo con Smart Life (botón + arriba, luego escanear) y confirma. Dirá «Home Assistant».")
    fin = time.time() + 150
    while time.time() < fin:
        ok, info = login.login_result(token, CLIENTE, codigo)
        if ok: break
        time.sleep(3)
    else: return print("Se acabó el tiempo. Vuelve a intentarlo.")

    print("Leyendo tus aparatos…")
    m = Manager(CLIENTE, codigo, info["terminal_id"], info["endpoint"], info, None)
    try:
        m.update_device_cache()
        luces = [(d, c) for d in m.device_map.values() for c, v in d.status.items()
                 if isinstance(v, bool) and c.startswith("switch") and getattr(d, "local_key", "")]
    finally:
        try: m.user_repository.unload(info["terminal_id"])  # cierra la sesión: ya no hace falta
        except Exception: print("Aviso: no pude cerrar la sesión; quítala en Smart Life si te molesta.")
    if not luces: return print("No encontré interruptores en esa cuenta.")
    d, c = luces[_elegir("¿Cuál es el de la habitación?", [f"{d.name} ({c}){'' if d.online else ', sin conexión'}" for d, c in luces])]
    dps = next((str(k) for k, v in (d.local_strategy or {}).items() if v.get("status_code") == c),
               c.removeprefix("switch_") if c.startswith("switch_") and c[7:].isdigit() else "20" if c == "switch_led" else "1")

    print("Buscándolo en tu red (hasta un minuto)…")
    t = ubicar(d.id, d.local_key, dps)
    if not t:
        n = len(candidatos())
        print(f"No contestó por la red local ({n} aparatos Tuya a la vista, botón {dps}).")
        return print("Es de Zigbee y pasa por un puente: no se puede manejar directo." if d.sub else
                     "Cierra Smart Life en el teléfono, revisa que la laptop y el interruptor estén en el mismo wifi y repite.")
    config.guardar(tuya=t)
    print(f"Listo: «{d.name}» está {'encendido' if leer(t).get(dps) else 'apagado'}. En unos segundos aparece en la tablet.")
