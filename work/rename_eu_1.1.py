#!/usr/bin/env python3
"""Renombrado EU -> eu_ para SSSV 1.1 (un solo APK USA+EU).

Copia work/rea-eu-100/eu-tree/RecompiledFuncs/ y RecompiledPatches/ a
upstream/RecompiledFuncs_eu/ y upstream/RecompiledPatches_eu/ renombrando
TODOS los simbolos generados EU con prefijo eu_ (N64Recomp no tiene opcion
de prefijo). Sin esto, RECOMP_FUNC (extern inline weak en Clang) haria que
el enlace se quedara silenciosamente con una sola copia por nombre y la
otra region ejecutaria codigo ajeno.

No se renombra (codigo compartido, se compila una vez):
  load_overlays, recomp_get_*, sssv::on_init, osVi*_recomp, aspMain,
  get_rom_name (la copia USA se compila una vez).
Especiales:
  get_entrypoint_address -> eu_get_entrypoint_address (lookup.cpp EU no se
  copia; lookup_eu.cpp la define con el mismo valor 0x80125900).
  sssv_patches_bin(_size) -> sssv_patches_bin_eu(_size).
  sssv_patch_trophy_collision_guard -> ..._guard_eu (hook inyectado en el
  codigo generado EU; su cuerpo vive en trophy_collision_patch_eu.cpp).
Verificacion: tras renombrar, ningun nombre sin prefijo de las listas
queda como palabra en las copias EU (salvo la lista KEEP).
Uso: python3 work/rename_eu_1.1.py
"""
import hashlib
import re
import shutil
import sys
from pathlib import Path

PROJ = Path.home() / "workspace" / "sssv-recompilado-apk"
EU_TREE = PROJ / "work" / "rea-eu-100" / "eu-tree"
OUT_FUNCS = PROJ / "upstream" / "RecompiledFuncs_eu"
OUT_PATCHES = PROJ / "upstream" / "RecompiledPatches_eu"

