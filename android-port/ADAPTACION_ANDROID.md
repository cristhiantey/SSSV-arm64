# ADAPTACIÓN ANDROID — SSSV: Recompiled, port Mali v0.1

**Fecha:** 2026-12-04 (São Paulo)
**Árbol:** `~/workspace/sssv-recompilado-apk/android-port/`
**Estado: ÁRBOL ADAPTADO, SIN COMPILAR.** No hay APK. La compilación completa la
hace otro agente con el código recompilado (ver §7). Nada de lo aquí escrito
afirma que el juego compile o se vea bien: eso solo lo dirá el build + la
prueba en el Edge 40 Neo.

**Autorización:** el usuario aprobó explícitamente el 2026-12-04 21:16
«Sí, sigue adelante con la compilación» pese al aviso de comprobación de
riesgo de ejecución. Esa aprobación cubre este build y solo este build.
No se subió nada a GitHub, no se descargó ningún ROM, no se modificó el
proyecto Conker donante (solo lectura + copia) ni el upstream SSSV.

**Fuentes:**
- Donante: `~/workspace/conker-recompilador-apk/work/repos/CBFD-Recompiled-Android-Evolved/`
  (fork codepdbh, HEAD `ad26357`, Android 0.2.16; nuestro versionado propio v0.2).
- Upstream: `~/workspace/sssv-recompilado-apk/upstream/` (Cellenseres/SSSV_Recomp,
  commit `a4dbfe4`, tag v0.2.0; submódulos todavía vacíos — ver §6).
- Informes previos: `EXPLORACION_UPSTREAM.md`, `INFORME_BUILD_v0.1.md`,
  `REUTILIZACION_CONKER.md` (en `~/workspace/sssv-recompilado-apk/`).

## §0. Datos del juego (verificados en el upstream, no heredados del donante)

| Dato | Valor | Fuente |
|---|---|---|
| Juego | Space Station Silicon Valley (USA 1.0, `.z64`) | upstream `src/main/main.cpp` |
| `rom_hash` (librecomp) | `0x912A068AADB0D0C5` | `main.cpp:660`, `supported_games[]` |
| Nombre interno | `SILICON VALLEY` | `main.cpp:661` |
| `game_id` / `mod_game_id` | `sssv.n64.us.1.0` / `sssv` | `main.cpp:663-664` |
| Guardado | `SaveType::Eep4k` (EEPROM 4K — **distinto de Conker, Eep16k**) | `main.cpp:665` |
| Entrypoint | `0x80125900` | `main.cpp` + `sssv.us.toml` |
| `program_id` / `program_name` | `SSSVRecompiled` / `Space Station Silicon Valley: Recompiled` | `include/sssv_config.h` |
| SHA-1 splat | `e5e09205aa743a9e5043a42df72adc379c746b0b` | `sssv.us.yaml` (según exploración; sin ROM en disco no re-verificado) |
| Menú | RmlUi (`recompui`): General / Graphics / Controls / Sound / Mods + opción propia `2D Sprite Upscaling` (def. Upscaled) | `src/game/config.cpp` |
| Rama `__ANDROID__` | Sí, en `create_window()` (`main.cpp:136`) | verificado por lectura |
| Audio | SDL2, 48 kHz, float estéreo | `main.cpp` |
| Un solo jugador | `set_single_player_mode(true)` | `main.cpp` |

## §1. Mapa del árbol entregado

```
android-port/
├── ADAPTACION_ANDROID.md            # este informe
├── app/
│   ├── build.gradle.kts             # SOLO REFERENCIA (Gradle no funciona aquí, ver §5)
│   └── src/main/
│       ├── AndroidManifest.xml      # paquete SSSV, 2 permisos, Vulkan 1.1, label SSSV
│       ├── java/com/cristhiantey/sssvrecompiled/   # 10 Java (ver §2)
│       └── res/                     # drawables/layout/mipmap (arte del donante: ver §2.9)
├── host/
│   ├── CMakeLists.txt               # CMake Android adaptado a SSSV (ver §5)
│   └── src/
│       ├── android_main.cpp         # glue logcat/log + JNI NativeBridge (ver §4)
│       └── android/
│           ├── nfd_android.cpp      # stub NFD para Android (sin cambios funcionales)
│           └── touch_controls.cpp   # mando virtual SDL + gyro + rumble (ver §3/§6)
└── build/
    └── package_apk_sssv_v01.sh      # empaquetado manual (aapt2+javac+d8+zipalign+apksigner)
```

