# INFORME BUILD 1.1.1 FINAL — SSSV arm64 (USA+EU)

**Fecha:** 2026-12-05 · **APK:** `~/workspace/your_files/SSSV-arm64-1.1.1.apk`
**49.149.467 bytes · SHA-256 `c80b3bb448ceef210ae886c83877debab6c7ab3b2ff52ff9589fc4718f921ccf`**
**versionCode 14 / versionName 1.1.1 · paquete `com.cristhiantey.sssvrecompiled`**
**Misma firma debug que v0.4 y 1.1** (cert. SHA-256 `8594ea8a80230e5d788c49e9872356b68e67e0bfb98bccfc0aff131ea77778d4`):
se instala encima de la 1.1 sin desinstalar y sin perder guardados.

**Árbol:** `~/workspace/sssv-recompilado-apk/` · **Scripts nuevos:**
`work/build_native_1.1.1.sh` (nativo) y `android-port/build/package_apk_sssv_1.1.1.sh`
(empaquetado). **GitHub:** `github-1.1.1/` (tag v1.1.1, lo sube el usuario;
nada subido a GitHub por el agente).

**Estado honesto:** verificado en disco (abajo). **NO probado en teléfono:**
USA, EU, cambio de región, texturas en la escena de la captura 08:13,
controles, ROM corrupta y arranque en frío siguen pendientes del usuario
(checklist en §5). No se afirma render al 100%.

---

## 0. Qué encontró esta build al auditar la 1.1 (importante)

Las citas del encargo (B1–B11) venían con líneas de la auditoría de la
**1.0.1**. Al verificarlas contra el árbol **1.1 real**, varias cosas ya
estaban hechas en la 1.1 (con etiquetas F2/F4/F5/F6/F7/F8/F9/F14 en el
código): `boot_ok.txt` ya solo se escribía con present del juego
(`main.cpp`, `sssv_game_presented`); `message_box` ya era no bloqueante en
Android (`ui_state.cpp:908-...`, escribe en `last_boot_error.txt`); el
fallo de audio ya dejaba su motivo (F9); `endGameProcess()` ya verificaba
2 s (F14); la ROM corrupta ya se retiraba a `.corrupta` (F6); Fix A/B/C ya
existían en código (Fix A re-evaluación para todos los tiles, Fix B slot
en blanco, Fix C log con primer tileCopy); y la guarda del tick VI ya
existía. **Lo que esta 1.1.1 hizo fue cerrar los huecos que quedaban:**
la splash seguía quitándose con cualquier present (B1), el launcher
seguía siendo siempre USA (B2), el `throw` de renderer seguía sin `catch`
(B3), el error seguía a los 25 s (B4), el error obsoleto seguía leyéndose
(B5), se seguía lanzando con `:game` vivo (B6), la guarda no estaba dentro
de `update_vi()` (B7), no había interruptor de Fix A y el log de Fix B
mentía en modo no compacto (B8), la versión seguía bloqueando (B9), y la
limpieza B10 seguía pendiente. Nada de lo ya arreglado en 1.1 se tocó
salvo para completarlo.

---

## 1. Tabla comparativa v0.4 vs 1.1 vs 1.1.1

