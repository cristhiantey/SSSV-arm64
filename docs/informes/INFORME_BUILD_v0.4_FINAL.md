# INFORME BUILD v0.4 FINAL — Space Station Silicon Valley: Recompiled (Android, Mali)

**Fecha:** 2026-12-05 (São Paulo) · **APK:** `SpaceStationSiliconValley-Mali-v0.4.apk`
**Paquete:** `com.cristhiantey.sssvrecompiled` · **versionCode 4 / versionName 0.4** · **Teléfono objetivo:** Motorola Edge 40 Neo (Dimensity 7030, Mali-G68 MC4, Vulkan del sistema, sin Turnip, sin root)
**ROM del usuario:** USA 1.0 (SHA-1 `e5e09205aa743a9e5043a42df72adc379c746b0b`) — **no va dentro del APK**.

---

## 1. Resultado

| Comprobación | Resultado |
|---|---|
| Archivo | `~/workspace/your_files/SpaceStationSiliconValley-Mali-v0.4.apk` |
| Tamaño | **45.810.183 bytes** (v0.3: 45.810.183 — mismo tamaño por coincidencia, el contenido cambió) |
| SHA-256 | `62ae3273cdf6284d4025ac2971b00ae0738edc55e55e3bcd4f9e2cf86c3da911` |
| `aapt2 dump badging` | `package: name='com.cristhiantey.sssvrecompiled' versionCode='4' versionName='0.4'` · `minSdkVersion:'30'` · `targetSdkVersion:'36'` · `native-code: 'arm64-v8a'` · launchable `com.cristhiantey.sssvrecompiled.MainActivity` |
| `apksigner verify --verbose` | **Verified using v3 scheme: true**, 1 signer (debug) |
| `zipalign -c -P 16 4` | **OK** |
| Librerías | Solo `lib/arm64-v8a/libSssvRecomp.so` (15.877.192 bytes stripped; v0.3: 15.877.208) + `libSDL2.so` (sin cambios). Nada de armeabi/x86. |
| ROM dentro del APK | **0** (sin `.z64`/`.n64`/`.v64`) |
| Turnip / PanVK | **0 restos** |
| Marca de agua | `"Cristhian Tey"` presente en `classes.dex` |
| Manifiesto | Las 3 actividades con `screenOrientation=6` (`SENSOR_LANDSCAPE`) |
| Controles táctiles | Verificados en código y mejorados (sección 2) |

---

## 2. Qué cambió vs v0.3 (lista exacta)

### 2.1 El ZIP subido (Europa) — verificado, NO es un juego compilable

El usuario subió `SSSV_Europa_-_C_digo_fuente_reconstruido_0_jdi3.zip` pidiendo un APK que «funcione perfectamente en Android».

- **Verificación:** SHA-256 `afb61c89fb7a90d4c28db1cb3958b0bfbfb97b96f503b5878223392db361f1a9`, 4.311 entradas — **idéntico** al trabajo REA EU 100 ya entregado (`~/workspace/your_files/SSSV-Europa-Codigo-Fuente-Reconstruido.zip`, `work/rea-eu-100/`).
- **Contenido:** 2.103 funciones en C reconstruido, 705 limpias (33,5%) + 1.398 pseudocódigo crudo (66,5%), **0% matching, 0 datasyms EU**, syms parcial que fallaba en N64Recomp en `func_801282C4`.
- **Consecuencia honesta:** ese código **no se puede convertir directamente en un APK funcional**. El port EU completo es trabajo de semanas/meses (syms EU completo + ~11.010 datasyms + hooks + PAL 50 Hz + 7 idiomas). Por eso la v0.4 se construye sobre la v0.3 USA, el único port funcional. El avance EU de este ciclo está en la sección 6 y en `work/rea-eu-100/INFORME_AVANCE_EU_N64RECOMP.md`.

### 2.2 Auditoría de controles táctiles (todo verificado en código)

Archivos auditados: `android-port/app/src/main/java/com/cristhiantey/sssvrecompiled/TouchControlsView.java`, `GameActivity.java`, `android-port/host/src/android/touch_controls.cpp`, `android-port/host/src/sssv_android_frontend.cpp`.

Lo que **ya funcionaba** en v0.3 (no se tocó):

