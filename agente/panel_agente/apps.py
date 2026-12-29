"""Ventanas abiertas (Hyprland o niri) con su CPU y memoria, y cómo cerrarlas."""
import configparser, os, re, signal, threading, time
from pathlib import Path
from .util import XDG_RUNTIME, correr, correr_json

HZ, NUCLEOS = os.sysconf("SC_CLK_TCK"), os.cpu_count() or 1
PACIENCIA = 6      # segundos tras pedir el cierre antes de ofrecer «Forzar cierre»
CONGELADA = 4      # lecturas seguidas detenida o bloqueada en disco


def _proc(pid):
    """(padre, estado, tiempo de CPU, instante de inicio) de un proceso."""
    try:
        t = Path(f"/proc/{pid}/stat").read_text()
        c = t[t.rindex(")") + 2:].split()
        return int(c[1]), c[0], int(c[11]) + int(c[12]), int(c[19])
    except (OSError, ValueError, IndexError):
        return None


def _memoria(pid):
    for archivo, clave in (("smaps_rollup", "Pss:"), ("status", "VmRSS:")):
        try:
            for linea in Path(f"/proc/{pid}/{archivo}").read_text().splitlines():
                if linea.startswith(clave):
                    return int(linea.split()[1]) * 1024
        except (OSError, ValueError):
            pass
    return 0


WEB_INSTALADA = re.compile(r"^(crx_|(chrome|chromium|brave|msedge|vivaldi)-.+-)", re.I)


class Nombres:
    """Clase de la ventana -> nombre bonito, según los .desktop instalados."""

    def __init__(self):
        self.mapa, clases, webs = {}, {}, {}
        datos = os.environ.get("XDG_DATA_DIRS", "/usr/local/share:/usr/share").split(":")
        datos += [str(Path.home() / ".local/share"), "/var/lib/flatpak/exports/share"]
        for d in datos:
            for f in Path(d, "applications").glob("*.desktop"):
                cp = configparser.RawConfigParser(strict=False, interpolation=None)
                try:
                    cp.read(f, encoding="utf-8")
                    s = cp["Desktop Entry"]
                except (configparser.Error, KeyError, OSError, UnicodeDecodeError):
                    continue
                if s.get("Name"):
                    self.mapa.setdefault(f.stem.lower(), s["Name"])
                    if s.get("StartupWMClass"):  # las webs instaladas repiten la clase de su navegador
                        web = "--app" in s.get("Exec", "")
                        (webs if web else clases).setdefault(s["StartupWMClass"].lower(), s["Name"])
        self.mapa = {**webs, **clases, **self.mapa}

    def de(self, clase, titulo):
        k = clase.lower()
        return self.mapa.get(k) or clase.split(".")[-1].replace("-", " ").capitalize() or titulo or "Ventana"