| Aspecto | v0.4 (code 4, USA) | 1.1 (code 13) | 1.1.1 (code 14) |
|---|---|---|---|
| APK | Un solo APK, solo USA | Un solo APK USA+EU | **Un solo APK USA+EU (conservado)** |
| Entrada al juego | Launcher RmlUi visible; el usuario pulsa Start | Auto-start diferido en `update_gfx()` (mismo orden que el clic Start) | **Igual que 1.1 (conservado)** |
| Splash | No existía (pantalla negra hasta el launcher) | Morada, se quitaba con **cualquier** present; error a los 25 s | **Solo se quita con present DEL JUEGO** (o del launcher si el auto-start se rechazó, B1); **error a los 60 s** (B4) |
| `boot_ok.txt` | No existía | Solo con present del juego (F7) | **Igual (conservado)** |
| Launcher de fallback (modos de juego) | USA (única región) | **Siempre USA** aunque EU estuviera activa (B2) | **Región activa por hash** (B2) |
| Fallo de renderer | N/A (no se daba) | `message_box` + `throw` sin `catch` → SIGABRT (B3) | **`throw` capturado en el hilo del juego; motivo en español en `last_boot_error.txt`, vuelta al menú** (B3) |
| Chequeo de versión | No comprobaba nada | `EXIT_FAILURE` + "Reinstala el APK" (B9) | **Advertencia en log, nunca bloquea** (B9) |
| Error en splash | No existía | Leía `last_boot_error.txt` sin antigüedad; nadie lo borraba al arrancar (B5) | **Se borra al empezar cada arranque; se valida antigüedad** (B5) |
| Reintentar | No existía | Mataba el proceso siempre; contaba como fallo (B4) | **No mata si el arranque sigue avanzando; el reintento manual no cuenta como fallo** (B4) |
| Proceso `:game` anterior | No aplica | Se esperaba 2 s y **se lanzaba igual** si seguía vivo (B6) | **3 s + segundo kill; si sigue vivo NO se lanza** (B6) |
| Guarda VI | Por accidente temporal (ticks dummy previos) | Init dummy + guarda por tick; sin guarda dentro de `update_vi()` (B7) | **Guarda DENTRO de `update_vi()`** (triple defensa, B7) |
| Texturas Mali | Sin fixes | Fix A/B/C en código, sin interruptor; log de Fix B engañoso en no compacto (B8) | **Fix A/B/C conservados + interruptor temporal `sssv_fix_a_rawtmem` (default ON, separado de "Texturas seguras")**; log de Fix B corregido por modo (B8) |
| "Texturas seguras" | No existía | OFF por defecto | **OFF por defecto (conservado)** |
| Marcador `.rom_validated_*` | Sí (genérico) | Sí (por región+versión), se escribía pero **nunca se leía** (B10a) | **Eliminado** (la ROM se re-hashea siempre) (B10a) |
| Rama `NotYet` en `select_rom` | Upstream | Comparaba 19 bytes con nombre de 14: nunca igual (B10b) | **Eliminada** (B10b) |
| ROM corrupta | Se borraba | Se retiraba a `.corrupta`, borrando la `.corrupta` previa (B10c) | **La anterior pasa a `.corrupta.prev`** (B10c) |
| Parche de texturas | No existía | Solo diff sin commitear en el submódulo rt64 | **`work/rt64_sssv_mali_textures_1.1.patch`** (verificado ida y vuelta, B11) |
| Snapshot/baseline | No existía | No existía | **`work/snapshot_1.1.1_MANIFEST.txt`** (5.641 líneas: HEADs + diffs de submódulos + SHA-256 de archivos, B11) |
| Iconos / recursos | v1 | v2 | **v2, byte a byte idénticos a 1.1** (ver §4) |
| Estados en español | No | Splash con `boot_state.txt` | **Igual + estado nuevo `LAUNCHER`** ("Launcher: elige una opción para entrar.") |
| FPS / VSync / contador, deadzone 5%, multitouch, watermark "Cristhian Tey", defaults Mali v0.4 (240p/1x, MSAA None, dual-source OFF) | Sí (v0.4) | Sí | **Sin cambios (conservado)** |
| Detección de región | N/A (USA) | Byte 0x3E + NSVE/NSVP + hash XXH3 (nunca por nombre interno) | **Sin cambios (conservado)** |
| Símbolos USA en el `.so` | 12.879 (base) | 14.829 (superconjunto estricto, 0 perdidos) | **0 perdidos vs v0.4 y vs 1.1 salvo 2 intencionales** (ver §4) |

**Qué se revirtió (vuelta a v0.4):** nada de funcionalidad; solo se
revirtió el *comportamiento* de la 1.1 donde la 1.1 era peor que v0.4:
la splash que se quitaba con un present falso (v0.4 no tenía splash, pero
tampoco dejaba pantalla negra sin error: el launcher estaba visible),
el chequeo de versión que bloqueaba donde v0.4 no comprobaba nada, y el
lanzamiento con el proceso anterior vivo. **Qué se conservó de la 1.1:**
todo lo demás (unificación, auto-start diferido, estados, Fix A/B/C,
contador anti-bucle, canal de error, `.corrupta`).

---

## 2. Correcciones punto por punto (1–11)