- Overlay completo: stick analógico, Z, L, R, A, B, 4×C como stick derecho, START, ☰ menú.
- **Multitouch:** mapa por `pointerId` — stick + A + B + C a la vez (5+ punteros) sin que un dedo robe el botón de otro.
- **Stick:** deadzone 5% por defecto (`joystick_deadzone`, upstream).
- **Editor de layout:** lápiz ✎, arrastrar para mover, −/+ para redimensionar, reset; se guarda en `touch_layout.json`.
- **Opacidad:** 60% por defecto. **Haptics:** activados. **Rumble:** cableado vía joystick virtual SDL.
- **Giroscopio:** cableado Java→nativo, **pero sin consumidor dentro del juego** (no hay `look_aim.cpp` en el upstream de SSSV): el giroscopio **no hace nada en el juego**. No se afirma lo contrario.
- **Visibilidad:** el overlay se oculta en los menús del launcher (`nativeGetState()[0]=0` cuando `recompui::is_context_capturing_input()`, o modo Oculto, o Auto + mando físico).

Lo que estaba **roto/confuso** en v0.3 (causa raíz verificada):

- En el launcher, el START del mando está ligado a **dos** entradas a la vez: N64 `START` **y** `APPLY_MENU` (`upstream/lib/RecompFrontend/recompinput/src/input_mapping.cpp:60`). En el launcher, `cont_button_to_key` convierte START → SDLK_f → KI_F → `MenuAction::Apply`, que **no hace nada**. El juego se entra con **A** (SOUTH → `ACCEPT_MENU` → KI_RETURN → activa «Start Game») o tocando «Start Game» en pantalla. Pero el overlay se oculta en el launcher, así que **tampoco había un botón A visible**: en táctil, entrar al juego se sentía roto.

### 2.3 Cambios de la v0.4 (solo 2 archivos)

**`android-port/host/src/android/touch_controls.cpp`** — `nativeGetState` ahora devuelve **5 floats**; `[4]` es la bandera «un menú tiene el input» (`recompui::is_context_capturing_input()` antes de los overrides de visibilidad).

**`android-port/app/src/main/java/com/cristhiantey/sssvrecompiled/TouchControlsView.java`**:

- Mientras el overlay está oculto **y** un menú tiene el input, se dibuja una **pista en español** en la parte superior: `«Toca «Start Game» en la pantalla o pulsa A para entrar»` (pastilla centrada arriba) **más un botón A grande** (radio 52dp, en 0.88w × 0.80h) que envía SOUTH (= `ACCEPT_MENU` → entra al juego). Todos los demás toques pasan al menú (se puede tocar «Start Game» directamente).
- Si el menú se cierra a mitad de pulsación del botón A del menú, la pulsación se libera (no queda A atascado).
- **Botón A de gameplay más grande:** radio 36dp → **44dp**.

### 2.4 Lo que NO se tocó

- **Defaults Mali-G68 de v0.3 intactos:** resolución Original 240p (1x), MSAA None, dual-source OFF, distancia de dibujado **Cercana**, fallback NIVEL 1/2, Modo previa, Calidad de texturas Original. No se subió resolución ni efectos.
- **Orientación siempre horizontal, 3 defensas intactas:** hint SDL `LandscapeLeft LandscapeRight`, `GameActivity.setOrientationBis`, manifiesto `sensorLandscape` (verificado `screenOrientation=6` en las 3 actividades del APK final).
- Sin cambios en el render (RT64), en los parches MIPS ni en el selector de ROM.

---

## 3. Build

| Paso | Comando | Resultado | Log |
|---|---|---|---|
| Rebuild nativo | `cmake --build work/build/host-android -j2` (incremental, NDK r28c, `TMPDIR=work/tmp` en disco, supervisado) | **BUILD_EXIT=0**, 0 errores. Solo se recompiló `touch_controls.cpp` y se re-enlazó `libSssvRecomp.so`. | `work/logs/25_cmake_build_v04_touch.log` |
| Strip | NDK `llvm-strip` → `work/build/apk-libs/arm64-v8a/libSssvRecomp.so` | 15.877.192 bytes, ELF aarch64 stripped. | — |
| Empaquetado | `android-port/build/package_apk_sssv_v04.sh` (copia de v03, version-code 4 / 0.4) | **PACKAGE_OK** (aapt2 compile/link + javac + d8 + zipalign -P 16 + apksigner debug). | `work/logs/26_package_apk_v04.log` |

**Verificación de cadenas en el APK empaquetado:** `"Cristhian Tey"` en `classes.dex` ✓; la pista completa `«Toca «Start Game» en la pantalla o pulsa A para entrar»` en `classes.dex` (UTF-8 verificado) ✓; símbolos `drawMenuHint` / `drawMenuAButton` / `menuCapturing` ✓; `.so` empaquetado es el nuevo build (15.877.192 bytes; contiene `MALI FALLBACK NIVEL 1`, `unknown opcodes`, `LandscapeLeft LandscapeRight`) ✓.

