# INFORME BUILD v0.3 FINAL — Space Station Silicon Valley: Recompiled (Android, Mali)

**Fecha:** 2026-12-05 (madrugada, São Paulo) · **APK:** `SpaceStationSiliconValley-Mali-v0.3.apk`
**Paquete:** `com.cristhiantey.sssvrecompiled` · **versionCode 3 / versionName 0.3** · **Teléfono objetivo:** Motorola Edge 40 Neo (Dimensity 7030, Mali-G68 MC4, Vulkan del sistema, sin Turnip, sin root)
**ROM del usuario:** USA 1.0 (SHA-1 `e5e09205aa743a9e5043a42df72adc379c746b0b`) — **no va dentro del APK**.

---

## 1. Resultado

| Comprobación | Resultado |
|---|---|
| Archivo | `~/workspace/your_files/SpaceStationSiliconValley-Mali-v0.3.apk` |
| Tamaño | **45.810.183 bytes** (v0.2: 45.801.991) |
| SHA-256 | `d1ec899095057fb1abbfeb654bf5305a9992ba87363e89ff58f722c9926ce40b` |
| `aapt2 dump badging` | `package: name='com.cristhiantey.sssvrecompiled' versionCode='3' versionName='0.3'` · `minSdkVersion:'30'` · `targetSdkVersion:'36'` · `native-code: 'arm64-v8a'` · launchable `com.cristhiantey.sssvrecompiled.MainActivity` |
| `apksigner verify --verbose` | **Verified using v3 scheme: true**, 1 signer (debug) |
| `zipalign -c -P 16 4` | **OK** |
| Librerías | Solo `lib/arm64-v8a/libSDL2.so` (1.408.760, sin cambios desde v0.2) + `lib/arm64-v8a/libSssvRecomp.so` (15.877.208 stripped; v0.2: 15.866.984). Nada de armeabi/x86. |
| ROM dentro del APK | **0** (sin `.z64`/`.n64`/`.v64`) |
| Turnip / PanVK | **0 restos** |
| Marca de agua | `"Cristhian Tey"` presente en `classes.dex` |
| Manifiesto | Las 3 actividades con `screenOrientation=6` (`SENSOR_LANDSCAPE`) |
| Menú / controles táctiles / selector ROM por SAF | Intactos (sin cambios en este ciclo) |

---

## 2. Qué se integró de cada frente

### 2.1 Orientación (siempre horizontal) — `ORIENTACION_v0.3.md`

Los tres cambios ya estaban en el árbol; este build los empaqueta por primera vez:

- **SDL hint nativo:** `android-port/host/src/sssv_android_frontend.cpp:140` — `SDL_SetHint(SDL_HINT_ORIENTATIONS, "LandscapeLeft LandscapeRight")` en `sssv_android_on_gfx_created()`. Cadena `"LandscapeLeft LandscapeRight"` verificada dentro del `.so` empaquetado.
- **GameActivity:** `GameActivity.java:56` (`setRequestedOrientation(SENSOR_LANDSCAPE)` en `onCreate`) y `:259-261` (anulación de `setOrientationBis` que fuerza siempre `SENSOR_LANDSCAPE`). `classes.dex` del APK contiene `GameActivity` y `setOrientationBis` (la anulación compila y enlaza: el paso javac del empaquetado pasó sin errores).
- **MainActivity:** `MainActivity.java:80` — misma petición en el menú.
- Manifiesto sin cambios (ya declaraba `sensorLandscape` en las 3 actividades; verificado `screenOrientation=6` en el APK final).

### 2.2 Pantalla negra — `DIAGNOSTICO_PANTALLA_NEGRA_v0.3.md` + `work/rt64_sssv_mali_v03_blackscreen.patch`

El parche ya estaba aplicado al árbol (`upstream/lib/rt64/src/hle/rt64_interpreter.cpp`); `git apply --check` del parche falla porque sus cambios ya están presentes (verificado: máscara `0x3FFFFF8` en línea 111, `identifyUCodeByName` en línea 36, contador de opcodes en línea 371).

- **B1:** máscara en `loadUCodeGBI` `0xFFFFF8` → `0x3FFFFF8`: los `LOAD_UCODE` a mitad de display list (direcciones KSEG0 `0x8014F1D0`/`0x8015D710` F3DEX, `0x8014E300`/`0x8015C750` S2D) pasan a offsets físicos RDRAM, donde la DB stock ya coincide. Sin este fix, el segundo ucode del frame no se podía identificar jamás (SIGSEGV latente por lectura en `RDRAM + 0x8014…`, zona `PROT_NONE`).
- **B2:** el fallback Unknown re-identifica el ucode por nombre en **cada** carga (`identifyUCodeByName`, misma ventana/reglas que `main.cpp`), en vez de reutilizar el GBI del primer ucode del task.
- **B3:** contador de opcodes desconocidos por display list, visible en release (stderr → game.log): `RT64: display list at 0x… (GBI %u): %u unknown opcodes, first 0x…`.
- **DB de ucodes NO tocada:** `git diff` de `lib/rt64/src/gbi/rt64_gbi.cpp` está vacío — las 6 entradas añadidas por el agente de diagnóstico fueron revertidas por él mismo tras demostrar que la DB stock ya identifica F3DEX_1_23 / S2D_FIFO_A / S2D_A (hashes medidos en orden RDRAM). No se reintrodujeron.