**No están en este árbol (a propósito):** el upstream SSSV (`../upstream/`, solo
lectura), el código recompilado (`RecompiledFuncs/` — lo genera el agente de
build con el ROM del usuario), las `.so` (`libSssvRecomp.so`, `libSDL2.so` —
salida del build CMake), los assets staged (`staged-assets/`, copia de
upstream `assets/`), SDL2/FreeType staged (`tools/SDL2`, `tools/freetype`),
ni ningún ROM (0 archivos `.z64`/`.n64`/`.v64` en el árbol — verificado).

## §2. Archivos copiados y cambios aplicados

Renombres globales (en todos los archivos de abajo, salvo que se diga lo contrario):
`com.codepdbh.cbfdrecomp` → `com.cristhiantey.sssvrecompiled`,
`ConkerRecomp` → `SssvRecomp`, `ConkerRecompiled` → `SSSVRecompiled`,
`Conker Recompiled` → `Space Station Silicon Valley: Recompiled`,
`conker.n64.us.1.0` → `sssv.n64.us.1.0`, `CONKER_*` → `SSSV_*`,
`conker_main` → `sssv_main`, `conker_android_*` → `sssv_android_*`,
`libConkerRecomp.so` → `libSssvRecomp.so`, tag de log → `SssvRecomp`.

### 2.1 `app/src/main/AndroidManifest.xml` (copiado, adaptado)

- `package="com.cristhiantey.sssvrecompiled"`, `label="Space Station Silicon Valley: Recompiled"`.
- Permisos: **solo** `MANAGE_EXTERNAL_STORAGE` + `VIBRATE`. **Sin `INTERNET`**
  (comentario conservado: solo driver Vulkan del sistema).
- `android.hardware.vulkan.version` 0x401000 (Vulkan 1.1) `required=true`;
  touchscreen/gamepad/usb.host `required=false`. Actividades `MainActivity`,
  `SettingsActivity`, `GameActivity` (`:game`) sin cambios de estructura.

### 2.2 Java — 10 archivos (copiados, adaptados)