---

## 4. Qué debe probar el usuario en el teléfono

Instalar v0.4 **encima de v0.3** (misma firma debug, mismo paquete `com.cristhiantey.sssvrecompiled`). El ROM USA 1.0 ya está seleccionado; no hace falta volver a elegirlo.

1. **Entrar al juego con el botón A grande o tocando «Start Game»:** al abrir la app debe aparecer arriba la pista en español y un botón **A grande** abajo a la derecha. Pulsar ese A (o tocar «Start Game» en el menú): el juego debe entrar. **START sigue sin arrancar el juego en el launcher** (es `APPLY_MENU`, no tiene efecto ahí) — eso es comportamiento del upstream, no un fallo del APK; la v0.4 lo hace visible con la pista y el botón A en vez de dejar la pantalla sin botones.
2. **Orientación horizontal siempre:** con el teléfono **derecho (vertical)** y la rotación automática **activada**, abrir la app: el menú debe aparecer ya en horizontal. Tocar Jugar: menú del juego y partida siempre en horizontal, sin pasar por vertical. Repetir con rotación automática **desactivada** y el teléfono derecho: igual, siempre horizontal.
3. **Cada botón táctil en gameplay:** stick (mover el personaje; comprobar que el centro muerto es pequeño), A (saltar/aceptar), B, C arriba/abajo/izquierda/derecha (cámara), Z, L, R, START (pausa dentro del juego), ☰ (menú de ajustes). Probar **varios a la vez**: stick + A + B + C simultáneamente (multitouch).
4. **Editor de layout:** tocar el lápiz ✎, mover un botón, hacerlo más grande con +, salir y volver a entrar: el layout debe **quedarse guardado**. Probar el reset.
5. **¿Se ve el juego?** Mirar si aparecen título, intro y gameplay. Si sí, probar en Ajustes → Gráficos: **Modo previa** on/off, **Distancia de dibujado** Cercana ↔ Completa, **Calidad de texturas** Original ↔ Suave.
6. **Pasar `SSSVRecompiled/logs/game.log`** tras abrir la app, entrar con A, y esperar ~10 s en el título. Es imprescindible: sin ese log no se puede confirmar la causa si sigue en negro.

### Qué buscar en `game.log`

| Línea | Qué significa |
|---|---|
| `RT64: scene: %u draw calls` | Se procesó al menos una display list. Si NO aparece nunca → el juego no envía tasks gráficos. |
| `RT64: no GBI match for ucode text 0x… data 0x…` | El texto debe ser `0x0014F1D0`/`0x0014E300` (físico, fix B1 de v0.3). Si aparece `0x8014F1D0`/`0x8014E300` → el fix no está en ese build. Si NO aparece → la DB identificó los ucodes. |
| `RT64: display list at 0x… (GBI %u): %u unknown opcodes, first 0x…` | Muchos opcodes desconocidos → GBI equivocado interpretando la lista. `F3DEX`=6, `S2D`=9, `S2DEX`=10. |
| `RT64: MALI FALLBACK NIVEL 1: 90 escenas…` | El driver rechazaba todos los draws y el render simple lo salvó. |
| `RT64: MALI FALLBACK NIVEL 2: 600 escenas…` | El render simple tampoco dibuja: reiniciar con «Modo seguro Mali» activado. |
| `RT64: VI present with empty color target (fb=0x…)` | El VI presenta pero ningún workload escribió el framebuffer → negro. |

### Honestidad

**No se afirma render al 100% ni que «funcione perfectamente».** El build compila, empaqueta y verifica correctamente en disco, los controles táctiles están verificados en código y mejorados, pero solo la prueba en el Edge 40 Neo del usuario —con su `game.log`— puede confirmar que el juego se dibuja completo, que la orientación se mantiene horizontal y que los botones responden en el teléfono real. El render en negro de v0.2/v0.3 sigue **sin confirmar** hasta su log: si sigue en negro, el log dirá exactamente en qué punto se queda (sin tasks, ucode sin identificar, draws saltados o VI vacío) y la v0.5 irá directa a ese punto.

---

## 5. EU: qué falta (avance de este ciclo)

