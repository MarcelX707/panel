"""Todas las cuentas del panel en un solo lugar: verlas y salir de cada una."""
import subprocess, sys, time
from pathlib import Path
from . import claude, config

GANCHOS = Path(__file__).resolve().parents[1] / "ganchos"


def _permisos_conectados():
    try: return "panel-agente/ganchos" in (Path.home() / ".claude/settings.json").read_text()
    except OSError: return False


def estado():
    """(cuenta, cómo está, qué hacer) por cada una. No muestra claves."""
    p, a = config.leer(), config.ajustes()
    z, t, tele = p["zimaos"], p["tuya"], a["tele"]["direccion"] or a["nas"]["direccion"]
    dias = int((z.get("desde", 0) + 7 * 86400 - time.time()) / 86400)
    return [
        ("Claude Code", "instalado" if claude._programa() else "no está instalado", "entrar o cambiar de cuenta: abre «claude» y usa /login"),
        ("Permisos en la app", "conectados" if _permisos_conectados() else "sin conectar", "panel-agente " + ("salir claude" if _permisos_conectados() else "entrar claude")),
        ("ZimaOS", f"dentro, en {a['nas']['direccion']}; el pase se renueva solo y vence en {dias} días sin uso" if z.get("renovar") and dias >= 0
            else "el pase venció" if z.get("renovar") else "sin entrar", "panel-agente " + ("salir zimaos" if z.get("renovar") and dias >= 0 else "entrar zimaos")),
        ("Smart Life", f"interruptor vinculado, en {t['ip']}" if t.get("clave") else "sin vincular", "panel-agente " + ("salir smartlife" if t.get("clave") else "entrar smartlife")),
        ("Tele LG", f"servicio en {tele}:{a['tele']['puerto']}" if tele else "sin configurar", f"se empareja en http://{tele}:{a['tele']['puerto']}" if tele else "panel-agente editar"),
        ("Aparatos", ", ".join(p["tokens"]) or "ninguno", "panel-agente olvidar NOMBRE" if p["tokens"] else "./instalar.sh con el cable"),
    ]


def mostrar():
    for n, e, q in estado(): print(f"{n:20}{e}\n{'':20}{q}")


def permisos(quitar=False):
    subprocess.run([sys.executable, str(GANCHOS / "conectar_claude.py"), *(["--quitar"] if quitar else [])])


def salir(cual):
    if cual == "zimaos": config.guardar(zimaos={}); print("Listo: se borró el pase de ZimaOS de esta laptop.")
    elif cual == "smartlife": config.guardar(tuya={}); print("Listo: se borró la clave del interruptor de esta laptop.")
    elif cual == "claude": permisos(quitar=True)
    else: return False
    return True


def olvidar(nombre=None):
    """Quita el acceso a un aparato, o a todos."""
    t = config.leer()["tokens"]
    if nombre and nombre not in t: return print("No hay un aparato con ese nombre. Vinculados:", ", ".join(t) or "ninguno")
    config.guardar(tokens={k: v for k, v in t.items() if nombre and k != nombre})
    print("Listo. Pierde el acceso al reconectarse; para cortarlo ya: systemctl --user restart panel-agente")
