#!/usr/bin/env python3
"""Genera work/rt64_sssv_mali_textures_1.1.patch (Fix A/B/C + interruptor Fix A).

El diff sin commitear del árbol NO sirve tal cual como parche: upstream
HEAD no tiene ninguno de nuestros cambios, así que `git diff` en upstream/
sale en hunks gigantes (toda la configuración gráfica en uno). Por eso:

- upstream/include/sssv_config.h, upstream/src/game/config.cpp,
  upstream/src/main/main.cpp: se construye el "antes" quitando de cada
  fichero actual solo el texto añadido por el interruptor Fix A (los
  bloques REMOVALS de abajo, copiados exactos de las ediciones) y se hace
  el diff mínimo con difflib (3 líneas de contexto).
- upstream/lib/rt64/src/hle/rt64_state.cpp y
  upstream/lib/rt64/src/render/rt64_framebuffer_renderer.cpp: se toma el
  `git diff` del submódulo filtrado por marcador (sus hunks ya son
  precisos: HEAD de rt64 sí está cerca del árbol).

Rutas del parche relativas a ~/workspace/sssv-recompilado-apk/upstream/
(como work/rt64_sssv_mali_textures_1.0-beta.patch): aplicar con
  cd upstream && patch -p1 < ../work/rt64_sssv_mali_textures_1.1.patch

Contenido: Fix A (re-evaluación rawTMEM por coordenadas reales + guarda
SSSV_FIX_A_RAWTEM, opción sssv_fix_a_rawtmem default ON), Fix B (MISS ->
slot en blanco en modo compacto, log por modo), Fix C (log "RT64: tiles:"
con primer tileCopy y solo tiles válidos).

PRERREQUISITO: Fix B usa compactIndex()/compactTextures/
compactTextureLimit, del camino compacto Mali (otros hunks del diff sin
commitear de rt64). Este parche se aplica SOBRE el árbol rt64 con el
resto de cambios Mali ya aplicados, no sobre upstream limpio.
"Texturas seguras" sigue OFF por defecto (no se toca en este parche).

Uso: python3 work/make_rt64_textures_patch_1.1.1.py
Salida: work/rt64_sssv_mali_textures_1.1.patch
"""
import difflib
import re
import subprocess
import sys

PROJ = "/home/hatch/workspace/sssv-recompilado-apk"
UPSTREAM = PROJ + "/upstream"
RT64 = UPSTREAM + "/lib/rt64"
OUT = PROJ + "/work/rt64_sssv_mali_textures_1.1.patch"

HEADER = """\
# rt64_sssv_mali_textures_1.1.patch — SSSV arm64 1.1.1: Fix A / Fix B / Fix C
# (texturas Mali-G68) + interruptor temporal de Fix A.
#
# Generado por work/make_rt64_textures_patch_1.1.1.py (ver su cabecera para
# el método: upstream por diff mínimo construido, rt64 por git diff
# filtrado por marcador). Rutas relativas a
# ~/workspace/sssv-recompilado-apk/upstream/: aplicar con
#   cd upstream && patch -p1 < ../work/rt64_sssv_mali_textures_1.1.patch
#
# Contenido:
#  Fix A (rt64_state.cpp): la re-evaluación rawTMEM por coordenadas reales
#    se aplica a TODOS los tiles rawTMEM con rango finito (antes solo a los
#    "grandes" por bigTextureCheck, FIXME upstream). Con SSSV_FIX_A_RAWTEM=0
#    vuelve al guarda upstream. La opción sssv_fix_a_rawtmem (default ON,
#    independiente de "Texturas seguras") se publica por entorno desde
#    main.cpp (create_render_context + apply_mali_render_options, en vivo).
#  Fix B (rt64_framebuffer_renderer.cpp): un MISS de caché ya no muestrea
#    el índice 0: en modo compacto (Mali) liga el slot reservado en blanco
#    con rawTMEM=false. El log distingue modo compacto (blank) de modo no
#    compacto (sigue muestreando el índice 0).
#  Fix C (rt64_state.cpp): el log "RT64: tiles:" cuenta solo tiles válidos
#    y detalla el primer tileCopy igual que el primer rawTMEM.
#
# PRERREQUISITO: Fix B usa compactIndex()/compactTextures/
# compactTextureLimit, del camino compacto Mali (otros hunks del diff sin
# commitear de rt64). Este parche se aplica SOBRE el árbol rt64 con el
# resto de cambios Mali ya aplicados, no sobre upstream limpio.
# "Texturas seguras" sigue OFF por defecto (no se toca en este parche).
#
"""