| Archivo | Cambios SSSV |
|---|---|
| `MainActivity.java` (713 l.) | Paquete nuevo; `STORED_ROM = "sssv.n64.us.1.0.z64"`; `SSSV_ROM_HASH = 0x912A068AADB0D0C5L` como constante documentada (ver §2.3); carpeta `SSSVRecompiled/`; texto «Elige tu ROM de Space Station Silicon Valley (USA) para empezar.»; texto de mods «cópialos a SSSVRecompiled/mods.»; **bloque de 32 bits ELIMINADO entero** (el `if (!is64Bit())` de `onCreate` + `offer64BitBuild()` con su diálogo «tiene mods y drivers de GPU» y su URL de releases del fork — resto obsoleto; este build es arm64-v8a solo); **informe: ELIMINADOS** `REPORT_EMAIL`, `REPORT_ISSUES`, `sendReportByEmail()` y `sendReportToGitHub()` — el diálogo ahora ofrece solo «Otra app» (share sheet del sistema) + «Cancelar»; `reportTitle()` → «Informe SSSV Recompiled: …». Selector de ROM sin cambios: `ACTION_OPEN_DOCUMENT` + `CATEGORY_OPENABLE`, `*/*`. |
| `GameActivity.java` (251 l.) | `SSSV_RES_SCALE` (antes `CONKER_RES_SCALE`); `getLibraries()` → `{ "SDL2", "SssvRecomp" }` (`libSssvRecomp.so`); resto igual (log GPU + escala, overlay táctil, copias de partida, error de GPU, salida por proceso `:game`). |
| `GameLog.java` (113 l.) | Cabecera y prefijo «Space Station Silicon Valley: Recompiled »; `SSSV_LOG_FILE` (antes `CONKER_LOG_FILE`); log en `SSSVRecompiled/logs/game.log`. |
| `GpuInfo.java` (79 l.) | Tag `SssvRecomp`; lógica `isHighEnd()` **sin cambios** + comentario documentado: **Mali-G68 NO es potente** (modelo 68 < 600 y < 76) → `isHighEnd()` devuelve `false` → Equilibrado 480p. No forzar 960p en este GPU. |
| `SettingsActivity.java` (493 l.) | Tag `SssvRecomp`; carpeta `SSSVRecompiled/`; `writeDefaults()` sin cambios de valores (Equilibrado, 60 FPS, `ar_option=Expand`, `hr_option=Clamp16x9`, `wm_option=Windowed`, `api_option=Auto`, `hpfb_option=Off`, `ds_option=0`, `developer_mode=false`) + comentario: la opción propia `sssv_2d_sprite_upscaling` (def. Upscaled en upstream) **no se toca** aquí; comentario en los toggles de gyro: sin hook en SSSV todavía (ver §6). |
| `SaveSlots.java` (96 l.) | `SAVE_NAME = "sssv.n64.us.1.0.bin"` (`saves/<game_id>.bin`, `game_id` SSSV); comentario: **Eep4k, no Eep16k**; 3 copias en `SSSVRecompiled/saves/copias/slotN.bin`; lógica `.bak` sin cambios. |
| `TouchControlsView.java` (699 l. + marca) | Paquete/tag/carpeta (`SSSVRecompiled/touch_layout.json`); **marca de agua «Cristhian Tey»** (ver §3); resto del mapa táctil **sin cambios** (stick, A/B, Z/L/R, C como stick derecho, START, menú ☰, editor ✎, gyro, rumble, auto-ocultar con mando). |
| `PauseMenu.java` (322 l.) | Solo paquete. Sus `nativeSetOption`/`nativeGetOption` (graphics `res_option`/`msaa_option`/`rr_option`/`rr_manual_value`) son las claves estándar de RecompFrontend; **pendiente confirmar** que el SSSV upstream usa exactamente esas claves (ver §6). |
| `FrameRates.java` (86 l.) | Solo paquete. 30/60/máx. de pantalla, sin cambios. |
| `ReportText.java` (99 l.) | Solo paquete. **Queda sin uso en v0.1** (solo la usaba el envío por GitHub eliminado); se conserva para un futuro destino de informe. No borrar: es código genérico, no del donante. |

### 2.3 Validación de la ROM

- **Java (MainActivity `importRom` + `isN64Header`):** sin cambios de lógica —
  lee los primeros 4 bytes y acepta solo `0x80371240` (.z64), `0x37804012`
  (.v64) o `0x40123780` (.n64); copia atómica vía `rom.z64.part` + rename;
  borra el `STORED_ROM` anterior para forzar re-verificación. Añadida la
  constante `SSSV_ROM_HASH = 0x912A068AADB0D0C5L` con comentario: **Java no
  calcula ese hash** (no es un SHA estándar, es el hash de librecomp); la
  validación fuerte es **nativa**, en el `supported_games[]` del upstream
  (`src/main/main.cpp:660`), que rechaza al arrancar cualquier ROM con
  cabecera válida pero hash distinto. No usar jamás el hash de Conker.
- **Nativo:** sin código nuevo aquí — el check ya existe en el upstream. El
  agente de build debe verificar que el mensaje de rechazo del launcher sea
  legible en Android (el launcher RmlUi pide el ROM; un ROM incorrecto debe
  rechazarse con mensaje, no con cierre silencioso).

### 2.4 `host/src/android_main.cpp` (copiado, adaptado)

- Tag `SssvRecomp`; `SSSV_LOG_FILE`; `sssv_android_redirect_output()`;
  JNI `Java_com_cristhiantey_sssvrecompiled_NativeBridge_run` → `sssv_main()`.
- **Punto de acoplamiento documentado en el propio archivo:** el upstream
  tiene `int main(int argc, char** argv)` plano (`main.cpp:874`) y NO hace el
  rename; el host SSSV debe hacer `#define main sssv_main` (el donante hacía
  `#define main conker_main` en su `host/src/main.cpp:403`). **Sin ese host,
  este archivo no enlaza** — ver §6. No se inventó el host aquí.
- Crash handler (SIGSEGV/SIGBUS/SIGABRT/SIGILL/SIGFPE + backtrace) y
  redirección stdout/stderr a logcat + log: sin cambios de lógica. El bloque
  `#if defined(__arm__)` (new alineado a 16 bytes, solo 32 bits) se conserva
  tal cual — en arm64 no aplica.