### 2.3 Compatibilidad Mali — `COMPATIBILIDAD_MALI_v0.3.md` + `work/rt64_sssv_mali_v03.patch` (12 archivos, 714 líneas)

El parche ya estaba aplicado al árbol (`git apply --check` falla porque ya está aplicado) y el `.so` de `work/build/host-android/` ya lo contenía (cadenas verificadas antes del rebuild).

- **Defaults Mali-G68 con modo seguro ON:** resolución **Original 240p (1x)** (antes 480p 2x), MSAA None, dual-source OFF (variantes ND), HDR Standard, distancia de dibujado **Cercana**, calidad de texturas **Original** (sin tres puntos), filtrado Escalado de píxeles, sprites 2D Original, copias FB Automático, VSync activado, arrays de texturas 1024.
- **Sistema de previa / fallback automático** (`rt64_mali_fallback.h`): nivel 1 a las 90 escenas seguidas sin ningún dibujo (~1 s de negro) → render simple; nivel 2 a las 600 → solo log. Líneas `MALI FALLBACK NIVEL 1/2` en game.log.
- **Opciones nuevas** (Ajustes → Gráficos, en español): **Modo previa (render simple)**, **Distancia de dibujado** (Cercana/Completa, vía `recomp_get_draw_distance_mode` 0x8F00000C → `lod_patches.c`, en vivo), **Calidad de texturas** (Original/Suave, `threePointFiltering`, en vivo). Los parches MIPS ya estaban regenerados por el agente de compatibilidad (logs 20/21/21b/21c); este build **no** tocó `patches/*.c`, así que no hizo falta repetir esos pasos manuales.

---

## 3. Build: fallos y cómo se resolvieron

**Hallazgo principal: el `.so` precompilado estaba desactualizado.** El `.so` de `work/build/host-android/libSssvRecomp.so` (03:43:56) era **anterior** al parche de pantalla negra aplicado al árbol (`rt64_interpreter.cpp` modificado 03:45:52): contenía las cadenas de compatibilidad Mali pero **no** la de B3 (`unknown opcodes`). Empaquetarlo tal cual habría entregado una v0.3 sin los fixes B1–B3. Se descartó y se recompiló.

**Comandos y logs:**

| Paso | Comando | Resultado | Log |
|---|---|---|---|
| Rebuild nativo | `cmake --build work/build/host-android -j2` (incremental, NDK r28c, `TMPDIR=work/tmp` en disco) | **BUILD_EXIT=0**, 0 errores. Recompiló `rt64_gbi.cpp` (revertido a stock) y `rt64_interpreter.cpp` (B1–B3) y re-enlazó `libSssvRecomp.so` (162.457.472 bytes sin strip). Solo el warning preexistente `-Wno-cast-function-type-mismatch`. | `work/logs/23_cmake_build_v03_blackscreen.log` |
| Strip | NDK `llvm-strip` → `work/build/apk-libs/arm64-v8a/libSssvRecomp.so` | 15.877.208 bytes, ELF aarch64 stripped. `libSDL2.so` sin cambios (v0.2). | — |
| Empaquetado | `android-port/build/package_apk_sssv_v03.sh` (copia de v02 con version-code 3 / 0.3) | **PACKAGE_EXIT=0**, `PACKAGE_OK` (aapt2 compile/link + javac 20 fuentes + d8 + zipalign -P 16 + apksigner debug). | `work/logs/24_package_apk_v03.log` |

**Fallos durante la verificación final (no del build):**

1. `apksigner verify` devolvió exit 127 (`java: not found`) al correrlo fuera del script: el `exec` no tenía `JAVA_HOME` en PATH. No es un fallo del APK: el script de empaquetado exporta `JAVA_HOME`/`PATH` y su paso 8 ya había verificado bien. Re-verificado a mano con `JAVA_HOME=~/workspace/android-toolchain/jdk17`: **v3 scheme true, 1 signer, exit 0**.
2. `aapt2 dump xmltree` con sintaxis incorrecta (`--file` faltante) al inspeccionar el manifiesto: se re-corrió con la sintaxis correcta y confirmó `screenOrientation=6` en las 3 actividades.

**Verificación de cadenas en el `.so` empaquetado** (dentro del APK, tras strip): `unknown opcodes` ✓, `MALI FALLBACK NIVEL 1` ✓, `MALI FALLBACK NIVEL 2` ✓, `Modo previa (render simple)` ✓, `Distancia de dibujado` ✓, `Calidad de texturas` ✓, `no GBI match for ucode text` ✓, `VI present with empty color target` ✓, `scene: %u draw calls` ✓, `LandscapeLeft LandscapeRight` ✓.

