"""Uso: panel-agente ORDEN

  cuentas                          cómo está cada cuenta y qué hacer
  entrar zimaos|smartlife|claude   conecta una cuenta
  salir  zimaos|smartlife|claude   la desconecta y borra lo guardado aquí
  olvidar [APARATO]                quita el acceso a un aparato, o a todos
  editar                           abre tus ajustes
  uso · discos                     prueba la lectura de Claude o de los discos
  solo-usb si|no                   cierra o abre los puertos de red
  emparejar                        da un código para vincular un aparato"""
import json, os, shutil, socket, subprocess, sys, tomllib
from . import config
from .util import SOCKET


def pedir(m):
    s = socket.socket(socket.AF_UNIX)
    s.settimeout(5); s.connect(str(SOCKET))
    s.sendall(json.dumps(m).encode() + b"\n")
    return json.loads(s.makefile().readline())


def main():
    o = sys.argv[1] if len(sys.argv) > 1 else ""
    if o == "servir":
        from .servidor import servir
        servir()
    elif o == "emparejar":
        try: print(pedir({"t": "codigo"})["codigo"])
        except OSError: sys.exit("El agente no está corriendo: systemctl --user status panel-agente")
    elif o == "cuentas":
        from .cuentas import mostrar
        mostrar()
    elif o in ("zimaos", "smartlife") or (o == "entrar" and sys.argv[2:] and sys.argv[2] in ("zimaos", "smartlife", "claude")):
        cual = o if o != "entrar" else sys.argv[2]
        try:
            if cual == "zimaos":
                from .zimaos import entrar
                entrar()
            elif cual == "smartlife":
                from .smartlife import vincular
                vincular()
            else:
                from .cuentas import permisos
                permisos()
        except KeyboardInterrupt: print()
    elif o == "salir" and len(sys.argv) == 3:
        from .cuentas import salir
        if not salir(sys.argv[2]): sys.exit(__doc__)
    elif o == "discos":
        from .zimaos import mostrar
        mostrar()
    elif o == "uso":
        from .claude import consultar
        r, aviso = consultar()
        print(aviso or json.dumps(r, indent=2))
    elif o == "puerto": print(config.ajustes()["laptop"]["puerto"])
    elif o == "preparar": config.preparar(*sys.argv[2:3])
    elif o == "nas" and len(sys.argv) == 3: config.fijar("nas", "direccion", sys.argv[2])
    elif o == "editar":
        editor = next((e for e in (os.environ.get("EDITOR"), "nano", "micro", "nvim", "vim", "vi") if e and shutil.which(e.split()[0])), None)
        print(config.AJUSTES) if not editor else subprocess.run([*editor.split(), str(config.AJUSTES)])
        try: tomllib.loads(config.AJUSTES.read_text()); print("Guardado. La app lo toma sola; los puertos piden reiniciar el agente.")
        except ValueError as e: print("Hay un error en el archivo:", e)
    elif o == "olvidar":
        from .cuentas import olvidar
        olvidar(" ".join(sys.argv[2:]) or None)
    elif o == "solo-usb" and sys.argv[2:] in (["si"], ["no"]):
        config.fijar("laptop", "solo_usb", sys.argv[2] == "si"); print("Guardado. Reinicia: systemctl --user restart panel-agente")
    else: sys.exit(__doc__)


main()