- `NativeBridge`: no existe `NativeBridge.java` en los 10 Java (igual que en
  el donante). El llamador es el mismo que en el donante (SDLActivity /
  harness de pruebas); el agente de build debe confirmarlo — ver §6.

### 2.5 `host/src/android/nfd_android.cpp` (copiado, solo renombres de comentario)

Stub NFD para Android: todos los diálogos devuelven `NFD_CANCEL` («File
dialogs aren't available on Android yet»). Sin cambios funcionales: el
selector de ROM real es el SAF de `MainActivity`; los diálogos NFD dentro del
juego (Load ROM, instalar mods) siguen cancelados hasta que el host los
conecte a SAF — misma limitación que en el donante.

### 2.6 `host/src/android/touch_controls.cpp` (copiado, adaptado)

- `sssv_android_add_options` / `sssv_android_take_gyro` /
  `sssv_android_apply_pending_options` / `sssv_android_attach_touch_controller`;
  JNI `Java_com_cristhiantey_sssvrecompiled_TouchControlsView_*` y
  `..._PauseMenu_nativeSetOption/nativeGetOption` (coinciden con los Java).
- Comentarios actualizados: la referencia al archivo de config del donante y a
  `frontend.cpp`/`look_aim.cpp` queda marcada como pendiente (ver §6).
- Sin cambios de lógica: mando virtual SDL (ejes/botones completos), rumble
  por `TouchControlsView.rumble()`, gyro acumulado, `nativeGetState()` con
  `recompui::is_context_capturing_input()` (oculto mientras un menú tiene el
  input) y `plume::isAndroidDeviceLost()`.

### 2.7 `host/CMakeLists.txt` (reescrito como adaptación Android, ver §5)

No es una copia literal: es el patrón del donante reescrito para el layout
SSSV (`lib/rt64`, `lib/N64ModernRuntime`, `lib/RecompFrontend`,
`SSSVRecompSyms/`, `sssv.us.toml`, `aspMain.toml`, `patches.toml`).
Proyecto `SssvRecomp`, librería `SssvRecomp SHARED` → `libSssvRecomp.so`.

### 2.8 `build/package_apk_sssv_v01.sh` (adaptado de `package_apk_v02.sh`)

- Rutas SSSV (`android-port/`, `work/build/`), salida
  `~/workspace/your_files/SpaceStationSiliconValley-Mali-v0.1.apk`,
  `--version-code 1 --version-name 0.1`.
- build-tools **35.0.0**, platform **android-36**, JDK 17, keystore debug de
  `~/workspace/android-toolchain/` (firma debug, documentado — un futuro APK
  con otra firma pedirá desinstalar).
- Pasos iguales al donante: aapt2 compile → link (`-A staged-assets`) →
  javac (app + SDL2 Java + R.java) → jar + d8 → dex + `.so` STORED →
  zipalign `-f -P 16 4` → apksigner sign → verify + badging.
- Añadidos: pre-chequeos (faltan `.so`, SDL2 Java o `staged-assets` →
  error claro antes de empaquetar) y chequeo final: **0 ROM** en el APK y
  **0 restos Turnip/PanVK/adrenotools/GpuDriver**.
- `SDL2_JAVA` por defecto apunta (solo lectura) al checkout SDL2 del
  donante; se puede sobreescribir con la variable de entorno `SDL2_JAVA`.
- `TMPDIR` en `~/workspace/sssv-recompilado-apk/work/tmp` (nunca `/tmp`,
  tmpfs 512 MB).

### 2.9 `app/build.gradle.kts` (copiado, adaptado, SOLO REFERENCIA)

`namespace`/`applicationId` nuevos, `versionCode = 1`, `versionName = "0.1"`,
salida `SpaceStationSiliconValley-Mali-v${versionName}.apk`, `sourceSets`
apuntando a `tools/SDL2` staged y `staged-assets`. Cabecera: **Gradle NO
funciona aquí** (`other_tcp` = Deny; el wrapper no puede descargar Gradle) —
no ejecutar; el empaquetado real es `build/package_apk_sssv_v01.sh`.

### 2.10 `res/` (copiado tal cual, con una advertencia)

- `layout/activity_main.xml`: título «Space Station Silicon Valley» y
  comentario TODO sobre el logo (ver abajo). Textos de botones sin cambios
  («JUGAR», «Elegir ROM», «Ajustes», «Mods», informe).
- **PENDIENTE ANTES DEL LANZAMIENTO: el arte sigue siendo del donante.**
  `drawable-nodpi/logo.png` y todos los `mipmap-*/ic_launcher*.png` /
  `ic_launcher_foreground.png` son arte de Conker. Hay que sustituirlos por
  arte SSSV (logo, icono, `thumbnail.png` si se usa). No se inventó arte
  aquí. Los XML (`bg_launcher`, `btn_primary`, `btn_secondary`, `panel`,
  `colors.xml`) son genéricos y se reutilizan.

## §3. Marca de agua «Cristhian Tey» (nueva, no existe en el donante)

- **Dónde (código):** `TouchControlsView.java` — constante
  `WATERMARK_TEXT = "Cristhian Tey"`, `Paint watermark` propio (para que su
  tamaño/opacidad no sigan la opacidad de los controles), método
  `drawWatermark(Canvas)`, llamado desde `onDraw()` (línea ~347).
- **Dónde (pantalla):** abajo en el centro (`x = ancho/2`, `y = alto − 16dp`),
  letra de **12sp**, blanca al **~35% de opacidad** (`0x59FFFFFF`), sin
  fondo ni sombra, centrada.
- **Cuándo:** **solo cuando los controles táctiles están ocultos**, es decir,
  mientras un menú tiene el input — launcher RmlUi, pantalla de título,
  menús del juego (`nativeGetState()[0] = 0` → `hidden = true`). En ese
  estado la marca es lo único que dibuja la vista. **Durante el gameplay
  (controles visibles) no se dibuja**, así que nunca tapa el HUD ni el
  gameplay. Esa es la lectura literal del pedido («en menú principal/título,
  sin tapar HUD ni gameplay»).
- **Caveat documentado en el propio método:** si la pantalla de título
  resultara contar como gameplay (controles visibles, `nativeGetState()[0] =
  1`), la marca no aparecería ahí. El fallback es de una línea: mover la
  llamada a `drawWatermark()` detrás del `if (hidden)` de `onDraw()` para
  dibujarla siempre, con la misma posición y opacidad. Decidirlo tras la
  primera prueba en el teléfono (ver qué estado devuelve el título).

## §4. Defaults de GPU / rendimiento (Mali-G68, Edge 40 Neo)

- `GpuInfo.isHighEnd()`: **sin cambios** — Mali-G68 (68) no cumple `>= 600`
  ni `76–99` → `false`.
- `SettingsActivity.writeDefaults()` + `resolutionScale()`: **Equilibrado,
  480p (2x), 60 FPS, sin MSAA** (preset Equilibrado, `res_option=Auto` +
  `msaa_option=None`; `resolutionScale()` devuelve 2 en GPU no potente).
  Fluido = 480p sin MSAA; Calidad = resolución de pantalla + MSAA2X (muy
  exigente, no recomendado en G68).
- `ar_option=Expand`, `hr_option=Clamp16x9`, `wm_option=Windowed`,
  `api_option=Auto`, `hpfb_option=Off`, `ds_option=0`, `developer_mode=false`
  (solo si `ar_option` no existe ya).
- `sssv_2d_sprite_upscaling`: **no tocado** por los defaults — queda el
  default upstream (Upscaled). Es la palanca de rendimiento/2D específica de
  SSSV; si el título/menús van lentos o se ven mal en Mali, probar Original.
- Solo driver Vulkan del sistema: sin Turnip, sin PanVK, sin adrenotools,
  sin descargas de drivers, sin root. El símbolo débil
  `conker_android_open_vulkan` del donante no existe en este árbol (era del
  sistema de drivers eliminado).

## §5. Patrón CMake Android adaptado (resumen)

`host/CMakeLists.txt` — Android-only (falla explícitamente si no es Android;
el escritorio usa el `CMakeLists.txt` raíz del upstream).

| Patrón del donante | Estado en SSSV |
|---|---|
| Librería SHARED (`libSssvRecomp.so`) desde `android_main.cpp` | Igual, renombrada |
| SDL2 desde fuente (`tools/SDL2`, `SDL_SHARED=ON`) | Igual, pero **staged**: el upstream SSSV no vendoriza SDL2; el CMake da `FATAL_ERROR` claro si falta |
| FreeType desde fuente (`tools/freetype`, `FT_DISABLE_*`) para RmlUi | Igual, staged, con `FATAL_ERROR` si falta |
| `nfd` estático (`src/android/nfd_android.cpp`) | Igual |
| 16K page size `-Wl,-z,max-page-size=16384` (arm64-v8a) | Igual |
| `DXC_ARCH` por `CMAKE_HOST_SYSTEM_PROCESSOR` (host, no target) | Igual, verbatim — el detalle que rompía el build del donante al 92% |
| `FILE_TO_C` como script CMake al cross-compilar | Igual |
| `RT64_SDL_WINDOW_VULKAN` solo fuera de Android | Igual (no se define en Android) |
| `RT64_STATIC=ON`, `ZSTD_BUILD_PROGRAMS=OFF`, `ZSTD_BUILD_DICTBUILDER=OFF` | Igual |
| Stamp `RecompiledFuncs/inputs.sha256` | Adaptado: inputs `sssv.us.toml`, `aspMain.toml`, `patches.toml`, `SSSVRecompSyms/sssv.us.syms.toml` (no `conker.toml`/`code_rewrites.txt`/`audio_ucode.toml`) |
| Fuentes del host | **Cambiadas**: `src/main/*.cpp` + `src/game/*.cpp` + `rsp/aspMain.cpp` del upstream (ver §6); **ninguna** de `host/src/*.cpp` del donante |
| `REPO_ROOT` | `../../upstream` por defecto (sobre-escribible por `-DREPO_ROOT=...`); `FATAL_ERROR` si no hay `sssv.us.toml` |
| `add_custom_command` copia de `assets/` | **Eliminado**: en Android los assets van por `-A staged-assets` en el empaquetado y `MainActivity` los copia a `SSSVRecompiled/assets/` |
| `-msse4.1` en x86_64 | Igual (en arm64 no aplica) |
| `-rdynamic` en UNIX | Igual |
| `CONKER_RT64` | `SSSV_RT64` |

**X11 / FreeType en RecompFrontend (pedido explícito):** en el build Linux
del upstream, RecompFrontend/RT64 usan X11 + Xrandr + FreeType del sistema
(`libx11-dev libxrandr-dev libfreetype-dev`). En este CMake Android **no se
enlaza nada de X11**: la rama Android no define `RT64_SDL_WINDOW_VULKAN` ni
`NFD_PORTAL`, y FreeType viene desde fuente (`tools/freetype`) para RmlUi.
**Pendiente de verificar** (submódulos vacíos): si el `CMakeLists.txt` de
RecompFrontend o de RT64 enlaza X11 incondicionalmente en Linux, el agente
de build tendrá que añadir un parche que lo condicione a `NOT ANDROID` (o
confirmar que ya lo hace). No se puede verificar sin inicializar los
submódulos — ver §6.

## §6. Qué quedó pendiente (para el agente de build / coordinador)

Nada de esto se inventó ni se dio por hecho. Cada punto dice qué falta y
dónde se decide.

1. **Submódulos SSSV vacíos.** `lib/rt64/`, `lib/N64ModernRuntime/`,
   `lib/RecompFrontend/`, `SSSVRecompSyms/` siguen vacíos en disco.
   Falta: `git submodule update --init --recursive` (con aprobación) y
   verificar: (a) si el pin RT64 `9166076` trae S2DEX y los fallbacks Mali
   del donante (array 1024, sin descriptor indexing, sin dual-source) o hay
   que portarlos; (b) el delta exacto del fork RT64-S2DEX; (c) las opciones
   gráficas estándar exactas de RecompFrontend y su uso de X11 (§5).
2. **Host SSSV para Android (el hueco grande).** No existe ningún
   `frontend.cpp` / `conker_config.cpp` / `look_aim.cpp` / `audio_output.cpp`
   de SSSV. El agente de build debe escribir el glue Android
   (`sssv_android_frontend.cpp` o equivalente) que: (a) aplique
   `#define main sssv_main` al compilar `src/main/main.cpp` (o renombre
   equivalente); (b) llame a `sssv_android_attach_touch_controller()` cuando
   SDL tenga el joystick listo; (c) llame a
   `sssv_android_apply_pending_options()` desde el hilo principal;
   (d) registre las opciones `android_*` (`sssv_android_add_options`) en la
   pestaña General; (e) decida qué hacer con `sssv_android_redirect_output()`
   (el upstream `main()` no la llama; el donante la llamaba desde su
   `main.cpp:415`). Sin esto, `libSssvRecomp.so` **no enlaza** (símbolos
   `sssv_android_*` sin definir + `sssv_main` sin definir). El CMake y
   `android_main.cpp` lo dejan por escrito con TODOs, no con stubs falsos.
3. **Fix A + Fix C (Mali) sin portar.** Requieren `rt64_framebuffer_renderer.cpp`
   del RT64-S2DEX, que no está en disco. Concepto documentado en
   `REUTILIZACION_CONKER.md` §6.3–6.4 (dummy 4×4 en slot nulo, último slot
   reservado, dedup de índices por textura). Portar a mano cuando el RT64
   esté disponible; no aplicar el parche del donante a ciegas. Puntitos
   verdes/azules (dual-source) y M5 (copias FB↔RDRAM 16/8 bits): sin fix,
   igual que en el donante v0.2.
4. **Controles táctiles que SSSV (quizá) no usa.** El mapa completo del
   donante se copió tal cual (stick, A/B, Z, L/R, C como stick derecho,
   START, menú). Pendiente: contrastar con el mapeo real de SSSV
   (`recompinput` / pestaña Controls): ¿usa SSSV los botones C igual
   (cámara/vistas)? ¿usa Z? ¿usa R para mirar (R-Look)? SSSV **no tiene**
   `look_aim.cpp` ni R-Look upstream, y su pestaña General pone
   `has_gyro_sensitivity = false`, `has_mouse_sensitivity = false`
   (`src/game/config.cpp`). Consecuencia: el gyro para apuntar y los
   sliders de sensibilidad de gyro / «Cámara con R» de `SettingsActivity`
   escriben claves que el juego **puede ignorar** hasta que el host conecte
   `sssv_android_take_gyro()` a algo real. No se quitó ningún botón por
   especulación: quitar botones es una decisión de UX tras probar el juego,
   no de esta adaptación. El editor de layout (✎) permite al usuario mover
   u ocultar botones en la práctica.
5. **Claves de `PauseMenu` / `SettingsActivity`.** `PauseMenu` usa
   `graphics.res_option` / `msaa_option` / `rr_option` / `rr_manual_value`
   y `SettingsActivity` usa `ar_option`, `hr_option`, `wm_option`,
   `api_option`, `hpfb_option`, `ds_option`, `developer_mode`, `main_volume`,
   `android_touch_*`, `android_phone_*`, `gyro_sensitivity`,
   `rumble_strength`, `look_*`. Son las claves estándar de RecompFrontend
   según el donante. Pendiente: confirmar contra el RecompFrontend real
   (submódulo vacío) que SSSV usa exactamente esas claves y esos valores
   enum (`Original`/`Original2x`/`Auto`, `None`/`MSAA2X`, `Original`/
   `Display`/`Manual`). Si alguna difiere, el ajuste se escribe pero el
   juego lo ignora en silencio.
6. **Arte del launcher (logo/icono).** Ver §2.10: `logo.png` e iconos
   `mipmap-*` siguen siendo del donante. Sustituir por arte SSSV antes de
   lanzar. `staged-assets/` (upstream `assets/`: fuentes InterVariable /
   LDF-ComicSans / NotoEmoji, `recomp.rcss`, `launcher_intro.glb`,
   `launcher_music.wav`, `img_space_background.png`) debe copiarlo el
   agente de build desde el upstream — no está en este árbol.
7. **`NativeBridge` sin Java.** Igual que en el donante: la JNI
   `Java_com_cristhiantey_sssvrecompiled_NativeBridge_run` existe en
   `android_main.cpp` pero no hay `NativeBridge.java`. Confirmar quién la
   llama (SDLActivity / harness) antes del build final.
8. **NFD dentro del juego.** Los diálogos NFD (Load ROM, instalar mods)
   devuelven `NFD_CANCEL` en Android. El ROM se elige por SAF en
   `MainActivity` (eso sí funciona); los mods se importan también por SAF
   en `MainActivity`. Si el launcher del juego ofrece «Load ROM» dentro del
   juego, ese botón no hará nada hasta conectarlo a SAF.
9. **Ciclo de vida / superficie Vulkan.** Sin cambios respecto al donante
   (pausa/reanudación, pérdida de superficie al rotar/minimizar). Probar en
   el teléfono; el donante ya lo gestionaba vía SDLActivity + `onDeviceLost`.
10. **S2DEX en Mali-G68.** El riesgo principal del proyecto, sin cambios:
    SSSV usa S2DEX intensivamente (disclaimer, título, cinemáticas, menús,
    HUD). Probar con `SSSV_TRACE_UCODE=1` y pedir el `game.log` tras la
    primera prueba (ver `INFORME_BUILD_v0.1.md` §6).

## §7. Verificación hecha en esta pasada (sin compilar el APK)

- Árbol completo listado (33 archivos, 2,3 MB; 0 ROM).
- XML bien formados (8 archivos, parseados).
- Java: llaves/paréntesis/corchetes equilibrados en los 10 archivos
  (comprobación por strip de strings/comentarios).
- CMake: paréntesis equilibrados; `bash -n` OK en el script de empaquetado.
- Grep de restos del donante: solo menciones documentadas en comentarios
  («Do not replace this with the Conker hash», «they belong to the Conker
  fork», TODO de arte, la ruta de staging SDL2 y los patrones de chequeo
  Turnip/PanVK del script). **0** referencias funcionales a Conker,
  `codepdbh`, email o URLs del fork en el envío de informes, y **0**
  menciones de drivers de GPU en la UI (la frase «32 bits» solo queda en un
  comentario que documenta su eliminación).
- JNI: los 7 símbolos `Java_com_cristhiantey_sssvrecompiled_*` coinciden
  con los métodos `native` declarados en `TouchControlsView` y `PauseMenu`.
- Manifiesto: paquete, label, 2 permisos, Vulkan 1.1 — verificados por grep.
- Versión: `versionCode 1 / versionName 0.1` en `package_apk_sssv_v01.sh`
  y en `app/build.gradle.kts`.
- Donante y upstream **no modificados**: ningún archivo del clon de Conker
  cambió hoy; en el upstream solo figuran con fecha de hoy los hooks de
  ejemplo de `.git/` (del clon original, no tocados por esta pasada). Todo
  el trabajo se hizo sobre copias en `android-port/`.
- **No verificado (no se hizo):** compilación Java/Kotlin ni CMake, ni
  empaquetado del APK — eso lo hace el agente de build con el código
  recompilado (§6.2). No se afirma que el árbol compile tal cual: los
  símbolos `sssv_android_*` / `sssv_main` / `sssv_android_frontend` no
  existen hasta que se escriba el glue del §6.2.

## §8. Para el agente de build (orden sugerido)

1. Inicializar submódulos SSSV (con aprobación) + verificar §6.1/§6.5.
2. Generar `RecompiledFuncs/` + `RecompiledPatches/` en host con el ROM
   USA 1.0 del usuario (`sssv.us.z64`, hash `0x912A068AADB0D0C5`) — nunca
   en el APK.
3. Escribir el glue Android del §6.2 + aplicar `#define main sssv_main`.
4. Stagear `tools/SDL2`, `tools/freetype` (desde el checkout del donante,
   solo lectura) y `staged-assets/` (desde upstream `assets/`).
5. Sustituir el arte del launcher (§2.10).
6. Configurar CMake con NDK r28c, `arm64-v8a`, android-30, `RelWithDebInfo`,
   Unix Makefiles, `-j2`, `TMPDIR` en `work/tmp`; compilar; strip con
   `llvm-strip` a `work/build/apk-libs/arm64-v8a/`.
7. Empaquetar con `build/package_apk_sssv_v01.sh`; verificar badging
   (`com.cristhiantey.sssvrecompiled`, 1/0.1, `arm64-v8a`), `apksigner
   verify`, `zipalign -c -P 16`, 0 ROM, 0 Turnip.
8. Entregar en `~/workspace/your_files/SpaceStationSiliconValley-Mali-v0.1.apk`
   y pedir al usuario: instalación, ROM por SAF, `game.log` con
   `SSSV_TRACE_UCODE=1`, título/menús/cinemáticas/HUD, marca de agua,
   controles táctiles y guardado Eep4k. **No borrar `SSSVRecompiled/`** si
   algo falla.