---

## 4. Qué debe probar el usuario en el teléfono

Instalar v0.3 encima de v0.2 (misma firma debug, mismo paquete) con el ROM USA 1.0 ya seleccionado.

1. **Orientación horizontal siempre:** con el teléfono **derecho (vertical)** y la rotación automática **activada**, abrir la app: el menú debe aparecer ya en horizontal. Tocar Jugar: menú del juego y partida siempre en horizontal, sin pasar por vertical en ningún momento. Girar 180° en horizontal puede voltear la pantalla; nunca debe ponerse vertical. Repetir con rotación automática **desactivada** y el teléfono derecho: igual, siempre horizontal.
2. **Entrar al juego con A o tocando «Start Game» (NO con START):** en el launcher, START es `APPLY_MENU` y no tiene efecto — el juego se inicia con A o tocando «Start Game». Si se pulsa START, el juego nunca arranca y la pantalla negra es la vista vacía del frontend, no un fallo de render.
3. **¿Se ve el juego?** Mirar si aparecen título, intro y gameplay. Si sí, probar en Ajustes → Gráficos: **Modo previa** on/off (cambio instantáneo: 240p, sin copias FB), **Distancia de dibujado** Cercana ↔ Completa (con Cercana, objetos lejanos aparecen al acercarse), **Calidad de texturas** Original ↔ Suave.
4. **Pasar `SSSVRecompiled/logs/game.log`** tras abrir la app, entrar con A, y esperar ~10 s en el título. Es imprescindible: sin ese log no se puede confirmar la causa si sigue en negro.

### Qué buscar en `game.log`

| Línea | Qué significa |
|---|---|
| `RT64: scene: %u draw calls` | Se procesó al menos una display list. Si NO aparece nunca → el juego no envía tasks gráficos (hipótesis H1). |
| `RT64: no GBI match for ucode text 0x… data 0x…` | Con v0.3, el texto debe ser `0x0014F1D0`/`0x0014E300` (físico, B1 aplicado). Si aparece `0x8014F1D0`/`0x8014E300` → el fix no está en ese build. Si NO aparece → la DB identificó los ucodes. |
| `RT64: display list at 0x… (GBI %u): %u unknown opcodes, first 0x…` (nuevo B3) | Muchos opcodes desconocidos → GBI equivocado interpretando la lista. `F3DEX`=6, `S2D`=9, `S2DEX`=10. |
| `RT64: MALI FALLBACK NIVEL 1: 90 escenas…` | El driver rechazaba todos los draws y el render simple lo salvó. |
| `RT64: MALI FALLBACK NIVEL 2: 600 escenas…` | El render simple tampoco dibuja: reiniciar con «Modo seguro Mali» activado para reconstruir los shaders sin dual-source. |
| `RT64: VI present with empty color target (fb=0x…)` | El VI presenta pero ningún workload escribió el framebuffer → negro por H1/H4. |
| `RT64: scene: N draw calls, M skipped (no valid pipeline)` | Si `M == N`, el driver rechaza todas las pipelines. |
| `RT64: raster shader failed for desc hash…` / `RT64: skipped FB copy…` | Shaders/copias fallando en Mali. |
| `Unable to find a matching GBI in the current database…` | No debería aparecer para este juego tras B1. |

### Honestidad

**No se afirma render al 100%.** El build compila, empaqueta y verifica correctamente en disco, y los tres frentes están dentro del APK (cadenas y símbolos verificados), pero solo la prueba en el Edge 40 Neo del usuario —con su `game.log`— puede confirmar que el juego se dibuja completo y que la orientación se mantiene horizontal. Si sigue en negro, el log dirá exactamente en qué punto se queda (sin tasks, ucode sin identificar, draws saltados o VI vacío) y la v0.4 irá directa a ese punto.

---

## 5. Archivos

- APK: `~/workspace/your_files/SpaceStationSiliconValley-Mali-v0.3.apk`
- Informe: `~/workspace/sssv-recompilado-apk/INFORME_BUILD_v0.3_FINAL.md` (este archivo)
- Script de empaquetado: `~/workspace/sssv-recompilado-apk/android-port/build/package_apk_sssv_v03.sh`
- Logs: `~/workspace/sssv-recompilado-apk/work/logs/23_cmake_build_v03_blackscreen.log`, `24_package_apk_v03.log`
- Informes de los tres frentes: `ORIENTACION_v0.3.md`, `DIAGNOSTICO_PANTALLA_NEGRA_v0.3.md`, `COMPATIBILIDAD_MALI_v0.3.md`
- Parches: `work/rt64_sssv_mali_v03_blackscreen.patch`, `work/rt64_sssv_mali_v03.patch` (ambos ya aplicados al árbol; baselines v0.2 en `work/tmp/baseline_v02/`)