### B1 — Splash se quita con cualquier present → solo con present del juego
**Causa:** `GameActivity.java:251` (1.1) sondeaba `nativeHasPresented()`
(`main.cpp:303-312`, `sssv_has_presented` con cualquier cambio del
`presentProfiler`): el workload dummy del VI y el launcher también
presentan. Un cuelgue tras ese primer present dejaba pantalla negra sin
error (la splash ya no existía y `boot_ok.txt` — ya corregido en 1.1 —
no se escribía, pero el usuario no veía nada).
**Fix:** nuevo predicado nativo `sssv_android_should_hide_splash()`
(`upstream/src/main/main.cpp:153-158`): `game_presented || (has_presented
&& auto_start_declined)`. `sssv_auto_start_declined` se fija en las dos
ramas de rechazo del auto-start diferido (`main.cpp`, modos de juego y
ROM no válida) y escribe estado `LAUNCHER`. JNI
`nativeShouldHideSplash` (`touch_controls.cpp:222,240-242`,
`sssv_android_frontend.h:95`); la splash lo sondea
(`GameActivity.java:284`). `nativeHasPresented()` se conserva solo para
diagnóstico. **Excepción deliberada:** si el auto-start se rechazó, el
destino legítimo es el launcher y la splash se quita para mostrarlo
usable; en cualquier otro caso, un present dummy no la quita.

### B2 — Launcher de fallback siempre USA → región activa
**Causa:** `on_launcher_init` (`main.cpp:1272-1278` en 1.1) usaba
`supported_games[0]` (USA) para `init_game_options_menu`, mientras el
auto-start diferido ya usaba `sssv_android_active_game_id()`
(`main.cpp:249-260`). Con EU activa y auto-start no disparado (modo de
juego), pulsar Start arrancaba USA.
**Fix:** `main.cpp:1318-1345`: en Android se busca la entrada cuyo
`game_id` sea el activo; si no está (no debería pasar), se cae a
`supported_games[0]`. En no-Android, `[0]` como antes.

### B3 — Fallo de renderer mata el proceso → capturado, vuelta al menú
**Causa:** `init_events()` (`events.cpp:609-637` en 1.1) hacía
`message_box` + `throw std::runtime_error` sin `catch` en el hilo del
juego (`preinit()` desde `recomp::start()`, hoy en `recomp.cpp:967`) →
`std::terminate` → SIGABRT. La 1.1 ya había hecho `message_box` no
bloqueante en Android (escribe el motivo en español en
`last_boot_error.txt`), pero el `throw` seguía matando el proceso.
**Fix:** `try/catch` alrededor de `preinit()` en la lambda del hilo del
juego (`recomp.cpp:967-981`, `catch (const std::exception&)` y
`catch (...)`, con línea `[SSSV][BOOT] renderer no inició: ...` en el
log). El hilo termina; el bucle principal sigue; la splash muestra el
motivo a los 60 s y el usuario vuelve al menú. Además,
`join_event_threads()` (`events.cpp:670-...`) solo hace `join()` de hilos
lanzados (`joinable()`): sin `init_events` no hay hilo VI que unir y un
`join()` de un hilo no lanzado lanzaría `std::system_error` en el
apagado. El `throw` en `init_events()` se conserva (PC sin cambios).
**Límite (documentado, no forzado):** solo cubre el `throw` de
`init_events`/`preinit`. Un `throw` en otro hilo sin `catch` (p. ej.
`init_hook` por fuente ausente en el hilo Gfx) seguiría siendo
`std::terminate`; no se tocó porque cambiar el ciclo de vida del hilo
Gfx es más invasivo que el fallo que cubre.

### B4 — Reintentar a los 25 s aborta arranques lentos válidos → 60 s, sin matar si avanza, sin contar el manual
**Causa:** `GameActivity.java:269-270,359-386` (1.1): error a los 25 s;
no hay caché de shaders persistente en disco (`main.cpp:1486`, RT64
construye la caché en cada arranque en frío) y el primer arranque en
frío es el más lento y no está medido. "Reintentar" mataba el proceso
siempre y el intento contaba para el contador de 2 fallos
(`MainActivity.java:276-352`).
**Fix:** timeout de error **60 s** (`GameActivity.java:306`, aviso
"Sigue cargando…" sigue a los 15 s); `onSplashRetry()`
(`GameActivity.java`): si `boot_state.txt` cambió desde que se mostró
el error (o hace <10 s), NO reinicia: Toast "El juego sigue cargando,
espera un poco más.", se quita el botón y se abre una ventana nueva de
60 s; si el arranque está parado, marca `manual_retry_pending` en
`SharedPreferences "sssv_boot"` y reinicia. `MainActivity.startGame()`
consume la marca en `last_start_manual_retry` y
`noteLastStartOutcome()` no suma ese intento al contador (si el
reintento tiene éxito, `boot_ok.txt` resetea el contador a 0 como
siempre).

