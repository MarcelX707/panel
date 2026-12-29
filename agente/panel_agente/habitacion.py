"""Interruptor Tuya / Smart Life por la red de la casa, sin pasar por la nube."""
import threading, time
from . import config, smartlife

try:
    import tinytuya
except ImportError:
    tinytuya = None


class Habitacion:
    def __init__(self):
        self.on, self.ok, self.candado = None, False, threading.Lock()
        threading.Thread(target=self._vigilar, daemon=True).start()

    @staticmethod
    def _datos():
        t = config.leer()["tuya"]
        return t if t.get("id") and t.get("clave") and t.get("ip") else None

    def _aparato(self, t):
        d = tinytuya.OutletDevice(t["id"], t["ip"], t["clave"], version=float(t.get("version") or 3.3))
        d.set_socketTimeout(3); d.set_socketRetryLimit(1)
        return d

    def _leer(self):
        t = self._datos()
        if not t or not tinytuya:
            self.ok = False
            return
        try:
            with self.candado:
                r = self._aparato(t).status() or {}
            v = (r.get("dps") or {}).get(str(t.get("dps") or "1"))
            self.ok = isinstance(v, bool)
            if self.ok:
                self.on = v
        except Exception:  # la biblioteca lanza de todo cuando el aparato no está
            self.ok = False

    def _vigilar(self):
        fallos = 0
        while True:
            self._leer()
            fallos = 0 if self.ok else fallos + 1
            if fallos and fallos % 45 == 8 and tinytuya and (t := self._datos()):  # ¿el router le cambió la IP?
                with self.candado:
                    n = smartlife.ubicar(t["id"], t["clave"], str(t.get("dps") or "1"), versiones=(str(t["version"]),))
                if n: config.guardar(tuya=n)
            time.sleep(4)

    def poner(self, on):
        t = self._datos()
        if not t or not tinytuya:
            return False
        try:
            with self.candado:
                r = self._aparato(t).set_status(bool(on), int(t.get("dps") or 1))
        except Exception:
            return False
        if isinstance(r, dict) and r.get("Error"):
            return False
        self.on, self.ok = bool(on), True
        return True

    def estado(self):
        return {"lista": bool(self._datos() and tinytuya), "ok": self.ok, "on": bool(self.on)}