# (ruta relativa a upstream/, [bloques exactos a quitar para el "antes"])
# Cada bloque es texto exacto del fichero actual (la parte añadida por el
# interruptor Fix A); quitarlo deja el fichero en su estado 1.1.
REMOVALS = {
    "include/sssv_config.h": [
        """\n    // 1.1.1 (B8): interruptor temporal de Fix A (re-evaluación rawTMEM por\n    // coordenadas reales). Default ON, independiente de "Texturas seguras".\n    // Se publica a RT64 por entorno (SSSV_FIX_A_RAWTEM) desde main.cpp.\n    bool get_fix_a_rawtmem_enabled();""",
    ],
    "src/game/config.cpp": [
        """\n    // 1.1.1 (B8): interruptor temporal de Fix A (re-evaluación rawTMEM por\n    // coordenadas reales, rt64_state.cpp). Default ON, independiente de\n    // "Texturas seguras" (que sigue OFF y no toca rawTMEM): permite el A/B\n    // en teléfono del fix sin tocar el resto de palancas.\n    constexpr const char* FixARawTMEMOptionId = "sssv_fix_a_rawtmem";""",
        """\n    // 1.1.1 (B8): Fix A, separado de "Texturas seguras" para el A/B.\n    graphics_config.add_bool_option(\n        FixARawTMEMOptionId,\n        "Reevaluar texturas (Fix A)",\n        "Prueba temporal para texturas con rayas: re-evalúa cada textura con su rango real de coordenadas para decidir si de verdad necesita leerse como TMEM cruda. Con esta opción, los sprites pequeños y el HUD que estaban mal clasificados se decodifican como texturas normales; los suelos grandes de verdad siguen como TMEM cruda."\n        "<br />"\n        "<br />"\n        "Apagada, vuelve al comportamiento original (solo se re-evalúan las texturas grandes). Si con la opción apagada las rayas vuelven y encendida se van, el Fix A es el que las cura. Se aplica en cuanto cambias la opción, sin reiniciar.",\n        true\n    );""",
        """\n// 1.1.1 (B8): Fix A ON por defecto (también si la opción aún no existe:\n// instalaciones que vienen de 1.1 sin el ajuste guardado).\nbool get_fix_a_rawtmem_enabled() {\n    try {\n        recomp::config::Config& graphics_config = recompui::config::get_graphics_config();\n        if (!graphics_config.has_option(FixARawTMEMOptionId)) {\n            return true;\n        }\n\n        return std::get<bool>(graphics_config.get_option_value(FixARawTMEMOptionId));\n    }\n    catch (const std::exception&) {\n        return true;\n    }\n}""",
    ],
    "src/main/main.cpp": [
        """\n    // 1.1.1 (B8): último estado publicado del interruptor de Fix A\n    // (sssv_fix_a_rawtmem, default ON). RT64 lo lee por entorno\n    // (SSSV_FIX_A_RAWTEM) en cada workload, así que se publica en vivo.\n    bool lastFixA = true;""",
        """\n        // 1.1.1 (B8): interruptor temporal de Fix A (re-evaluación\n        // rawTMEM por coordenadas reales), default ON, independiente de\n        // "Texturas seguras". Se publica por entorno para RT64 en cada\n        // cambio: con OFF, RT64 vuelve al guarda upstream\n        // (bigTextureCheck) y el A/B en teléfono aísla el fix.\n        {\n            const bool fixA = sssv::get_fix_a_rawtmem_enabled();\n            setenv("SSSV_FIX_A_RAWTEM", fixA ? "1" : "0", 1);\n            if (fixA != lastFixA) {\n                fprintf(stderr, "[SSSV][MALI] fix A rawTMEM %s (re-evaluacion por coordenadas reales).\\n",\n                    fixA ? "ACTIVADO" : "DESACTIVADO");\n                lastFixA = fixA;\n                changed = true;\n            }\n        }""",
        """\n                // 1.1.1 (B8): Fix A también desde el primer workload.\n                setenv("SSSV_FIX_A_RAWTEM", sssv::get_fix_a_rawtmem_enabled() ? "1" : "0", 1);""",
    ],
}

