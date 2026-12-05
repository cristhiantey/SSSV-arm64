# SSSV EUROPA — 1.0-beta: INFORME FINAL

Fecha: 2026-12-05 (São Paulo). Agente: port EU (subagente).
Entregable: **SSSV-arm64-EU-1.0-beta.apk** en `~/workspace/your_files/`.

## APK verificado en disco

| Campo | Valor |
|---|---|
| Archivo | `~/workspace/your_files/SSSV-arm64-EU-1.0-beta.apk` |
| Tamaño | 45.430.299 bytes |
| SHA-256 | `aa5e74705ac46c4a5cc2940d2d0b9128ae1b0f7fdbb7a2ab25de1d2d3acc9f36` |
| Paquete | `com.cristhiantey.sssvrecompiled` (mismo que USA v0.4) |
| versionCode / versionName | 10 / `1.0-beta` |
| Nombre visible | `SSSV arm64` |
| native-code | `arm64-v8a` solo; minSdk 30, targetSdk 36 |
| Firma | debug (mismo keystore que v0.4); `apksigner verify`: Verifies, esquema v3, 1 firmante |
| zipalign | `-c -P 16 4`: OK |
| `libSssvRecomp.so` | 15.901.336 bytes (contiene `sssv.n64.eu.1.0`, sin `sssv.n64.us.1.0`) |
| `libSDL2.so` | 1.408.792 bytes |
| ROM en el APK | 0 (verificado por `unzip -l`) |
| Turnip/PanVK | 0 restos |

**Mismo paquete que USA:** instalar el EU sustituye al USA y viceversa (solo puede haber
uno instalado). Los guardados NO chocan: el EU guarda como `sssv.n64.eu.1.0.bin` y el
USA como `sssv.n64.us.1.0.bin`. El usuario elige su ROM Europa (PAL, 7 idiomas incl.
español) en la pantalla inicial; el APK no lleva ROM.

## Qué se completó (pasos 1-5)

1. **Datasyms EU 11.010/11.010, 0 sin mapear** (`n64recomp-eu/sssv.eu.datasyms.toml`,
   `build_eu_datasyms.json`, builder `build_eu_datasyms.py`, runs 3-4 en `logs/`).
   Métodos: content_exact 4.559, content_fuzzy_masked 638, marcadores 2.214, bss_offset 480,
   ABSOLUTE 2.969 (zero 758, size 352, size_unchanged 242, bracketed 839, rom 667,
   rom_unchanged 18, region_fallback 71, edge_next 21, ambiguous 1). Críticos de parches
   129/129 con 0 de baja confianza (23 exact + 33 fuzzy + 53 bss + 18 absolute + 2 fixed-RAM).
   Baja confianza restante: 36 (ninguna crítica): 21 trailer edge_next (+0x5050 uniforme),
   12 ambiguous_section (9 ovl1-bss +0x1500 por estilo de nombre BSS, 1 level 0x05005000
   sin cambio, 1 ovl1-data-start +0x1500 verificado, 1 ovl2-data-start con alternativa
   +0x30 anotada), 1 fuzzy 82,8% (main_libultra_start_OFFSET), 1 shift_assumed
   (jtbl_803C0368), 1 bracket_ambiguous (D_803C033B, usa prev +0x30 correcto).
   Correcciones de esta sesión: post-pass ABSOLUTE_SYMS (name/bracket/region/size/rom),
   bracket-verificación de 12/13 shift_assumed, sufijos ROM de 5 dígitos, resolución
   blob 0x04000000 por offset. Anclas: main +0x20, ovl1-data +0x1500, ovl1-bss +0x1500
   (base EU 0x80304360, NO +0x1000 como se anotó antes), ovl2-data +0x30, ovl2-bss +0x5050,
   trailer +0x2DA0 ROM / +0x5050 VRAM (inicio EU 0x7D4770; 0x7DF890..fin es relleno 0xFF).
2. **sssv.eu.yaml VALIDADO con splat 0.50.1** (`n64recomp-eu/sssv.eu.yaml`,
   `symbol_addrs.eu.txt`, venv `work/host-tools/splat-venv/`, logs `splat-check/splat_split_run*.log`).
   `splat split` exit 0; cobertura 100% del ROM (80,03% segmentos definidos + 19,97% bin
   desconocido). Arreglos: tipo `rnc` → `bin` (splat no tiene tipo rnc),
   trailer 0x7DF890 → 0x7D4770 + relleno, `migrate_rodata_to_functions: no` (como mkst),
   4 símbolos anotados con `segment:` (3 BSS de main fuera de rango ROM + language_select_menu
   → overlay1; 3 avisos benignos aceptados por splat).
