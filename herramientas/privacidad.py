#!/usr/bin/env python3
"""Busca datos personales en lo que git subiría. Sale con error si encuentra algo.

Compara con los valores reales de tu instalación (sin mostrarlos) y con patrones generales:
direcciones privadas, MAC, claves y archivos que no deberían viajar."""
import json, re, socket, subprocess, sys, tomllib
from pathlib import Path

raiz = Path(__file__).resolve().parent.parent
PERMITIDO = {"192.168.1.50", "192.168.1.60", "192.168.1.0", "00:00:00:00:00:00"}  # ejemplos de la documentación
PATRONES = {
    "dirección de red privada": r"\b(?:192\.168|10\.\d{1,3}|172\.(?:1[6-9]|2\d|3[01]))\.\d{1,3}\.\d{1,3}\b",
    "dirección MAC": r"\b(?:[0-9a-fA-F]{2}:){5}[0-9a-fA-F]{2}\b",
    "clave privada": r"-----BEGIN [A-Z ]*PRIVATE KEY-----",
    "pase JWT": r"\beyJ[\w-]{10,}\.[\w-]{10,}\.[\w-]{10,}",
    "token de GitHub o de API": r"\b(?:gh[pousr]_\w{30,}|github_pat_\w{30,}|sk-ant-[\w-]{20,})",
    "contraseña escrita en el código": r"(?i)(?:password|contrase[ñn]a|storePassword|local_key)\s*=\s*[\"'][^\"'$\s]{6,}[\"']",
}
ARCHIVOS = re.compile(r"(?:\.jks|\.keystore|\.pem|\.key|\.apk|/\.env|^\.env|privado\.json|mis-ajustes\.toml|devices\.json|local\.properties)$")


def propios():
    """Valores reales de esta laptop: {texto: qué es}."""
    r = {}
    c = Path.home() / ".config/panel-agente"
    def hojas(x, de):
        if isinstance(x, dict): [hojas(v, de) for v in x.values()]
        elif isinstance(x, str) and len(x) >= 7 and x not in PERMITIDO: r[x] = de
    try: hojas({k: v for k, v in json.loads((c / "privado.json").read_text()).items() if k in ("tuya", "zimaos", "tokens")}, "dato de privado.json")
    except (OSError, ValueError): pass
    try:
        a = tomllib.loads((c / "ajustes.toml").read_text())
        for s in ("nas", "tele"): hojas(a.get(s, {}).get("direccion", ""), "dirección de tu casa")
    except (OSError, ValueError): pass
    return r


def main():
    g = subprocess.run(["git", "ls-files", "-co", "--exclude-standard", "-z"], cwd=raiz, capture_output=True, text=True)
    if g.returncode: sys.exit("Esto no es todavía un repositorio: corre «git init» primero.")
    malos, avisos, mios = [], [], propios()
    yo = [x for x in (Path.home().name, socket.gethostname()) if len(x) > 3 and x not in ("root", "runner", "localhost")]
    for n in sorted(filter(None, g.stdout.split("\0"))):
        f = raiz / n
        if ARCHIVOS.search(n): malos.append((n, 0, "archivo que no debería subirse")); continue
        try: texto = f.read_text()
        except (OSError, UnicodeDecodeError): continue
        for i, l in enumerate(texto.splitlines(), 1):
            for que, p in PATRONES.items():
                if any(m.group() not in PERMITIDO for m in re.finditer(p, l)): malos.append((n, i, que))
            malos += [(n, i, que) for v, que in mios.items() if v in l]
            avisos += [(n, i) for x in yo if re.search(rf"\b{re.escape(x)}\b", l, re.I)]
    for n, i, que in malos: print(f"  {n}:{i}  {que}")
    for n, i in avisos: print(f"  aviso {n}:{i}  aparece tu usuario o el nombre de tu equipo")
    if malos: sys.exit(f"\n{len(malos)} cosas que revisar antes de subir.")
    print("Nada personal en lo que se subiría." + (" Revisa los avisos." if avisos else ""))


main()