KEEP = {
    "load_overlays", "aspMain", "get_rom_name",
    "recomp_get_target_aspect_ratio", "recomp_get_draw_distance_mode",
    "recomp_patch_debug_u32", "recomp_get_patch_diag_flags",
    "recomp_entrypoint",  # se renombra via lista; aqui solo evita falsos positivos
}
# Nombres que NUNCA deben renombrarse aunque aparezcan en funcs.h (no estan,
# pero es una red de seguridad): funciones del runtime / recomp_api.
NEVER = {
    "load_overlays", "recomp_get_target_aspect_ratio",
    "recomp_get_draw_distance_mode", "recomp_patch_debug_u32",
    "recomp_get_patch_diag_flags", "osViSetXScale_recomp",
    "osViSetYScale_recomp",
    # 1.1 (fix de enlace 2026-12-05): TODO el resto de *_recomp del runtime
    # (librecomp/ultramodern: ultra_translation.cpp y demas; lista completa
    # en work/runtime_recomp_names.txt). Son funciones compartidas definidas
    # UNA vez en librecomp, identicas para ambas regiones: el codigo EU debe
    # llamar a la version sin prefijo. Si se renombran a eu_*, el enlace
    # falla (undefined symbol) porque nadie las define con ese nombre. Las
    # 14 *_recomp que SI son codigo del juego (memcpy_recomp, sprintf_recomp,
    # __cosf_recomp, ...) NO estan aqui: esas se renombran con normalidad
    # porque el juego las define.
    "__checkHardware_isv_recomp",
    "__checkHardware_kmc_recomp",
    "__checkHardware_msp_recomp",
    "__divdi3_recomp",
    "__f_to_ll_recomp",
    "__ll_div_recomp",
    "__ll_lshift_recomp",
    "__ll_mul_recomp",
    "__ll_to_f_recomp",
    "__osDisableInt_recomp",
    "__osInitialize_common_recomp",
    "__osInitialize_isv_recomp",
    "__osInitialize_kmc_recomp",
    "__osInitialize_msp_recomp",
    "__osMotorAccess_recomp",
    "__osPiGetAccess_recomp",
    "__osPiRelAccess_recomp",
    "__osRdbSend_recomp",
    "__osRestoreInt_recomp",
    "__osSetFpcCsr_recomp",
    "__osSpSetPc_recomp",
    "__udivdi3_recomp",
    "__ull_div_recomp",
    "__ull_rem_recomp",
    "__ull_rshift_recomp",
    "__ull_to_d_recomp",
    "__ull_to_f_recomp",
    "__umoddi3_recomp",
    "isPrintfInit_recomp",
    "is_proutSyncPrintf_recomp",
    "longjmp_recomp",
    "osAiGetLength_recomp",
    "osAiGetStatus_recomp",
    "osAiSetFrequency_recomp",
    "osAiSetNextBuffer_recomp",
    "osCartRomInit_recomp",
    "osContGetQuery_recomp",
    "osContGetReadData_recomp",
    "osContInit_recomp",
    "osContReset_recomp",
    "osContSetCh_recomp",
    "osContStartQuery_recomp",
    "osContStartReadData_recomp",
    "osCreateMesgQueue_recomp",
    "osCreatePiManager_recomp",
    "osCreateThread_recomp",
    "osCreateViManager_recomp",
    "osDestroyThread_recomp",
    "osDpGetStatus_recomp",
    "osDpSetNextBuffer_recomp",
    "osDpSetStatus_recomp",
    "osDriveRomInit_recomp",
    "osEPiRawStartDma_recomp",
    "osEPiReadIo_recomp",
    "osEPiStartDma_recomp",
    "osEepromLongRead_recomp",
    "osEepromLongWrite_recomp",
    "osEepromProbe_recomp",
    "osEepromRead_recomp",
    "osEepromWrite_recomp",
    "osExQueueDisplaylistEvent_recomp",
    "osFlashAllEraseThrough_recomp",
    "osFlashAllErase_recomp",
    "osFlashChange_recomp",
    "osFlashCheckEraseEnd_recomp",
    "osFlashClearStatus_recomp",
    "osFlashInit_recomp",
    "osFlashReadArray_recomp",
    "osFlashReadId_recomp",
    "osFlashReadStatus_recomp",
    "osFlashSectorEraseThrough_recomp",
    "osFlashSectorErase_recomp",
    "osFlashWriteArray_recomp",
    "osFlashWriteBuffer_recomp",
    "osGetCount_recomp",
    "osGetMemSize_recomp",
    "osGetThreadId_recomp",
    "osGetThreadPri_recomp",
    "osGetTime_recomp",
    "osInitialize_recomp",
    "osInvalDCache_recomp",
    "osInvalICache_recomp",
    "osJamMesg_recomp",
    "osMotorInit_recomp",
    "osMotorStart_recomp",
    "osMotorStop_recomp",
    "osPfsAllocateFile_recomp",
    "osPfsChecker_recomp",
    "osPfsDeleteFile_recomp",
    "osPfsFileState_recomp",
    "osPfsFindFile_recomp",
    "osPfsFreeBlocks_recomp",
    "osPfsInitPak_recomp",
    "osPfsNumFiles_recomp",
    "osPfsReadWriteFile_recomp",
    "osPfsRepairId_recomp",
    "osPiGetStatus_recomp",
    "osPiRawStartDma_recomp",
    "osPiStartDma_recomp",
    "osRecvMesg_recomp",
    "osSendMesg_recomp",
    "osSetCount_recomp",
    "osSetEventMesg_recomp",
    "osSetIntMask_recomp",
    "osSetThreadPri_recomp",
    "osSetTime_recomp",
    "osSetTimer_recomp",
    "osSpTaskLoad_recomp",
    "osSpTaskStartGo_recomp",
    "osSpTaskYield_recomp",
    "osSpTaskYielded_recomp",
    "osStartThread_recomp",
    "osStopThread_recomp",
    "osStopTimer_recomp",
    "osUnmapTLBAll_recomp",
    "osViBlack_recomp",
    "osViGetCurrentFramebuffer_recomp",
    "osViGetNextFramebuffer_recomp",
    "osViRepeatLine_recomp",
    "osViSetEvent_recomp",
    "osViSetMode_recomp",
    "osViSetSpecialFeatures_recomp",
    "osViSetXScale_recomp",
    "osViSetYScale_recomp",
    "osViSwapBuffer_recomp",
    "osVirtualToPhysical_recomp",
    "osVoiceCheckWord_recomp",
    "osVoiceClearDictionary_recomp",
    "osVoiceControlGain_recomp",
    "osVoiceGetReadData_recomp",
    "osVoiceInit_recomp",
    "osVoiceMaskDictionary_recomp",
    "osVoiceSetWord_recomp",
    "osVoiceStartReadData_recomp",
    "osVoiceStopReadData_recomp",
    "osWritebackDCacheAll_recomp",
    "osWritebackDCache_recomp",
    "osYieldThread_recomp",
    "setjmp_recomp",
}

DECL_RE = re.compile(r"^void\s+([A-Za-z_][A-Za-z0-9_]*)\s*\(", re.M)
DEF_RE = re.compile(r"RECOMP_FUNC\s+void\s+([A-Za-z_][A-Za-z0-9_]*)\s*\(", re.M)


def parse_names(header: Path) -> set:
    return set(DECL_RE.findall(header.read_text()))


def defined_names(c_files) -> set:
    out = set()
    for f in c_files:
        out |= set(DEF_RE.findall(f.read_text(errors="replace")))
    return out


def sha256(p: Path) -> str:
    return hashlib.sha256(p.read_bytes()).hexdigest()


