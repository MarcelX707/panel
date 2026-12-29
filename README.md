# Panel

Un panel para manejar tu laptop con Linux, tu NAS, tu tele LG y una luz wifi desde una tablet o un teléfono Android. Todo pasa dentro de tu red: no hay servidores de terceros ni cuentas nuevas.

![Pantalla Inicio en una tablet](docs/img/tablet-inicio.png)

<details><summary>Más imágenes</summary>

![Pantalla Controles en una tablet](docs/img/tablet-controles.png)
![Las tres páginas en un teléfono](docs/img/telefono.png)

</details>

Son vistas de ejemplo con datos inventados.

## Qué hace

- **Laptop**: música (MPRIS), volumen, micrófono, salidas de audio y apps abiertas, con cierre normal y forzado.
- **Claude Code**: cuánto te queda del plan, y permitir o rechazar comandos desde la app.
- **NAS**: CPU, memoria, temperatura, discos y consumo estimado.
- **Tele LG**: control completo, puntero, números, teclado y tus apps.
- **Luz**: un interruptor de Smart Life o Tuya, sin pasar por la nube.
- **Aspecto**: si usas [Ryoku](https://github.com/Ryoku-dev/Ryoku), los colores siguen tu fondo de pantalla en vivo.

Cada parte es opcional: lo que no configures queda como «Sin configurar» y el resto funciona.

**Guía rápida:** [instalar](#instalar) · [Linux y Windows](#linux-y-windows) · [administrar las cuentas](#administrar-las-cuentas) · [personalizar el panel](#personalizar-el-panel) · [tus datos](#tus-datos)

## Qué necesitas

- Linux con systemd (para Windows, mira [qué funciona ahí](#linux-y-windows)), PipeWire o PulseAudio, Python 3.11 y `adb`. La lista de apps abiertas funciona con Hyprland y niri.
- Android 10 o más nuevo.
- Para compilar la app: Android Studio, o un JDK 17 y el SDK de Android 34.

## Instalar

Activa la depuración por USB en tu Android, conéctalo y corre:

```
./herramientas/crear-firma.sh   # una sola vez: tu propia firma para la app
./instalar.sh
```

El segundo comando compila la app si hace falta, instala un servicio de tu usuario (sin sudo) y vincula el aparato con un código. El cable hace falta solo esa vez; después funciona por wifi. Para sumar otro aparato, repite `./instalar.sh` con él conectado.

Si usas `ufw`, el instalador te muestra los comandos para permitir solo tu red.

### Conectar lo tuyo

```
panel-agente editar             # dirección del NAS, discos, apps de la tele
panel-agente entrar zimaos      # entra a ZimaOS para leer los discos
panel-agente entrar smartlife   # vincula el interruptor con un QR
panel-agente cuentas            # muestra cómo quedó todo
```

El comando queda en `~/.local/bin/panel-agente`. Si tu terminal no lo encuentra, escríbelo con la ruta completa.

**NAS.** Necesita [Glances](https://github.com/nicolargo/glances) con su servidor web. Con ZimaOS o CasaOS, `entrar zimaos` agrega todos los discos, su temperatura y los vatios de la CPU.

**Tele LG.** Corre la carpeta `tele/` en un equipo siempre encendido, como el NAS:

```
cd tele && cp .env.ejemplo .env   # pon la IP y la MAC de tu tele
mkdir -p data && docker compose up -d --build
```

Abre `http://IP-DEL-EQUIPO:8765` y empareja la tele una vez. La carpeta `data` debe ser del usuario 1000; si usas otro, pon `UID_TELE` y `GID_TELE` en `.env`.

## Linux y Windows

La app es la misma. Lo que cambia es el equipo al que se conecta: el agente, que maneja la laptop y guarda las cuentas, **solo corre en Linux**.

| | Linux | Windows |
|---|---|---|
| Música, volumen, micrófono, apps abiertas | Sí | No |
| Luz de Smart Life | Sí | No |
| Uso y permisos de Claude Code | Sí | No (*) |
| Discos y vatios de ZimaOS | Sí | No |
| NAS por Glances: CPU, memoria, temperatura | Sí | Sí, sin agente |
| Control de la tele: flechas, puntero, números, teclado, HDMI | Sí | Sí, sin agente |
| Botones de tus apps de la tele | Sí | Solo si la app ya los recibió de un agente en Linux |
| Compilar e instalar la app | Sí | Sí |

(*) Los límites de Claude son de tu cuenta, no del equipo. Si usas Claude en Windows, ese gasto también aparece en el panel cuando se conecta a tu Linux.

### En Linux

`./instalar.sh` deja todo andando. Para revisar el servicio:

```
systemctl --user status panel-agente      # ¿está corriendo?
journalctl --user -u panel-agente -f      # qué está haciendo
systemctl --user restart panel-agente     # reiniciarlo
```

Si tienes varias laptops con Linux, instala el agente en cada una. La app se conecta a una a la vez: la última que vinculaste. Puedes copiar `ajustes.toml` de un equipo a otro. No copies `privado.json`: en el equipo nuevo entra otra vez a cada cuenta.

### En Windows

Necesitas las [platform-tools de Android](https://developer.android.com/tools/releases/platform-tools) para `adb`. Los scripts `.sh` son de Linux; en PowerShell se hace así:

```powershell
cd android
.\gradlew.bat assembleDebug
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

Después abre la app, entra a **Ajustes** (el botón de los controles deslizantes, arriba a la derecha) y escribe la dirección de tu NAS. Con eso funcionan Glances y la tele, si las dos cosas corren en ese equipo.

El servicio de la tele también puede correr en Windows con Python, sin Docker:

```powershell
cd tele
pip install -r requirements.txt
$env:TV_IP = "192.168.1.60"; $env:TV_MAC = "00:00:00:00:00:00"   # los de tu tele
python servidor.py
```

Permite Python en el Firewall de Windows solo para redes privadas. En ese caso, la dirección que escribes en la app es la de ese PC. Esta parte de Windows no está probada todavía; si algo falla, abre un *issue*.

Con **arranque dual**, el teléfono y la tablet siguen vinculados a Linux: al volver a iniciarlo se reconectan solos. WSL no sirve para el agente, porque no ve la música ni las ventanas de Windows.

## Administrar las cuentas

```
panel-agente cuentas
```

Muestra cada cuenta, cómo está y qué hacer con ella, sin mostrar claves. Cada una se conecta y se desconecta por separado:

| Cuenta | Conectar | Desconectar aquí | Cambiar de cuenta |
|---|---|---|---|
| Claude Code, uso del plan | Abre `claude` y usa `/login` | `/logout` dentro de `claude` | `/login` con la otra cuenta |
| Claude Code, permisos en la app | `panel-agente entrar claude` | `panel-agente salir claude` | No depende de la cuenta |
| ZimaOS | `panel-agente entrar zimaos` | `panel-agente salir zimaos` | Vuelve a entrar con el otro usuario |
| Smart Life | `panel-agente entrar smartlife` | `panel-agente salir smartlife` | Vuelve a entrar con la otra cuenta |
| Tele LG | `http://IP-DEL-EQUIPO:8765` | Borra `tele/data/tv.key` y reinicia el servicio | Cambia `TV_IP` y `TV_MAC` en `tele/.env` |
| Tablets y teléfonos | `./instalar.sh` con el cable | `panel-agente olvidar "NOMBRE"` | Vincula de nuevo |

- **ZimaOS** queda abierto mientras la laptop se use. Tras siete días apagada, hay que entrar otra vez. `salir zimaos` borra el pase de tu laptop, pero no avisa al NAS: el que ya se entregó vence solo, en siete días como máximo.
- **Smart Life** se usa solo para obtener la clave del interruptor; después no queda ninguna sesión. Si lo vuelves a agregar en Smart Life, la clave cambia y hay que repetir el comando.
- **Si pierdes un teléfono**, corre `panel-agente olvidar "NOMBRE"` y luego `systemctl --user restart panel-agente`. Sin nombre, quita el acceso a todos.
- **`panel-agente uso`** y **`panel-agente discos`** prueban esas lecturas y te dicen qué falta.

El uso de Claude se lee con `/usage`, que no gasta nada. Si tu versión no muestra ahí los porcentajes, se manda un mensaje mínimo a Haiku, como mucho cada 15 minutos: cuenta como uso y puede iniciar una ventana de 5 horas. Con `uso_cada_min = 0` sale solo cuando tocas los porcentajes.

## Personalizar el panel

### Sin tocar código

`panel-agente editar` abre tus ajustes. La app toma los cambios sola, sin reinstalar; solo los puertos y `solo_usb` piden reiniciar el agente. Todos los valores están explicados en [`ajustes.ejemplo.toml`](ajustes.ejemplo.toml).

| Quiero cambiar | Sección | Valor |
|---|---|---|
| Qué discos se ven y en qué orden (hasta 4) | `[nas]` | `discos` |
| La estimación de consumo | `[nas]` | `consumo_base`, `consumo_cpu` |
| Las apps de la tele (hasta 8) | `[tele]` | `apps` |
| Los 4 botones del control corto | `[tele]` | `inicio` |
| Los botones de salida de sonido (hasta 2) | `[tele]` | `sonido` |
| Los reproductores que siempre aparecen | `[laptop]` | `reproductores` |
| Cuánto espera Claude tu respuesta | `[claude]` | `espera_permiso` |

Por ejemplo, para poner tus propias apps en el control corto:

```toml
[tele]
inicio = ["YouTube", "Plex"]
apps = [
  { nombre = "YouTube", id = "youtube.leanback.v4" },
  { nombre = "Plex", id = "cdp-30" },
]
```

Los colores no se eligen aquí: con Ryoku salen de tu fondo de pantalla, y sin Ryoku se usa la paleta oscura incluida.

### Cambiando el diseño

Las rutas parten de `android/app/src/main/`. Después de cualquier cambio, conecta tus aparatos y corre `./actualizar.sh`: vuelve a compilar si tienes el SDK, reinstala y conserva la vinculación.

| Quiero cambiar | Dónde |
|---|---|
| El orden o el tamaño de las tarjetas en la tablet | `res/layout/pantalla_inicio.xml` y `pantalla_controles.xml` |
| Lo mismo en el teléfono | `res/layout/tel_inicio.xml`, `tel_laptop.xml` y `tel_tele.xml` |
| Una tarjeta por dentro | `res/layout/tarjeta_*.xml` (tablet), `tel_*.xml` (teléfono) |
| El nombre de una tarjeta y su palabra en japonés | `app:titulo` y `app:glosa` en ese archivo |
| Los colores sin Ryoku | `FIRMA_OSCURA` y `FIRMA_CLARA`, en `java/casa/panel/tema/Paleta.kt` |
| Las letras | `res/font/` y `java/casa/panel/tema/Tema.kt` |
| La forma de botones, barras y flechas | `java/casa/panel/vista/` |
| Los íconos | `res/drawable/ic_*.xml` |
| El nombre y el ícono de la app | `res/values/textos.xml` y `res/drawable/ic_panel.xml` |

- **Mover una tarjeta:** cambia de lugar su línea `<include … />`. El tamaño lo da `layout_weight` en el archivo de la tarjeta.
- **Esconder una tarjeta:** agrega `android:visibility="gone"` a su `<include>`. No la borres, porque el código la busca al iniciar.
- **Colores:** las tarjetas usan nombres de función, no colores. `app:fondo="slab"` es una tarjeta, `"field"` un botón y `"sel"` el acento. Los valores están en `Paleta.kt`.
- **Vista previa:** Android Studio muestra los archivos de `res/layout/`. Las listas de apps, discos y reproductores se ven vacías ahí, porque se llenan al usar la app.

### Agregando un dato nuevo

Un dato viaja así: el agente lo lee, lo manda cada segundo y la app lo pinta. Este ejemplo muestra la batería de la laptop en el título de «Apps abiertas».

1. En `agente/panel_agente/servidor.py`, agrega el import y la función antes de `class Panel`:

   ```python
   from pathlib import Path

   def bateria():
       """Porcentaje de la batería, o None si no hay."""
       for f in Path("/sys/class/power_supply").glob("BAT*/capacity"):
           return int(f.read_text())
   ```

2. En el mismo archivo, súmalo al estado, después de `"nas": self.zimaos.estado()`:

   ```python
   "nas": self.zimaos.estado(), "bateria": bateria()}
   ```

3. En `java/casa/panel/pantalla/Inicio.kt`, dentro de `apps`, después de la línea que empieza con `val l =`:

   ```kotlin
   titulo.nota = if (e == null || e.isNull("bateria")) "CPU y memoria" else "Batería ${e.getInt("bateria")}%"
   ```

4. Corre `./actualizar.sh`.

Para que un botón haga algo en la laptop, agrega su caso en `Panel.accion`, en `servidor.py`, y llámalo desde la app con `panel.agente.accion("nombre", "v" to valor)`.

| Parte | En el agente | En la app |
|---|---|---|
| Música | `medios.py` | `Inicio.kt`, objeto `musica` |
| Audio y micrófono | `audio.py` | `Controles.kt` e `Inicio.kt`, objeto `Micro` |
| Apps abiertas | `apps.py` | `Inicio.kt`, objeto `apps` |
| Claude | `claude.py` y `ganchos/` | `Inicio.kt`, objeto `claude` |
| Luz | `habitacion.py`, `smartlife.py` | `Inicio.kt`, objeto `Luz` |
| NAS | `zimaos.py` | `red/NasCliente.kt` e `Inicio.kt`, objeto `nas` |
| Tele | no pasa por el agente: `tele/servidor.py` | `red/TeleCliente.kt` y `Controles.kt` |
| Colores | `tema.py` | `tema/Paleta.kt` |

## Tus datos

El proyecto no guarda nada tuyo dentro de su carpeta. Todo queda en `~/.config/panel-agente/`, legible solo por tu usuario:

| Archivo | Qué tiene |
|---|---|
| `ajustes.toml` | Lo que eliges: direcciones, discos, apps. Sin claves. |
| `privado.json` | Clave local del interruptor, pase renovable de ZimaOS y huella de los aparatos vinculados. |
| `cert.pem`, `llave.pem` | El certificado de tu laptop, creado al instalar. |

- Las contraseñas se escriben en la terminal y no se guardan. El pase de ZimaOS da el mismo acceso que tu sesión, y viaja sin cifrar por tu red, igual que al usar su página.
- La app se vincula solo por el cable, con un código de un uso. Después habla por TLS y solo acepta el certificado de tu laptop.
- El agente nunca aprueba un permiso de Claude por su cuenta. Si no respondes en 45 segundos, pregunta la terminal. Lo que no cabe entero en la tarjeta se muestra completo antes de permitir.
- La app habla sin cifrar con Glances y con el servicio de la tele, dentro de tu red. No los expongas a internet.
- `panel-agente solo-usb si` cierra los puertos de red; pide reiniciar el agente.

### Antes de subir tu copia

`herramientas/privacidad.py` compara lo que git subiría con tus datos reales. Para que corra solo antes de cada commit:

```
git config core.hooksPath .githooks
```

## Cómo está ordenado

```
ajustes.ejemplo.toml     plantilla de la configuración
instalar.sh              agente, app y vinculación
actualizar.sh            compila si hace falta y reinstala, sin volver a vincular
revisar.sh               capturas y estado, en capturas/ (git la ignora)
android/                 la app, en Kotlin y sin dependencias
  app/src/main/java/casa/panel/
    MainActivity.kt      elige tablet o teléfono y reparte lo que llega
    Ajustes.kt           lo que la app recuerda y lo propio de cada casa
    pantalla/  red/  tema/  vista/
  app/src/main/res/layout/
    panel.xml, pantalla_*, tarjeta_*   tablet
    telefono.xml, tel_*                teléfono
agente/                  servicio de la laptop, en Python
tele/                    servicio de la tele LG, en Docker
herramientas/            firma propia y revisión de privacidad
```

## Quitarlo

```
~/.local/bin/panel-agente salir claude
systemctl --user disable --now panel-agente
rm -r ~/.local/share/panel-agente ~/.config/panel-agente ~/.config/systemd/user/panel-agente.service ~/.local/bin/panel-agente
```

## Licencia

[GPL-3.0](LICENSE). Los créditos están en [CREDITOS.md](CREDITOS.md).