3. **patches.toml EU + ELF EU + N64Recomp parches: exit 0, 576 funciones**
   (`n64recomp-eu/patches.eu.toml`, `patches-eu/` + `DIFF_EU.md`, `build-patches-eu/patches.elf`,
   `RecompiledPatches_eu/patches.c` 1,87 MB + `patches.bin` 91.792 bytes).
   Los 181 símbolos indefinidos del ELF EU son idénticos a los de USA; 180/181 resolvían
   por nombre y solo faltaba 1: `render_title_screen_frame`. Adaptaciones de literales
   (3): `sRigBillboardTextures` 0x803A8370 → 0x803A83A0, `CHEAT_INPUT_BUFFER_ADDR`
   0x803F6410 → 0x803FB460, `syms.ld` D_801D9E7C/90/B8 → +0x20. Los literales 0x0100xxxx
   (segment1) no cambian. `fix_generated_patch_calls.cmake` aplicado (sin cambios, igual que USA).
4. **Funciones EU: 6 renombres por order-pairing** (`sssv.eu.syms.v2.toml`,
   registrados en `syms_fixes.json`): `func_0x80296590` → `render_title_screen_frame`
   (0x80296590, 0x3340; tiling exacto por ambos lados) y 5 replacements de parche
   (`setup_intro_perspective_638558`, `draw_intro_logo_model`, `render_intro_title_reveal`,
   `black_out_screen`, `render_intro_overlay_frame_63BF88`). Evidencia: pairing por orden
   de `build_eu_syms_v2.json` + tiling exacto + tamaño Ghidra = tamaño TOML; mkst confirma
   `language_select_menu` EU 0x8029A270. Los otros 11 pairings overlay1 NO se renombraron
   (no los necesita el parche ni los hooks); quedan como `func_0x...` con el pairing
   documentado en `build_eu_syms_v2.json`.
5. **Juego recompilado EU: N64Recomp exit 0, 1.821 funciones** (`RecompiledFuncs_v2/`, 30 MB,
   log `n64recomp_game_eu.log`); **RSPRecomp aspMain EU: exit 0**, `aspMain.cpp` idéntico
   byte a byte al de USA (ucode idéntico en EU ROM 0x2BD20, +0x20).
6. **GameEntry EU** (`eu-tree/src/main/main.cpp`): rom_hash `0x9113E8C8669617A4`,
   internal_name `Silicon Valley` (cabecera del ROM EU), game_id `sssv.n64.eu.1.0`,
   save Eep4k. El resto de main.cpp no se tocó.
7. **Build nativo EU + APK** (`eu-host/`, `eu-tree/`, `eu-app/`, `build_native_eu.sh`,
   `package_apk_sssv_eu_1_0_beta.sh`): CMake NDK r28c, ABI arm64-v8a, plataforma
   android-30, RelWithDebInfo, SSSV_RT64=ON, -j2 (configure 78 s; build ~16 min, con
   una reanudación tras reinicio del servicio). Sin Gradle. RT64 con los mismos parches
   Mali de v0.4 (árbol upstream compartido por enlace; USA sin tocar).

## Adaptaciones EU fuera del núcleo (todas en copias EU, USA intacto)

- `eu-tree/src/game/trophy_collision_patch.cpp`: `ADDR_FBM_TROPHY_HITBOX_SIZE`
  0x803AD3F3 → **0x803AD423** (overlay2 data +0x30; bracket .overlay2 sssv_tile_c y
  _overlay1SegmentEnd, ambos +0x30).
- `eu-host/src/sssv_android_frontend.cpp`: game_id y ROM guardado `sssv.n64.eu.1.0(.z64)`.
- `eu-app/`: `MainActivity` (STORED_ROM, SSSV_ROM_HASH `0x9113E8C8669617A4`, texto Europa),
  `SaveSlots` (SAVE_NAME `sssv.n64.eu.1.0.bin`), `SettingsActivity` (tasa manual por
  defecto 60 → **50**, PAL). `FrameRates`/`SettingsActivity` ya contemplaban PAL 50 Hz.
- Manifiesto sin cambios (paquete y etiqueta `SSSV arm64` ya eran los de 1.0-beta).

## Estado honesto / pendientes

- **EU compila y el APK está verificado en disco. NO está probado en teléfono:**
  render al 100%, carga, menús en español, guardado y FPS reales en EU solo se confirman
  cuando el usuario cargue su ROM Europa en el teléfono y pase el `game.log`.
- Decisión documentada: **APK EU separado** (no unificado). Unificado chocaría: ambos
  builds definen el mismo `recomp_entrypoint` y código generado con distinto rom_hash;
  además comparten paquete, así que tampoco pueden coexistir instalados.
- USA v0.4 no se tocó: `upstream/` sin modificar (eu-tree es copia + enlaces), ni
  `android-port/` ni el APK USA. El APK principal `SSSV-arm64-1.0-beta.apk` (USA) es
  trabajo de otro agente; este informe cubre solo el EU.
- Nada subido a GitHub (lo sube el usuario desde `cristhiantey`).
- ROMs solo leídas por hash; ninguna copiada a repo/APK/entregable.