# (ruta en el submódulo rt64, [marcadores de hunk])
RT64_WANTED = [
    ("src/hle/rt64_state.cpp",
     ["Fix A", "Fix C", "SSSV_FIX_A_RAWTEM", "RT64: tiles",
      "#include <atomic>", "#include <cstdio>", "#include <cstdlib>"]),
    ("src/render/rt64_framebuffer_renderer.cpp",
     ["Fix B", "texture cache MISS", "drawing blank", "sampling cache index 0",
      "textureMissing", "#include <atomic>", "#include <cinttypes>", "#include <cstdio>"]),
]


def minimal_diff(rel_path):
    full = UPSTREAM + "/" + rel_path
    new_text = open(full, encoding="utf-8").read()
    old_text = new_text
    for block in REMOVALS[rel_path]:
        if block not in old_text:
            print(f"ERROR: bloque no encontrado en {rel_path}: {block[:80]!r}",
                  file=sys.stderr)
            sys.exit(1)
        old_text = old_text.replace(block, "", 1)
    diff = difflib.unified_diff(
        old_text.splitlines(keepends=True), new_text.splitlines(keepends=True),
        fromfile=f"a/{rel_path}", tofile=f"b/{rel_path}", n=3)
    body = "".join(diff)
    if not body:
        print(f"AVISO: sin diff para {rel_path}", file=sys.stderr)
        return ""
    # unified_diff ya emite ---/+++; solo falta la línea diff --git.
    return f"diff --git a/{rel_path} b/{rel_path}\n" + body


def git_diff_filtered(path, markers):
    r = subprocess.run(["git", "diff", "--", path], cwd=RT64,
                       capture_output=True, text=True)
    if r.returncode != 0:
        print(f"git diff falló en rt64 {path}: {r.stderr}", file=sys.stderr)
        sys.exit(1)
    parts = re.split(r"(?m)^(?=diff --git )", r.stdout)
    out = []
    for part in parts:
        if not part.startswith("diff --git "):
            continue
        m = re.match(r"diff --git a/(\S+) b/(\S+)\n", part)
        if not m:
            continue
        header_end = part.index("@@")
        header, body = part[:header_end], part[header_end:]
        header = header.replace(f"a/{m.group(1)}", f"a/lib/rt64/{m.group(1)}")
        header = header.replace(f"b/{m.group(2)}", f"b/lib/rt64/{m.group(2)}")
        hunks = re.split(r"(?m)^(?=@@ )", body)
        kept = []
        for hunk in hunks:
            if not hunk.startswith("@@"):
                continue
            lines = [ln for ln in hunk.splitlines()
                     if (ln.startswith("+") and not ln.startswith("+++"))
                     or (ln.startswith("-") and not ln.startswith("---"))]
            if any(any(mk in ln for mk in markers) for ln in lines):
                kept.append(hunk)
        if kept:
            out.append(header + "".join(kept))
    return "".join(out)


def main():
    chunks = []
    for rel_path in REMOVALS:
        chunks.append(minimal_diff(rel_path))
    for path, markers in RT64_WANTED:
        kept = git_diff_filtered(path, markers)
        if not kept:
            print(f"AVISO: ningún hunk rt64 para {path}", file=sys.stderr)
        chunks.append(kept)
    with open(OUT, "w", encoding="utf-8") as f:
        f.write(HEADER)
        f.write("".join(chunks))
    print(f"Escrito {OUT}")


if __name__ == "__main__":
    main()