### B5 — Error obsoleto en la splash → limpieza al arrancar + antigüedad
**Causa:** `readBootError()` (`GameActivity.java:386-398` en 1.1) no
comprobaba antigüedad y nada borraba `last_boot_error.txt` al iniciar.
**Fix:** `GameActivity.onCreate()` borra `last_boot_error.txt`,
`boot_state.txt` y `boot_ok.txt` al empezar cada arranque (el nativo
los vuelve a escribir si hace falta); `readBootError()` solo acepta el
archivo si `lastModified() >= splashStartedWallMs` (inicio de este
arranque), igual que `MainActivity.readBootError(sinceMs)` (`:302-318`).

### B6 — `endGameProcess()` lanzaba igual si `:game` seguía vivo → no lanza
**Causa:** `MainActivity.java:1002-1005` (1.1): 2 s de espera y "se lanza
igual" si seguía vivo (la 1.1 ya verificaba, F14, pero no bloqueaba).
**Fix:** plazo **3 s** en el hilo UI (por debajo del ANR de ~5 s), con
un segundo `killProcess` a los 1,5 s; `endGameProcess()` devuelve
`boolean` y `startGame()` **no lanza** si sigue vivo (Toast "El juego
anterior no se cerró. Vuelve a tocar JUGAR."). Además `startGame()`
mata el proceso anterior **antes** de anotar el intento, para no dejar
un intento fantasma que contar. **Límite:** `getRunningAppProcesses()`
puede no ver el proceso `:game` en Android modernos; si no lo ve, no
hay nada que esperar y se lanza (sin otra vía de confirmación sin
root). `restoreIfAsked()` (F15) no se tocó.

### B7 — `update_vi()` sin guarda interna → guarda dentro
**Causa:** `events.cpp:72-76` (1.1) desreferenciaba `next_mode` sin
comprobar; la invariante vivía solo en el llamante (`:239-241`, guarda
por tick) y en la inicialización de `init_events()`.
**Fix:** `dummy_mode` (con sus macros `VI_CTRL_*`) se movió de `:427` a
antes del `events_context` (`events.cpp:77`, la guarda dentro de
`update_vi()` en `:124`) y `update_vi()` repone
el dummy si `mode == nullptr` (modo + control + framebuffer
`0x80700000`) antes de leerlo. Tercera defensa; las otras dos se
conservan.

### B8 — Fix A con interruptor temporal (default ON) + log de Fix B corregido
**Causa:** Fix A (`rt64_state.cpp:898-916` en 1.1) es correcto en
dirección pero confía en el seguimiento de texcoord que upstream no
garantizaba (FIXME), y el suelo genuinamente grande queda fuera de su
alcance; no había forma de hacer A/B en el teléfono. El log de Fix B
(`rt64_framebuffer_renderer.cpp:324-351`) decía "drawing blank instead
of cache index 0" también en modo NO compacto, donde sigue muestreando
el índice 0.
**Fix:**
- Nueva opción `sssv_fix_a_rawtmem` ("Reevaluar texturas (Fix A)",
  **default ON**) en la pestaña de gráficos, junto a "Texturas seguras"
  (`upstream/src/game/config.cpp`, getter
  `get_fix_a_rawtmem_enabled()` en `upstream/include/sssv_config.h:70`,
  default ON también si la opción aún no existe). Se publica a RT64 por
  entorno `SSSV_FIX_A_RAWTEM` desde `main.cpp` (en
  `create_render_context` y en vivo en `apply_mali_render_options()`,
  con log `[SSSV][MALI] fix A rawTMEM ACTIVADO/DESACTIVADO` al cambiar).
  Con OFF, `rt64_state.cpp` vuelve al guarda upstream
  (`bigTextureCheck`); con ON (o sin variable, en PC) se re-evalúa para
  todos los tiles con rango finito. **NO atado a `sssv_safe_textures`**
  (OFF por defecto; sus palancas no tocan rawTMEM).
- Fix B se conserva siempre activo; su log ahora distingue: modo
  compacto → "drawing blank dummy slot instead of cache index 0
  (compact mode)"; modo no compacto → "sampling cache index 0
  (non-compact mode: no blank slot)".
- Fix C (log `RT64: tiles:`) se conserva tal cual (1.1 ya contaba solo
  tiles válidos y detallaba el primer tileCopy).
- "Texturas seguras" sigue **OFF por defecto**.

### B9 — Chequeo de versión no bloqueante
**Causa:** la 1.1 añadió `set_app_version` + error "Error interno de
versión de la app. Reinstala el APK." con `EXIT_FAILURE` donde v0.4 no
comprobaba nada (auditoría binaria B5).
**Fix:** `main.cpp`: si `Version::from_string(version_string)` falla,
solo se escribe `[SSSV][BOOT] AVISO: version_string inválida ...: se
sigue sin comprobar la versión.` y el arranque sigue. `version_string`
es una constante de compilación (`"1.1.1"`), así que no debería disparar
nunca.

### B10 — Limpieza (C)
- **(a)** Marcador `.rom_validated_*`: se escribía en
  `frontend.cpp:269,281,332` (1.1) pero **nunca se leía**; la ROM se
  re-hashea siempre en `start()`/`load_stored_rom()`. **Eliminadas**
  las 3 escrituras, las funciones `rom_validated_marker_path`,
  `stored_rom_fingerprint`, `write_rom_validated_marker`,
  `sssv_android_set_app_version` y su llamada en `main.cpp`.
  (Consecuencia en símbolos: `sssv_android_set_app_version` desaparece
  del `.so`, intencional; ver §4.)
- **(b)** Rama muerta `NotYet` en `select_rom` (`recomp.cpp:417-418`):
  comparaba 19 bytes con un nombre interno de 14 (`"SILICON VALLEY"` /
  `"Silicon Valley"`), así que nunca podía ser igual (`string_view`
  exige el mismo tamaño). **Eliminada** (nombre distinto = otro juego
  → `IncorrectRom`). El valor del enum `NotYet` y su texto en el
  frontend se conservan (inocuos, ya inalcanzables).
- **(c)** Renombrar a `.corrupta` borraba la `.corrupta` previa
  (`recomp.cpp:208-209,250-251`). **Nueva ayuda `retire_corrupt_rom()`**
  (`recomp.cpp:201-220`): la `.corrupta` anterior pasa a
  `.corrupta.prev` (se conservan las dos últimas); usada en
  `check_stored_rom()` y `load_stored_rom()`.

### B11 — Reproducibilidad
- **Parche:** `work/rt64_sssv_mali_textures_1.1.patch` (352 líneas, 11
  hunks) con Fix A/B/C + interruptor Fix A, generado por
  `work/make_rt64_textures_patch_1.1.1.py` (upstream por diff mínimo
  construido a mano — `git diff` en upstream sale en hunks gigantes
  porque HEAD no tiene nuestros cambios — y rt64 por `git diff`
  filtrado por marcador). **Verificado:** aplicado en reverso y hacia
  adelante sobre copias de los 5 ficheros con `patch -p1`: quita solo
  Fix A/B/C + interruptor y restaura los ficheros **byte a byte**
  (SHA-256 iguales). Rutas relativas a `upstream/`; aplicar con
  `cd upstream && patch -p1 < ../work/rt64_sssv_mali_textures_1.1.patch`.
  Prerrequisito documentado en la cabecera: Fix B usa
  `compactIndex()/compactTextures/compactTextureLimit` del camino
  compacto Mali (otros hunks del diff sin commitear de rt64); el parche
  se aplica sobre el árbol con el resto de cambios Mali, no sobre
  upstream limpio.
- **Snapshot:** `work/snapshot_1.1.1_MANIFEST.txt` (5.641 líneas:
  HEAD + `status` + `diff --stat` de `upstream`, `lib/rt64`,
  `lib/N64ModernRuntime`, `lib/RecompFrontend`, y SHA-256 de todos los
  archivos propios; excluye `work/build/`, `work/tmp/`,
  `work/rea-eu-100/`, `.git` y `upstream/lib/` — de los submódulos solo
  su HEAD + diff). Generador: `work/make_snapshot_1.1.1.sh`.
- **Estado commiteable:** el árbol superior **no es un repo git** (como
  en 1.1) y los submódulos tienen sus cambios sin commitear (upstream
  HEAD `a4dbfe40…`, rt64 HEAD `9166076c…`); no se creó ningún repo ni se
  subió nada. El parche + el manifiesto son el baseline reproducible
  para la próxima comparación. Nota: en el árbol hay un `sssv.us.z64`
  sin trackear (`?? sssv.us.z64` en `upstream/`): es previo a esta
  build, no se toca y **nunca** va al APK (verificado 0 ROM) ni a
  GitHub.

---

## 3. Build

Toolchain `~/workspace/android-toolchain/` (NDK r28c, JDK 17), **sin
Gradle, supervisado**:
- Nativo: `work/build_native_1.1.1.sh all` (CMake, `-j2`,
  `TMPDIR=work/tmp`). Configure OK. El build se interrumpió una vez por
  un reinicio del runtime al 92% (sin dañar nada: el directorio
  `host-android-1.1.1` quedó intacto); se reanudó con
  `build_native_1.1.1.sh build` (incremental, CMake) y terminó OK a las
  16:01. **0 errores.** Warnings: solo preexistentes de upstream
  (`sse2neon.h #warning`, `-Wswitch` en RmlUi, `shift-op-parentheses`
  en `rsp_vu_impl.hpp`); ninguno en los ficheros tocados por esta build.
  Salida: `work/build/apk-libs-1.1.1/arm64-v8a/` —
  `libSssvRecomp.so` 19.607.720 bytes (stripped), `libSDL2.so`
  1.408.760 bytes.
- Empaquetado: `android-port/build/package_apk_sssv_1.1.1.sh`
  (aapt2 + javac + d8 + zipalign + apksigner): `PACKAGE_OK`.

---

## 4. Verificación en disco (2026-12-05)

| Comprobación | Resultado |
|---|---|
| APK | `~/workspace/your_files/SSSV-arm64-1.1.1.apk`, **49.149.467 bytes**, SHA-256 `c80b3bb448ceef210ae886c83877debab6c7ab3b2ff52ff9589fc4718f921ccf` |
| aapt2 badging | package `com.cristhiantey.sssvrecompiled`, **versionCode 14 / versionName 1.1.1**, label `SSSV arm64`, minSdk 30 / targetSdk 36, **native-code arm64-v8a** (único) |
| Firma | apksigner **v3 true**, 1 firmante, cert. SHA-256 `8594ea8a…77778d4` (**el mismo que v0.4 y 1.1** → instala encima) |
| zipalign | `zipalign -c -P 16 4` OK |
| ROM / Turnip | **0 ROM** (`.z64/.n64/.v64`) en el APK, **0 restos Turnip/PanVK** |
| `.so` | `libSssvRecomp.so` 19.607.720 B, SHA-256 `b9c1c2fabbbf30900a0830a433d4a211b6cb013702d04666a39f16f7497e896d`; `libSDL2.so` 1.408.760 B, SHA-256 `4a092cc30695fd0cdc0e9a7f1992fe24e002d01562784b9fca736ae2bb44ac2e` |
| Símbolos vs v0.4 | **0 perdidos** (comparación `nm -D` del `.so` extraído de cada APK) |
| Símbolos vs 1.1 | **−2**: `sssv_android_set_app_version` (eliminado a propósito, B10a) y una instanciación STL `basic_string<char16_t>::append` que desapareció con el código del marcador (sin uso propio). **+4**: `nativeShouldHideSplash` (JNI), `retire_corrupt_rom`, `sssv_android_should_hide_splash`, `sssv::get_fix_a_rawtmem_enabled`. `eu_` 1.931; `func_80125950` (USA) y `eu_func_80125950` (EU) presentes |
| game_id en `.so` | `sssv.n64.us.1.0` y `sssv.n64.eu.1.0` presentes |
| Cadenas nuevas en `.so` | `SSSV_FIX_A_RAWTEM`, `sssv_fix_a_rawtmem`, `Reevaluar texturas (Fix A)`, `[SSSV][MALI] fix A rawTMEM`, `[SSSV][BOOT] renderer no inició`, `LAUNCHER`, `.corrupta.prev`, log Fix B por modo ("drawing blank dummy slot… (compact mode)" / "sampling cache index 0 (non-compact mode…)"). **0** menciones de `rom_validated`; sin "Error interno de versión" |
| Cadenas nuevas en dex | `nativeShouldHideSplash`, `manual_retry_pending`, "El juego sigue cargando, espera un poco más.", "sigue vivo tras 3 s (NO se lanza)", `LAUNCHER`, marca "Cristhian Tey" |
| Recursos | **Lista de ficheros idéntica a 1.1**; iconos v2 (`ic_launcher.png` en todos los dpi, `logo.png`, `ic_sssv_*.xml`, `activity_main.xml`, `resources.arsc`) **byte a byte idénticos** a 1.1; solo `AndroidManifest.xml` difiere (versión) |
| Parche | `work/rt64_sssv_mali_textures_1.1.patch` verificado ida y vuelta (byte a byte, §2 B11) |

---

## 5. Prueba en teléfono (paso a paso, pendiente del usuario)

Teléfono: Motorola Edge 40 Neo. Instalar el APK encima de la 1.1 (sin
desinstalar: los guardados se conservan). Antes de cada prueba, pasar
`SSSVRecompiled/logs/game.log` y, si hay error,
`SSSVRecompiled/logs/last_boot_error.txt`. **No borrar la ROM del
teléfono antes de probar.**

1. **USA, arranque normal.** Con la ROM USA guardada: abrir la app →
   entra directo al juego sin launcher. Splash morada con estados en
   español (ROM encontrada: USA → ROM verificada ✓ → Motor
   inicializando… → Juego cargando…). Log: `[SSSV][BOOT] main()` →
   `ROM validada` → `recomp::start()` → `create_render_context` →
   `auto-start: launcher saltado` → `first present del juego`. Sin
   SIGSEGV en "VI Thread". La splash NO debe quitarse antes de que el
   juego presente (si tarda, que se vea "Sigue cargando…" a los 15 s).
2. **Arranque en frío lento.** Cerrar la app del todo (Recientes) y
   abrirla: el primer arranque tarda más (caché de shaders en frío).
   Debe entrar sin error a los 60 s; si llega a los 60 s sin presentar,
   la vista de error muestra el motivo real (no el genérico). Anotar
   cuántos segundos tarda en frío (dato que falta para la 1.2).
3. **EU.** En el menú, Elegir ROM → ROM Europa → entra directo, menús
   en español, 50 FPS. Log: `ROM_VERIFICADA EU`, `auto-start: launcher
   saltado`. Confirmar que el juego es EU (idioma, 50 Hz) y no USA.
4. **Cambio de región sin reinstalar.** Con EU jugada, salir al menú,
   Elegir ROM → ROM USA → entra directo en USA; y vuelta a EU. Los
   guardados no deben chocar (nombres distintos por `game_id`).
5. **Texturas, escena de la captura 08:13 (cascada, Eve, HUD).** Misma
   zona en todas las pasadas, una variable cada vez, captura en cada
   paso + `game.log` completo:
   - 5a. **Fix A ON (como viene) + "Texturas seguras" OFF:** ¿suelo,
     HUD y sprites se ven bien? Buscar en el log `RT64: tiles:` (debe
     haber `rawTMEM` solo en tiles grandes) y `RT64: texture cache
     MISS` (si aparece, anotar).
   - 5b. **Fix A OFF** (Ajustes del launcher → Gráficos → "Reevaluar
     texturas (Fix A)" OFF, en vivo, sin reiniciar; log:
     `[SSSV][MALI] fix A rawTMEM DESACTIVADO`): misma escena. Si las
     rayas vuelven con OFF y se van con ON, el Fix A es el que las
     cura; si siguen igual con ON, el suelo grande sigue rawTMEM
     (trabajo de la 1.2, no un fallo de esta build).
   - 5c. **"Texturas seguras" ON** (con Fix A ON): ¿qué cambia por
     superficie (suelo / HUD / sprites, por separado)? Log:
     `[SSSV][MALI] texturas seguras ACTIVADAS`.
6. **Controles.** Stick, A, B, C, Z, L, R, START, pausa ☰; multitouch;
   editor de layout (lápiz); deadzone 5%; FPS 20/30/50/60 + VSync +
   contador en pantalla.
7. **ROM corrupta.** (Con copia de seguridad de la ROM buena fuera del
   teléfono.) Sustituir el guardado por una ROM dañada (mismo nombre,
   hash distinto) → el juego no arranca; el menú muestra el motivo en
   español; el archivo queda como `sssv.n64.us.1.0.z64.corrupta` (y si
   ya había una `.corrupta`, esa pasa a `.corrupta.prev` — no se
   pierde); `last_boot_error.txt` con el motivo. Después, re-elegir la
   ROM buena y entrar.
8. **ROM de otro juego / EU en modo USA.** Elegirla en el selector: el
   menú rechaza con el motivo exacto (otro juego / otra versión),
   nunca splash infinita ni cierre sin mensaje.
9. **Dos fallos seguidos.** Forzar dos arranques fallidos seguidos (p.
   ej. ROM corrupta dos veces): el menú dice "no se reintentará solo";
   JUGAR manual sigue disponible. Al re-elegir la ROM buena, el
   contador vuelve a cero. **Reintento manual:** en la vista de error
   de los 60 s, tocar "Reintentar": si el arranque sigue avanzando
   (el estado cambia), NO reinicia y avisa "El juego sigue cargando";
   si está parado, reintenta y ese intento NO suma al contador de 2.
10. **Modo de juego (launcher).** Con un mod `.nrm` que defina un modo
    de juego: no entra directo; aparece el launcher con el estado
    "Launcher: elige una opción para entrar." y el botón Start entra
    al juego **de la región activa** (con EU activa, no debe arrancar
    USA). Quitar el mod y volver a entrar directo.

**Criterio de éxito de la 1.1.1:** 1–4 y 7–10 sin regresiones frente a
la 1.1; en 5, los sprites pequeños y el HUD se ven bien con Fix A ON y
el log muestra `rawTMEM` solo en tiles grandes. El suelo grande puede
seguir rayado: eso sería trabajo de la 1.2, no un fallo de esta build.

---

## 6. Límites que quedan (no forzados)

- **B3 parcial:** solo cubre el `throw` de `init_events`/`preinit`. Un
  `throw` en otro hilo sin `catch` (p. ej. `init_hook` por fuente
  ausente en el hilo Gfx) seguiría siendo `std::terminate`.
- **B6 parcial:** espera máxima 3 s en el hilo UI (bajo el ANR); si el
  sistema tarda más, no se lanza y el usuario reintenta con JUGAR.
  `getRunningAppProcesses()` puede no ver `:game` en Android modernos:
  en ese caso no se puede confirmar la muerte y se lanza.
- **B4 sin medir:** el tiempo real de arranque en frío (compilación de
  shaders) sigue sin medirse; el umbral de 60 s es prudente, no medido.
- **Fix A sin probar en teléfono:** el suelo genuinamente grande sigue
  rawTMEM por diseño; si sigue rayado con Fix A ON, el fix es el de la
  1.2 (decodificar la ventana muestreada), no esta build.
- **Sin probar en teléfono:** todo el §5. Render al 100% SIN confirmar.
- **F15 sin tocar:** `restoreIfAsked()` sigue sondeando procesos con
  `getRunningAppProcesses()`; **F10 sin tocar:** `importRom()` sigue
  validando solo la cabecera de 4 bytes en Java (el nativo rechaza
  después con el motivo exacto); **F11 sin tocar salvo el estado
  LAUNCHER:** el launcher por modos ahora explica por qué está ahí.
- **No se subió nada a GitHub.** `github-1.1.1/` (tag v1.1.1) lo sube el
  usuario a mano con su cuenta (la conexión vinculada no puede crear
  releases ni adjuntar binarios).

## 7. Archivos entregados

- APK: `~/workspace/your_files/SSSV-arm64-1.1.1.apk`
- Este informe: `~/workspace/sssv-recompilado-apk/INFORME_BUILD_1.1.1_FINAL.md`
- Parche de texturas: `~/workspace/sssv-recompilado-apk/work/rt64_sssv_mali_textures_1.1.patch`
  (generador: `work/make_rt64_textures_patch_1.1.1.py`)
- Snapshot: `~/workspace/sssv-recompilado-apk/work/snapshot_1.1.1_MANIFEST.txt`
  (generador: `work/make_snapshot_1.1.1.sh`)
- Scripts: `~/workspace/sssv-recompilado-apk/work/build_native_1.1.1.sh`,
  `~/workspace/sssv-recompilado-apk/android-port/build/package_apk_sssv_1.1.1.sh`
- GitHub (sin subir): `~/workspace/sssv-recompilado-apk/github-1.1.1/`
- Logs de build: `~/workspace/sssv-recompilado-apk/work/logs/cmake_configure_usa_1_1_1.log`,
  `work/logs/cmake_build_usa_1_1_1.log`
