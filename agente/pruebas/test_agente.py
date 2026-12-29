"""Pruebas sin red ni escritorio: lo que interpreta el agente y cómo guarda la configuración."""
import json, os, sys, tempfile, unittest
from pathlib import Path

os.environ["XDG_CONFIG_HOME"] = os.environ["XDG_CACHE_HOME"] = tempfile.mkdtemp()
sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from panel_agente import claude, config, cuentas, zimaos  # noqa: E402


class Configuracion(unittest.TestCase):
    def setUp(self):
        for f in (config.AJUSTES, config.PRIVADO, config.VIEJO): f.unlink(missing_ok=True)
        config._cache = (None, config.BASE)

    def test_reparte_el_archivo_antiguo(self):
        config.DIR.mkdir(parents=True, exist_ok=True)
        config.VIEJO.write_text(json.dumps({"nas": "192.168.1.50", "tokens": {"a": "b"}, "tuya": {"clave": "x"}, "solo_usb": True}))
        config.preparar(Path(__file__).resolve().parents[2] / "ajustes.ejemplo.toml")
        self.assertEqual(config.ajustes()["nas"]["direccion"], "192.168.1.50")
        self.assertTrue(config.ajustes()["laptop"]["solo_usb"])
        self.assertEqual(config.leer()["tuya"], {"clave": "x"})
        self.assertFalse(config.VIEJO.exists())
        self.assertEqual(config.PRIVADO.stat().st_mode & 0o077, 0)
        self.assertIn("# por ejemplo", config.AJUSTES.read_text())  # los comentarios siguen ahí

    def test_lo_privado_no_llega_a_la_app(self):
        config.guardar(tuya={"clave": "SECRETO"}, zimaos={"pase": "SECRETO"}, tokens={"x": "SECRETO"})
        self.assertNotIn("SECRETO", json.dumps(config.para_app()))

    def test_cuentas(self):
        config.guardar(tuya={"clave": "SECRETO", "ip": "192.168.1.60"}, zimaos={"renovar": "SECRETO", "desde": 0}, tokens={"Mi tablet": "x", "Mi teléfono": "y"})
        t = str(cuentas.estado())
        self.assertNotIn("SECRETO", t); self.assertIn("el pase venció", t); self.assertIn("Mi tablet, Mi teléfono", t)
        cuentas.olvidar("Mi tablet"); self.assertEqual(list(config.leer()["tokens"]), ["Mi teléfono"])
        cuentas.salir("smartlife"); self.assertEqual(config.leer()["tuya"], {})

    def test_un_archivo_roto_no_detiene(self):
        config.fijar("nas", "direccion", "192.168.1.50")
        self.assertEqual(config.ajustes()["nas"]["direccion"], "192.168.1.50")
        config.AJUSTES.write_text("[nas\n")
        self.assertEqual(config.ajustes()["nas"]["direccion"], "192.168.1.50")


class Lecturas(unittest.TestCase):
    def test_uso_de_claude(self):
        r = claude.de_usage("Current session: 38% used · resets 4:40pm\nCurrent week (all models): 59% used · resets Jan 3, 10am\n")
        self.assertEqual((r["five_hour"]["used_percentage"], r["seven_day"]["used_percentage"]), (38, 59))

    def test_discos_de_zimaos(self):
        r = zimaos.interpretar({"data": [{"path": "/dev/sda", "children": [{"path": "/dev/sda1", "mount_point": "/media/Fotos", "size": "1000", "avail": "400"}]}]},
                               {"data": [{"path": "/dev/sda", "temperature": 38}, {"path": "/dev/sdb", "temperature": 194}]})
        self.assertEqual(r, [{"nombre": "Fotos", "total": 1000, "libre": 400, "temp": 38}])


if __name__ == "__main__": unittest.main()