def main() -> int:
    eu_funcs_h = EU_TREE / "RecompiledFuncs" / "funcs.h"
    eu_patch_h = EU_TREE / "RecompiledPatches" / "funcs.h"
    game_names = parse_names(eu_funcs_h)
    patch_names = parse_names(eu_patch_h)
    print(f"game funcs EU (funcs.h): {len(game_names)}")
    print(f"patch funcs EU (funcs.h): {len(patch_names)}")
    overlap = game_names & patch_names
    print(f"solape game/patch: {len(overlap)} {sorted(overlap)[:5]}")

    eu_c = sorted((EU_TREE / "RecompiledFuncs").glob("funcs_*.c"))
    eu_p_c = [EU_TREE / "RecompiledPatches" / "patches.c"]
    defined_game = defined_names(eu_c)
    defined_patch = defined_names(eu_p_c)
    print(f"definidas en funcs_*.c: {len(defined_game)}; fuera de funcs.h: "
          f"{sorted(defined_game - game_names)[:10]}")
    print(f"definidas en patches.c: {len(defined_patch)}; fuera de funcs.h: "
          f"{sorted(defined_patch - patch_names)[:10]}")
    game_names |= defined_game
    patch_names |= defined_patch
    rename = (game_names | patch_names) - NEVER
    print(f"total a renombrar: {len(rename)}")
    bad = rename & NEVER
    assert not bad, f"en NEVER: {bad}"
    # get_entrypoint_address no esta en funcs.h; va aparte.
    assert "get_entrypoint_address" not in rename

    specials = {
        "get_entrypoint_address": "eu_get_entrypoint_address",
        "sssv_patches_bin_size": "sssv_patches_bin_eu_size",
        "sssv_patches_bin": "sssv_patches_bin_eu",
        "sssv_patch_trophy_collision_guard": "sssv_patch_trophy_collision_guard_eu",
    }
    # Orden: nombres mas largos primero para no pisar prefijos
    # (patches_bin_size antes que patches_bin).
    rename_map = {n: "eu_" + n for n in rename}
    rename_map.update(specials)
    ordered = sorted(rename_map, key=len, reverse=True)
    pattern = re.compile(r"\b(" + "|".join(re.escape(n) for n in ordered) + r")\b")

    def rename_text(text: str) -> tuple[str, int]:
        count = [0]

        def sub(m):
            count[0] += 1
            return rename_map[m.group(1)]

        return pattern.sub(sub, text), count[0]

    # Copiar y renombrar.
    for out in (OUT_FUNCS, OUT_PATCHES):
        if out.exists():
            shutil.rmtree(out)
        out.mkdir(parents=True)

    total_files, total_subs = 0, 0
    sources = []
    for src_dir, out_dir, skip in (
        (EU_TREE / "RecompiledFuncs", OUT_FUNCS, {"lookup.cpp", "inputs.sha256"}),
        (EU_TREE / "RecompiledPatches", OUT_PATCHES, set()),
    ):
        for src in sorted(src_dir.iterdir()):
            if not src.is_file() or src.name in skip:
                continue
            sources.append(src)
            text = src.read_text(errors="replace")
            new_text, n = rename_text(text)
            (out_dir / src.name).write_text(new_text)
            total_files += 1
            total_subs += n
            print(f"  {src.name}: {n} sustituciones")

    # lookup_eu.cpp: solo get_entrypoint_address (get_rom_name es la copia USA).
    (OUT_FUNCS / "lookup_eu.cpp").write_text(
        '#include "recomp.h"\n\n'
        '// EU: mismo entrypoint que USA (0x80125900); get_rom_name() es la\n'
        '// copia USA, que se compila una sola vez (archivos identicos).\n'
        'gpr eu_get_entrypoint_address() { return (gpr)(int32_t)0x80125900u; }\n'
    )
    print(f"archivos: {total_files}, sustituciones totales: {total_subs}")

    # Verificacion: ningun nombre original queda como palabra en las copias.
    leftovers = []
    check_names = sorted(rename | set(specials))
    check_pat = re.compile(r"\b(" + "|".join(re.escape(n) for n in check_names) + r")\b")
    for out in (OUT_FUNCS, OUT_PATCHES):
        for f in sorted(out.iterdir()):
            if f.suffix not in (".c", ".h", ".inl"):
                continue
            for i, line in enumerate(f.read_text(errors="replace").splitlines(), 1):
                m = check_pat.search(line)
                if m:
                    leftovers.append(f"{f.name}:{i}: {m.group(1)}")
    if leftovers:
        print(f"ERROR: quedan {len(leftovers)} nombres sin renombrar:")
        for l in leftovers[:40]:
            print("  " + l)
        return 1
    print("verificacion: 0 nombres originales restantes en las copias EU")

    # Stamp de procedencia.
    stamp = []
    for src in sources:
        stamp.append(f"{sha256(src)}  {src.relative_to(PROJ)}\n")
    (OUT_FUNCS / "RENAMED_FROM").write_text(
        "Copias EU renombradas con prefijo eu_ por work/rename_eu_1.1.py\n"
        "Origen: work/rea-eu-100/eu-tree/ (no se toco el original).\n" + "".join(stamp)
    )
    (OUT_PATCHES / "RENAMED_FROM").write_text(
        "Copias EU renombradas con prefijo eu_ por work/rename_eu_1.1.py\n" + "".join(stamp)
    )
    print("OK: RecompiledFuncs_eu + RecompiledPatches_eu listos")
    return 0


if __name__ == "__main__":
    sys.exit(main())