El usuario autorizó crear lo que falta para el port EU, entendiendo que el resto (assets, texturas, niveles, idiomas) lo aporta su copia legítima del ROM Europa al cargarla en la app, como ya hace la versión USA: el APK **no** lleva ROM dentro. Aclaración importante: **cargar el ROM en tiempo de ejecución NO sustituye los símbolos** — los syms/datasyms son de compilación y se derivan ANTES a partir de ese ROM legítimo (ya lo tenemos, solo lectura, SHA-1 `23710541bb3394072740b0f0236a7cb1a7d41531`, XXH3 `0x9113E8C8669617A4`, NSVP, PAL 50 Hz, 7 idiomas). Lo que el ROM sí aporta al cargar son los datos/assets del juego.

**Avance medible de este ciclo** (detalle en `work/rea-eu-100/INFORME_AVANCE_EU_N64RECOMP.md`):

- **N64Recomp EU COMPLETA — exit 0** (runs 7–11). Antes fallaba en `func_801282C4` / `advance_random_seed`. Salida: `RecompiledFuncs_v2/` — `funcs.h` (1.729 declaraciones) + 34 archivos `.c`, 30 MB, 1.663 `RECOMP_FUNC`, 1.821 funciones.
- **Hallazgo que desbloqueó el run:** `mapa/func_match.csv` calculaba mal `eu_vram` en los overlays (mezclaba base USA con offset EU: +0x2D70 de más en overlay2, +0x1890 en overlay1). Ejemplo: `set_fog_factor_and_color` decía EU `0x8029D344`; la dirección real es `0x8029A5D4`. El builder ahora recomputa desde el desplazamiento de archivo y verifica los bytes.
- **Hooks confirmados con direcciones EU y verificados en el código generado:** `dma_read` → EU `0x80129290` (misma dirección que USA, 78,6% de palabras iguales) con `load_overlays(...)`; `check_collision_against_animals_6C8C7C` → EU `0x802B75EC` (**5/5 callers USA jalan ahí**; `0x802B75FC` es una función hermana que nadie llama) con `sssv_patch_trophy_collision_guard(...)`. Formato correcto: `[[patches.hook]]` con `text` (un array `hooks` con `hook_func` es ignorado en silencio por N64Recomp).
- **Syms EU v2:** 1.817 funciones del builder (1.479 por `shift_search`, 228 `identical_shifted`, 18 `identical_same`, 13 `identical_shifted_next`, 29 `same_addr_high_match`, 47 EU-only añadidas) + ciclo de corrección jal/branch (4 splits, 1 merge de prólogo, 1 extend) → **1.821 funciones finales, 42 sin mapear, 108 de baja confianza**.
- **Falta (no hay APK EU):** datasyms EU **0 / 11.010** (los necesita el pipeline de parches, no N64Recomp); `sssv.eu.yaml` sigue en borrador sin validar con splat (no instalado); adaptar `patches.toml` EU y el GameEntry EU (`rom_hash 0x9113E8C8669617A4`, nombre «Silicon Valley», selector ROM Europa, PAL 50 Hz, selector de 7 idiomas); compilar el EU completo y su APK Android separado (solo arm64-v8a, Vulkan sistema, sin Turnip, sin ROM dentro, marca «Cristhian Tey», mismos controles táctiles). **No se afirma que la versión EU esté portada.**

---

## 6. Archivos

- APK: `~/workspace/your_files/SpaceStationSiliconValley-Mali-v0.4.apk` (también en `~/workspace/goals/space-station-silicon-valley-android-port-for-mali/files/`)
- Informe: `~/workspace/sssv-recompilado-apk/INFORME_BUILD_v0.4_FINAL.md` (este archivo)
- Informe v0.3: `~/workspace/sssv-recompilado-apk/INFORME_BUILD_v0.3_FINAL.md`
- Código tocado: `android-port/host/src/android/touch_controls.cpp`, `android-port/app/src/main/java/com/cristhiantey/sssvrecompiled/TouchControlsView.java`
- Script de empaquetado: `~/workspace/sssv-recompilado-apk/android-port/build/package_apk_sssv_v04.sh`
- Logs: `~/workspace/sssv-recompilado-apk/work/logs/25_cmake_build_v04_touch.log`, `26_package_apk_v04.log`
- Avance EU: `~/workspace/sssv-recompilado-apk/work/rea-eu-100/INFORME_AVANCE_EU_N64RECOMP.md`; syms EU: `work/rea-eu-100/n64recomp-eu/sssv.eu.syms.v2.toml`; salida N64Recomp: `work/rea-eu-100/n64recomp-eu/RecompiledFuncs_v2/`; logs N64Recomp: `work/rea-eu-100/logs/n64recomp_eu_v2_run7.log` … `run11_hooks.log`