class Apps:
    def __init__(self):
        self.nombres, self.antes, self.memoria = Nombres(), {}, {}
        self.cuando = time.monotonic()
        self.quietas, self.cerrando, self.ventanas, self.n = {}, {}, {}, 0
        self.titulos = []

    # --- compositor -------------------------------------------------------
    @staticmethod
    def _hypr():
        """Instancias de Hyprland vivas, la más reciente primero."""
        d = XDG_RUNTIME / "hypr"
        return [x.name for x in sorted(d.glob("*"), key=lambda x: -x.stat().st_mtime) if (x / ".socket.sock").exists()]

    def _leer_ventanas(self):
        for i in self._hypr():
            c = correr_json("hyprctl", "-i", i, "clients", "-j")
            if c is not None:
                return [{"pid": x["pid"], "ref": ("hypr", i, x["address"]), "clase": x.get("class") or "",
                         "titulo": x.get("title") or ""} for x in c if x.get("pid", 0) > 0 and x.get("mapped", True)]
        for s in sorted(XDG_RUNTIME.glob("niri.*.sock")):
            os.environ["NIRI_SOCKET"] = str(s)
            c = correr_json("niri", "msg", "--json", "windows")
            if c is not None:
                return [{"pid": x["pid"], "ref": ("niri", str(s), str(x["id"])), "clase": x.get("app_id") or "",
                         "titulo": x.get("title") or ""} for x in c if (x.get("pid") or 0) > 0]
        return []

    # --- lectura ----------------------------------------------------------
    def estado(self):
        ventanas, por_pid = self._leer_ventanas(), {}
        self.titulos = [v["titulo"] for v in ventanas]
        for v in ventanas:
            por_pid.setdefault(v["pid"], []).append(v)
        procs = {int(p): d for p in os.listdir("/proc") if p.isdigit() and (d := _proc(p))}
        ahora = time.monotonic()
        paso, self.cuando = max(0.2, ahora - self.cuando), ahora

        def duena(pid):  # la ventana de la que cuelga un proceso
            for _ in range(40):
                if pid in por_pid:
                    return pid
                d = procs.get(pid)
                if not d or d[0] <= 1:
                    return None
                pid = d[0]

        arbol, cpu = {p: [] for p in por_pid}, dict.fromkeys(por_pid, 0.0)
        for pid, (_, _, t, ini) in procs.items():
            v = duena(pid)
            if v is None:
                continue
            arbol[v].append(pid)
            previo = self.antes.get(pid)
            if previo and previo[1] == ini:
                cpu[v] += max(0, t - previo[0]) / HZ / paso / NUCLEOS * 100
        self.antes = {p: (d[2], d[3]) for p, d in procs.items()}
        if self.n % 4 == 0 or set(arbol) - set(self.memoria):  # leer la memoria cuesta más: cada 4 vueltas
            self.memoria = {v: sum(map(_memoria, ps)) for v, ps in arbol.items()}
        self.n += 1

        r, nuevas = [], {}
        for pid, vs in por_pid.items():
            d = procs.get(pid)
            if not d:
                continue
            self.quietas[pid] = self.quietas.get(pid, 0) + 1 if d[1] in "DT" else 0
            pedido = self.cerrando.get(pid)
            estado = "ok"
            if self.quietas[pid] >= CONGELADA:
                estado = "congelada"
            elif pedido:
                estado = "resiste" if ahora - pedido > PACIENCIA else "cerrando"
                if ahora - pedido > 60:
                    self.cerrando.pop(pid); estado = "ok"
            ident = f"{pid}.{d[3]}"  # pid + inicio: un pid reciclado nunca coincide
            nuevas[ident] = {"pid": pid, "ini": d[3], "refs": [v["ref"] for v in vs], "arbol": arbol[pid]}
            r.append({"id": ident, "nombre": self._nombre(pid, vs), "ventanas": len(vs),
                      "cpu": round(cpu[pid], 1), "mem": self.memoria.get(pid, 0), "estado": estado})
        self.ventanas = nuevas
        self.cerrando = {p: t for p, t in self.cerrando.items() if p in por_pid}
        self.quietas = {p: t for p, t in self.quietas.items() if p in por_pid}
        return sorted(r, key=lambda x: (x["estado"] not in ("congelada", "resiste"), -x["mem"]))

    def _nombre(self, pid, vs):
        """Las webs instaladas comparten proceso con su navegador: la fila lleva el nombre del navegador."""
        v = next((x for x in vs if not WEB_INSTALADA.match(x["clase"])), None)
        if v: return self.nombres.de(v["clase"], v["titulo"])
        try: prog = os.path.basename(os.readlink(f"/proc/{pid}/exe"))
        except OSError: prog = ""
        for clase in {"chrome": ("google-chrome", "chromium"), "chromium": ("chromium",), "brave": ("brave-browser",)}.get(prog, (prog,)):
            if clase in self.nombres.mapa: return self.nombres.mapa[clase]
        return self.nombres.de(vs[0]["clase"], vs[0]["titulo"])

    # --- acciones ---------------------------------------------------------
    def cerrar(self, ident):
        """Pide el cierre como la X de la ventana: la app puede preguntar si guardar."""
        v = self.ventanas.get(ident)
        if not v:
            return False
        vivas = {x["ref"] for x in self._leer_ventanas() if x["pid"] == v["pid"]}
        ok = False
        for ref in v["refs"]:
            if ref not in vivas:  # sin una ventana exacta el compositor podría cerrar la enfocada
                continue
            if ref[0] == "niri":
                ok |= correr("niri", "msg", "action", "close-window", "--id", ref[2]) is not None
                continue
            base = ["hyprctl", "-i", ref[1], "dispatch"]
            salida = correr(*base, f'hl.dsp.window.close({{ window = "address:{ref[2]}" }})')
            if (salida or "").strip() != "ok":  # Hyprland con configuración clásica, sin Lua
                salida = correr(*base, "closewindow", f"address:{ref[2]}")
            ok |= (salida or "").strip() == "ok"
        if ok:
            self.cerrando[v["pid"]] = time.monotonic()
        return ok

    def forzar(self, ident):
        """Termina el proceso de una ventana de la lista; se pierde lo que no se guardó."""
        v = self.ventanas.get(ident)
        d = v and _proc(v["pid"])
        if not d or d[3] != v["ini"]:
            return False
        try:
            os.kill(v["pid"], signal.SIGTERM)
        except OSError:
            return False

        def rematar():
            time.sleep(3)
            q = _proc(v["pid"])
            if q and q[3] == v["ini"]:
                try: os.kill(v["pid"], signal.SIGKILL)
                except OSError: pass
        threading.Thread(target=rematar, daemon=True).start()
        return True
