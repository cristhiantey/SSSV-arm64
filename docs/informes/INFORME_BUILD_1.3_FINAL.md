# INFORME BUILD 1.3 FINAL — SSSV arm64

**Fecha:** 2026-12-05 · **APK:** `SSSV-arm64-1.3.apk`, versionCode 16 / versionName 1.3
**Ruta:** [SSSV-arm64-1.3.apk](sandbox://workspace/your_files/SSSV-arm64-1.3.apk)
**Tamaño:** 49.178.139 bytes · **SHA-256:** `ac2b55ff527c7e4ee7e354545777a579acc57ad635f5183b927083a9c9e6d251`
**Paquete:** `com.cristhiantey.sssvrecompiled` (mismo que 1.2, misma firma debug
SHA-256 `8594ea8a…77778d4`: **se instala encima de la 1.2 sin perder guardados**)
**Build:** CMake + NDK r28c, JDK 17, SIN Gradle, supervisado. Motor regenerado con
N64Recomp (autorización del usuario 2026-12-05 13:30, cubre este build 1.3).

---

## 1. Causa EU con evidencia

**Veredicto de los diagnósticos (sin game.log del usuario, H1 vs H2 no se puede
distinguir hasta la prueba en teléfono):** el código EU está bien (regeneración
1.2 idéntica, 1931 símbolos `eu_` en el .so, cero colisiones) y el flujo
unificado está bien **si** la ROM Europa del teléfono es exactamente el dump
1.0 verificado.

**H1 (la más probable): la ROM Europa del teléfono no es el dump 1.0 verificado.**
- Dump verificado EU: `SpaceStation_Silicon_Valley__Europe___En_Fr_De_Es_It_Nl_Pt__2_1ftc.z64`,
  8.388.608 B, SHA-1 `23710541bb3394072740b0f0236a7cb1a7d41531`, XXH3-64 `0x9113E8C8669617A4`.
- Dump verificado USA: SHA-1 `e5e09205aa743a9e5043a42df72adc379c746b0b`, XXH3 `0x912A068AADB0D0C5`.
- Java solo validaba tamaño + cabecera + código NSVE/NSVP, **nunca el hash**:
  cualquier dump de otra versión pasaba la cabecera y el nativo lo rechazaba
  con `IncorrectVersion` (error 5), y el camino de ROM-no-válida lo llevaba al
  launcher y al menú **en silencio**.

**H2 (segunda):** ROM EU válida pero el código EU se cuelga o falla en el
teléfono (nunca probado en teléfono). H2c: `init()` escribía `osTvType = 1`
(NTSC) también para PAL (libultra: 0=MPAL, 1=NTSC, 2=PAL) — objetivamente mal,
aunque probablemente no sea la causa.

**Qué hace la 1.3 (todo lo diagnosticable en código, para que la EU arranque
o diga exactamente por qué en pantalla):**

| Fix | Qué cambia |
|---|---|
| **A** | Al importar, Java calcula el **SHA-1** del archivo y solo acepta el dump 1.0 verificado por región; si no coincide, rechaza con Toast explicando que no es el dump verificado. El rechazo nativo registra **XXH3, código y tamaño** en el log y en `logs/last_boot_error.txt` con los hashes esperados. |
| **C** | `osTvType` por región: USA = 1 (NTSC), **EU = 2 (PAL)** (`GameEntry.tv_type`, `supported_games`, `init(tv_type)`). |
| **D** | `wait_for_game_started()` instrumentado con marcas `[SSSV][BOOT]` (ROM cargada + entrypoint + tv_type, `init() OK`, `on_init OK`) para localizar un H2 en el `game.log`. |
| **E** | **Selector de región visible** en el menú cuando existen las dos ROM (botones USA / Europa, estado «ROM lista ✓ (USA y Europa) — activa: Europa»), con `active_region.txt` detrás. |

**Criterio de cierre:** la prueba en teléfono (sección 5). Si la EU no
arranca con la 1.3, el motivo exacto aparece en pantalla / `last_boot_error.txt` /
`game.log` en vez de la vuelta silenciosa al menú.

---

## 2. Pre-carga de shaders con barra REAL

**Artefacto A (rayas 0–2 s en el video del usuario): calentamiento en frío.**
El ubershader (8 pipelines) se creaba asíncrono en `setup()` pero solo se
esperaba en el primer workload; cada descriptor nuevo bloqueaba su draw hasta
2 s en Android; las texturas iban por un solo hilo asíncrono; y **no existía
caché de shaders en disco** (ningún `vkCreatePipelineCache` en plume/RT64).

**Qué hace la 1.3:**
- Enganche tras ROM verificada + `create_render_context`, antes de
  `start_game()` en `update_gfx()`, con la splash puesta.
- **Barra REAL:** «Compilando shaders X/Y…» (determinate) cuando hay censo, o
  «Compilando shaders… (N listos)» (indeterminada) en modo descubrimiento.
  Progreso medido con `shaderCount()` + contador de pipelines uber creados
  (`createdPipelineCount()`); el hilo de warmup solo sondea, nunca une
  (el hilo de workload ya hace `waitForPipelineCreation`).
- **Persistencia:** `VkPipelineCache` del driver en
  `SSSVRecompiled/.rt64/vk-pipeline-cache-<us|eu>-<safe|quality>.bin`
  (validado: versión 1, vendorID, deviceID, tope 64 MB; cualquier fallo →
  comportamiento de la 1.2) + **censo de descriptores** en
  `shader-census-<us|eu>-<safe|quality>.txt` (5 uint32 hex por descriptor,
  cabecera versionada `región modo 1.3.0`).
- **Cancelación y tope:** botón «Cancelar pre-carga» (el juego entra con lo
  compilado) y tope de **30 s por fase**; mientras dura el warmup, el error de
  los 60 s de la splash **no** sale. Ningún fallo de caché impide arrancar.

**¿Real o no? REAL, con números honestos:**
- **Primera ejecución = modo descubrimiento:** no hay censo ni caché todavía
  (no se pudo medir ningún censo sin sesión de teléfono ni ROM en el
  entorno). La barra es indeterminada y solo calienta el ubershader (8
  pipelines); el censo se graba durante el juego.
- **Segunda ejecución = barra determinate real:** el censo del primer nivel
  da el denominador medido (X/Y), sin % inventado.
- **Límite que ningún diseño puede prometer:** el 100% de shaders es
  imposible (`ShaderDescription` combinatorio); niveles y efectos posteriores
  son 0% pre-compilables y las texturas de nivel son 0% pre-cargables sin
  re-ejecutar display lists. La ganancia de la `VkPipelineCache` no es medible
  sin el teléfono.
- Se conservan Fix A (rawTMEM, default ON), Fix B (MISS→blanco) y el modo
  Seguro (Mali) por defecto.

**Artefacto B (franja persistente abajo a la derecha, x≈1725–2400 y≈880–940,
fila del HUD, ~42% píxeles estáticos): NO es calentamiento y la pre-carga NO
la arregla.** Es un tile del HUD (probable rawTMEM que Fix A no limpia, o
tile-copy). **La 1.3 NO lo corrige: lo instrumenta.** Cada tile distinto
rawTMEM/tileCopy se registra una vez por sesión en el `game.log` como
`RT64: tile distinto: <rawTMEM|tileCopy> hash 0x… fmt=… siz=… line=… tmem=0x… WxH tex min..max`.
El tile del HUD es el que se repite en cada workload: con ese log se
identifica y se corrige en la 1.4. **Sin ese log, cualquier «fix» sería
adivinar.**

---

## 3. Por qué los ajustes no se aplicaban y qué se corrigió

| Causa | Por qué | Fix 1.3 |
|---|---|---|
| **R1 (crítica)** | `sssv_android_apply_pending_options()` llamaba `apply_option_value()` también en configs sin confirmación (general, sound); `apply_option_value()` sobrescribía con el valor por defecto (temp_storage vacío) → volumen/opacidad/vibración se revertían solos en la pausa. | **F1:** `apply_option_value` solo si `config.requires_confirmation` (graphics). `set_option_value` ya había escrito en storage. |
| **R2 (crítica)** | El modo Seguro (Mali) anulaba por la fuerza resolución 1x/240p y MSAA en dos capas mientras la UI marcaba «Calidad». | **F2:** presets honestos: en modo Seguro los botones se **desactivan** y la nota dice «resolución fijada a 240p (1x), sin MSAA; cambia el modo de render para usar los presets» (Ajustes y pausa). Sin cambio de código en el capado (ya existía). |
| **R3 (alta)** | El nativo reescribía `general.json` solo con claves de su esquema, borrando `android_show_fps`, `gyro_sensitivity`, etc. (el contador FPS se apagaba solo). | **F3:** `android_show_fps` registrada como **bool oculta nativa**; Ajustes la guarda como booleano JSON (no «On»/«Off»); `GameActivity` y `SettingsActivity` leen booleano o «On» heredado. |
| **R4** | Giro muerto de punta a punta (`sssv_android_take_gyro()` sin consumidor; no existe `look_aim.cpp`). | **F4:** **giro eliminado** en 1.3: sin opción `android_phone_gyro`, sin toggle ni sensibilidad en Ajustes ni en la pausa. Queda vibración + fuerza. `take_gyro()` dormido por si se cablea en el futuro. |
| **R5** | El modo de render solo aplicaba reiniciando `:game`, sin ofrecer reinicio. | **F5:** selector «Modo de render (Vulkan)» **en la pausa** (Calidad/Seguro, con msaa/hpfb coherentes) + diálogo «¿Reiniciar ahora?» → reinicia el juego con la misma partida; si se dice «Luego», queda guardado para la próxima apertura. Toast en Ajustes: «Aplica al volver a abrir el juego». |
| **R6** | FPS clampado por `swapChainRate`; 20 FPS sin limitador (presentaba a ~30). | **F6:** **20 FPS eliminado** (migración automática 20→30 en instalaciones viejas); la pausa solo ofrece tasas **hasta la tasa de pantalla medida** por RT64 (`swapChainRate`, re-detectada cada fotograma — ya existía); sin medida, el máximo del panel. Log del VSync **efectivo** (FIFO/IMMEDIATE) cuando cambia. |
| **R7** | Cambios en Ajustes solo se guardaban en `onPause()` (se perdían si el sistema mataba el launcher); sliders sin valor saltaban al máximo. | **F7:** escritura inmediata al tocar cada opción (`put` con `saveAll`, `onPause` como respaldo); sliders usan el defecto correcto (volumen 100, opacidad 60) en vez del máximo; nota en la pausa: «Los cambios se aplican al momento, salvo el modo de render». |

---

## 4. Qué es la interpolación entregada

**«Suavizado de movimiento — interpolación RT64»**, nombre honesto, sin
prometer flujo óptico ni IA (no existen en el motor):

- RT64 re-renderiza la display list con **transformaciones interpoladas**
  cuando `targetRate > viOriginalRate`: 30 cuadros lógicos del juego →
  50/60 presents. La lógica del juego sigue a su ritmo (30 USA / 25 EU);
  lo que se suaviza es el movimiento en pantalla.
- Cuesta ~2× renders; bajo carga, RT64 **salta cuadros interpolados en
  silencio** (guarda de salto). La 1.3 lo hace visible: el log `[SSSV][FPS]`
  cada 5 s muestra `FPS (target RT64, VI, pantalla, interp sí/no, saltos
  interp N, res, vsync)`, y el contador en pantalla muestra
  «60 FPS · interp» cuando está activa.
- 30 FPS = ritmo original, sin interpolación (lo más ligero).
- 50 FPS = PAL (Europa): interpolación RT64 a 50; en pantallas de 60 Hz va
  más suave con VSync apagado.
- 60 FPS = interpolación RT64 a 60 (recomendado en USA).
- Tasas >60 = Suavizado a lo que la pantalla dé; exigen pantalla 120/144 Hz
  y GPU: si el render no da abasto, RT64 salta cuadros interpolados (tirones).

---

## 5. Prueba en teléfono, paso a paso

**Instalar:** instala el APK encima de la 1.2 (mismo paquete y firma; los
guardados se conservan). No desinstales.

### 5.1 EU: arranque + español + 50 FPS
1. En el menú, si tienes las dos ROM, usa el selector **USA / Europa** y
   elige **Europa** (el estado debe decir «activa: Europa»).
2. Toca JUGAR. Debe aparecer la splash morada con la **barra de pre-carga**
   («Compilando shaders…») y luego entrar al juego.
3. En el juego, comprueba que los **menús están en español** (la EU tiene
   7 idiomas; el idioma se elige en el juego).
4. En la pausa ☰ → «Cuadros por segundo» → **50**. El contador FPS (si está
   activo en Ajustes) debe marcar ~50 y «· interp» cuando la interpolación
   está activa.
5. **Si no entra:** anota lo que pone la pantalla y pasa
   `SSSVRecompiled/logs/game.log` + `logs/last_boot_error.txt` tras 10 s en
   el título. La 1.3 ya no vuelve al menú en silencio: el motivo exacto
   (hash XXH3, código, tamaño) queda en `last_boot_error.txt`.
6. Si la EU no arranca porque la ROM no es el dump verificado: re-importa
   el dump 1.0 Europa (SHA-1 `23710541…`) desde «Cambiar ROM» — la app lo
   valida por hash al importar y lo dice si no coincide.

### 5.2 USA: texturas tras la pre-carga (escena del video)
1. Región USA, JUGAR. **Primera vez:** la barra es indeterminada («N
   listos») y solo calienta el ubershader; juega el primer nivel (bosque
   verde con Eve, la escena del video) y **fíjate en los primeros 2 s**:
   las rayas verticales de la 1.2 deberían ser menores o desaparecer.
2. **Segunda vez (importante):** cierra y vuelve a entrar: ahora la barra
   es **«Compilando shaders X/Y…»** con X/Y reales (censo grabado). Vuelve
   a la misma escena: las rayas de los primeros 2 s deberían haber
   desaparecido casi por completo.
3. **La franja abajo a la derecha (fila del HUD) seguirá ahí** — es el
   Artefacto B, no calentamiento. Si sigue, pasa el `game.log`: las líneas
   `RT64: tile distinto:` identifican el tile culpable para la 1.4.

### 5.3 FPS 30 → 60 y tirones
1. En la pausa, cambia de **30 → 60**: el movimiento debe verse más suave
   (interpolación RT64, «· interp» en el contador).
2. Si hay tirones, es la guarda de salto: el render no da abasto a 2×.
   Vuelve a 30 o a Calidad→Seguro y compara. El `game.log` (`[SSSV][FPS]`
   cada 5 s) dice cuántos cuadros interpolados se saltaron.

### 5.4 Ajustes en la pausa que apliquen
1. En la pausa, baja el **Volumen** a 50% y la **Transparencia** a 30%:
   deben aplicarse al momento y **no revertirse** al cerrar y reabrir la
   pausa (eso era el bug R1).
2. Activa «Mostrar FPS en pantalla» en Ajustes, sal y vuelve a entrar:
   el contador debe seguir activo (eso era el bug R3).
3. En la pausa, cambia el **Modo de render** a Calidad: debe preguntar
   «¿Reiniciar ahora?»; di que sí y el juego reinicia en Calidad.
   En modo Seguro, los presets de calidad deben aparecer **desactivados**
   con la nota de 240p/1x.
4. Comprueba que **ya no existe** ningún ajuste de giro por teléfono
   (eliminado en 1.3).

---

## 6. Verificaciones en disco (2026-12-05)

- aapt2 badging: `com.cristhiantey.sssvrecompiled`, versionCode **16**,
  versionName **1.3**, minSdk 30 / targetSdk 36, solo **arm64-v8a**.
- apksigner: **v3 true**, 1 firmante, certificado SHA-256
  `8594ea8a80230e5d788c49e9872356b68e67e0bfb98bccfc0aff131ea77778d4`
  (**idéntico al de la 1.2** → instala encima).
- zipalign: `Verification succesful`.
- **0 ROM** en el APK (`.z64`/`.n64`/`.v64`), **0 Turnip/PanVK**.
- `.so` (`libSssvRecomp.so`, 19.634.248 B): `sssv.n64.us.1.0`,
  `sssv.n64.eu.1.0`, `func_80125950`, `eu_func_80125950`,
  `sssv_patches_bin`, `1.3.0`, `Modo de render (Vulkan)`, `[SSSV][WARMUP]`
  (6), `shader census`, `ROM rejected`, `android_show_fps`,
  `tile distinto`, `vsync efectivo`, `[SSSV][FPS]`, `last_boot_error`.
- `classes.dex`: «Cristhian Tey», «Modo de render (Vulkan)»,
  «Compilando shaders», «Cancelar pre-carga», «Suavizado de movimiento».
- Layout compilado: `region_row`, `region_us`, `region_eu`, «Región:».

## 7. GitHub

Carpeta `github-1.3/` actualizada (README + PARA_GITHUB, tag **v1.3**,
APK/SHA/tamaño/code 16). **Nada subido a GitHub**: la release la crea el
usuario a mano (la conexión vinculada no puede crear releases ni adjuntar
binarios).

## 8. Límites honestos que quedan

- Sin `game.log` del usuario, H1 vs H2 (EU) no se distingue hasta la prueba.
- Artefacto B (franja HUD) **no** está corregido en 1.3, solo instrumentado.
- Pre-carga: primera ejecución en modo descubrimiento; barra determinate
  real desde la segunda; censo del primer nivel; texturas no pre-cargadas;
  ganancia de `VkPipelineCache` sin medir.
- 50 FPS PAL: la matemática de interpolación es aproximada
  (`FullRate = 60` TODO PAL en `rt64_vi.cpp`).
- Giro por teléfono eliminado en 1.3 (nunca funcionó).

## 9. Incidencias del build (para el registro)

1. Primer build falló: mi edición en `rt64_raster_shader_cache.cpp` dejó un
   `namespace RT64 {` duplicado (sin cerrar) → error de compilación en
   `CompilationThread`. Corregido (cerrar el namespace anónimo + includes
   `<filesystem>`/`<fstream>`) y rebuild OK.
2. Empaquetado falló una vez: faltaba `import android.widget.Toast` en
   `SettingsActivity.java`. Añadido; empaquetado OK.
