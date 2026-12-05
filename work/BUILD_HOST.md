# BUILD_HOST — Herramientas host y recompilación SSSV Mali v0.1

**Fecha:** 2026-12-05 (madrugada, São Paulo)
**Agente:** herramientas host y recompilación (subagente)
**Autorización:** el usuario aprobó explícitamente el 2026-12-04 21:16 «Sí, sigue adelante con la compilación» pese al aviso de comprobación de riesgo de ejecución. Esa aprobación cubre solo este build.
**Estado general: HERRAMIENTAS HOST LISTAS — RECOMPILACIÓN BLOQUEADA POR FALTA DEL ROM.**

No se subió nada a GitHub. No se descargó ningún ROM. No se tocó ningún otro proyecto.

---

## 1. Herramientas host compiladas — OK

Clon: `Mr-Wiseguy/N64Recomp`, pin **`81213c1831fab2521a6a5459c67b63437d67e253`** (HEAD `81213c1`, «Update to fmt-12.1.0 to fix build issue with clang-21 (#166)»), con submódulos recursivos:

| Submódulo | Pin comprobado |
|---|---|
| lib/ELFIO | `ad8b641f9682b6091ba8b9f7c8152255c1a2c803` |
| lib/fmt | `407c905e45ad75fc29bf0f9bb7c5c2fd3475976f` (12.1.0) |
| lib/rabbitizer | `e0d8003047938e2ec3697eaf8d61a84d11d17b43` (1.7.10) |
| lib/sljit | `f6326087b3404efb07c6d3deed97b3c3b8098c0c` |
| lib/tomlplusplus | `1f7884e59165e517462f922e7b6de131bd9844f3` (v3.4.0-7) |

Build: CMake 3.28.3 + **gcc/g++ 13.3.0** + Unix Makefiles (no hay ninja/clang en la VM, igual que en Conker), `-j2`, `CMAKE_BUILD_TYPE=Release`, `TMPDIR` en `work/tmp` (nunca /tmp, tmpfs 512 MB). `CMAKE_EXIT=0`, `BUILD_EXIT=0`.

| Binario | Ruta | Tamaño | BuildID (sha1) |
|---|---|---|---|
| `N64Recomp` | `work/host-tools/N64RecompSource/cmake-build/N64Recomp` | 1.113.792 B | `c0e54e797a5ce076892acef54b8139225d54d805` |
| `RSPRecomp` | `work/host-tools/N64RecompSource/cmake-build/RSPRecomp` | 662.088 B | `8a79fb4fa327fd44c01b86ad825898b71d187a17` |
| `RecompModTool` | `work/host-tools/N64RecompSource/cmake-build/RecompModTool` | 855.072 B | `11c905f076753cdc8620fd5bf68df1660ac50559` |

Todos ELF 64-bit x86-64, sin strip. Verificación de ejecución: no admiten `--help` (toman la ruta del `.toml` como argumento); al pasarles `--help` responden «Syntax error parsing toml: --help … File could not be opened for reading / Failed to load config file», es decir, arrancan y parsean. Fuente: `work/host-tools/N64RecompSource/` (119 MB con build).

## 2. Toolchain MIPS — AUSENTE

`mips64-elf-gcc` y `mips64-elf-ld`: **no instalados en ningún sitio**. Verificado con `which` y búsqueda en `/` (`find / -name 'mips64-elf-gcc'` → sin resultados) y en `/usr/bin`, `/usr/local/bin`.

Cómo se instala según CI (`.github/workflows/validate.yml`, paso «Install N64 GCC Toolchain»): descargar el `.deb` `gcc-toolchain-mips64-x86_64.deb` de libdragon (`https://github.com/DragonMinded/libdragon/releases/download/toolchain-continuous-prerelease/gcc-toolchain-mips64-x86_64.deb`) e instalarlo con `sudo apt-get install -y ./gcc-toolchain-mips64-x86_64.deb`; el binario queda en el PATH (`dpkg -L gcc-toolchain-mips64 | grep '/mips64-elf-gcc$'`).

En Conker no hay referencia a este toolchain en `work/BUILD_ANDROID.md` (el fork de Conker resolvía la recompilación por su propio `recompile.py` / herramientas ya integradas; no es un precedente aplicable aquí). **No se instaló en esta pasada**: el paso de patches que lo necesita (`PATCHES_C_COMPILER=mips64-elf-gcc`, `PATCHES_LD=mips64-elf-ld`) viene después de la generación con el ROM, que es el bloqueo actual (§3). Cuando llegue el ROM habrá que instalarlo (o verificar si el usuario autoriza `sudo apt`).

## 3. Recompilación del juego — BLOQUEADA: falta el ROM

Intentado el 2026-12-05 desde `upstream/` (raíz del repo, como hace CI), con los binarios del §1:

```
$ N64Recomp sssv.us.toml
Failed to load ROM file: sssv.us.z64
N64Recomp EXIT=1

$ RSPRecomp aspMain.toml
Failed to open rom file
RSPRecomp EXIT=1
```

No se generó `RecompiledFuncs/` ni `RecompiledPatches/` (ambos ausentes en disco). El paso de patches (`patches/*.c` con `mips64-elf-gcc`) no se intentó: requiere los inputs generados por N64Recomp y el toolchain MIPS ausente (§2).

### Archivo que falta (exacto)

- **Nombre:** `sssv.us.z64` (ruta relativa en `sssv.us.toml` línea 8 y en `aspMain.toml`: `rom_file_path = "sssv.us.z64"`, relativo a la raíz del repo `upstream/`).
- **Juego:** Space Station Silicon Valley, **USA 1.0**, formato `.z64` (big-endian).
- **Hash librecomp** (validación en runtime, `src/main/main.cpp`): `0x912A068AADB0D0C5`
- **SHA-1 splat** (`sssv.us.yaml`): `e5e09205aa743a9e5043a42df72adc379c746b0b` (re-confirmado por lectura en esta pasada)
- **Nombre interno:** `SILICON VALLEY` · **entrypoint:** `0x80125900` · **guardado:** EEPROM 4K
- **Búsqueda realizada:** `find` en todo `~/workspace` de `*.z64` / `*.n64` / `*.v64` dentro del proyecto SSSV y de `*sssv*` fuera de él → **ningún ROM de SSSV en el entorno**. (En `~/workspace/conker/` sí existe el ROM de Conker, que no sirve para este juego.)
- **No descargado de ningún sitio de ROMs**, conforme a la regla del proyecto. El usuario debe aportar su copia legítima USA 1.0 y colocarla como `~/workspace/sssv-recompilado-apk/upstream/sssv.us.z64`; entonces el siguiente paso es re-ejecutar `./N64Recomp sssv.us.toml` y `./RSPRecomp aspMain.toml` (y antes instalar el toolchain MIPS del §2 para el paso de patches).

## 4. Estado del upstream (observado en esta pasada, sin modificarlo)

- HEAD verificado: `a4dbfe4` («Sync symbol names with upstream sssv decompilation»), igual que en la exploración.
- Submódulos: `SSSVRecompSyms` (poblado, con `sssv.us.syms.toml` + `sssv.us.datasyms.toml`), `lib/N64ModernRuntime` (poblado) y `lib/RecompFrontend` (poblado) **sí tienen contenido ahora** — en la exploración anterior estaban vacíos; alguien los inicializó entre pasadas (no fue este agente: no se ejecutó `git submodule update` sobre upstream). **`lib/rt64` sigue vacío** (solo `.git`); `git submodule status` lo marca `+d9817c68…` (heads/main, distinto del pin `9166076c` fijado en `.gitmodules`). El delta del fork RT64-S2DEX sigue sin verificarse.
- `git status --porcelain` en upstream: solo ` M lib/rt64` (el desajuste de pin anterior, preexistente). No se dejó ningún archivo nuevo en el árbol upstream.

## 5. Logs numerados

En `~/workspace/sssv-recompilado-apk/work/logs/`:

| Log | Contenido |
|---|---|
| `01_clone_n64recomp.log` | Clon N64Recomp + checkout del pin + submódulos |
| `02_n64recomp_cmake.log` | Configure CMake (gcc 13.3, Unix Makefiles, Release) |
| `03_n64recomp_build.log` | Build `-j2` completo (BUILD_EXIT=0) |
| `04_recompile_attempt.log` | Intento N64Recomp + RSPRecomp y errores exactos del ROM |

## 6. Qué falta para seguir (orden)

1. **ROM del usuario** `sssv.us.z64` (USA 1.0) en `upstream/` — desbloquea N64Recomp + RSPRecomp.
2. **Toolchain MIPS libdragon** (`.deb` del §2) — desbloquea el paso de patches / build CMake con `PATCHES_C_COMPILER=mips64-elf-gcc`.
3. **Submódulo `lib/rt64`** — inicializarlo en el pin `9166076c` y comparar con RT64 vanilla para cerrar el delta S2DEX (precondición del diagnóstico Mali / Fix A y Fix C).
4. Después: build CMake del juego (Linux host primero, según `validate.yml`) y luego la capa Android con NDK r28c, como en Conker.

## 7. Notas de entorno (para la próxima pasada)

- `~/workspace/conker-recompilado-apk/` aparece en `ls ~/workspace/` pero `stat`/acceso directo fallan (directorios `root:nogroup`, modo `drwxrws---` sin permiso de traversa para este usuario): **los logs de Conker (00–14) no se pudieron releer en esta pasada**. No hizo falta: el procedimiento CI + las convenciones del brief bastaron.
- Red lenta vía proxy: el clon con submódulos tardó ~6 min (cada submódulo ~30–60 s).
- Memoria: ~900 MB libres durante el build `-j2`, sin OOM.
