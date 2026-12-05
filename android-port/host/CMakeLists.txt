# CMakeLists.txt — SSSV: Recompiled, Android port (Mali v0.1)
#
# ADAPTATION of the donor's host/CMakeLists.txt pattern (Conker fork, Android
# 0.2.16). This file is ANDROID-ONLY and does NOT replace the upstream desktop
# build: the desktop build is still the upstream repo's root CMakeLists.txt.
#
# What this file assumes is STAGED before configuring (the build agent stages
# it; nothing here downloads anything):
#   <REPO_ROOT>/  = the SSSV upstream checkout (~/workspace/sssv-recompilado-apk/upstream)
#     sssv.us.toml, aspMain.toml, patches.toml, patches/, src/, include/, assets/,
#     lib/rt64, lib/N64ModernRuntime, lib/RecompFrontend, lib/CellenseresSDK,
#     SSSVRecompSyms/, RecompiledFuncs/ + RecompiledPatches/ (generated on the
#     host with the user's own sssv.us.z64 ROM — NEVER in the APK, NEVER here).
#   <REPO_ROOT>/tools/SDL2        (staged from the donor's SDL2 submodule checkout)
#   <REPO_ROOT>/tools/freetype    (staged from the donor's FreeType submodule checkout)
#   <ANDROID_PORT>/staged-assets  (copy of upstream assets/ for the APK; the donor's
#                                  host/assets must NOT be used — it is Conker art)
#
# What this file deliberately does NOT list (no SSSV equivalent exists yet —
# see ADAPTACION_ANDROID.md §6, do not invent it):
#   donor host sources: widescreen.cpp, interpolation.cpp, look_aim.cpp,
#   mouse_camera.cpp, render_fixes.cpp, ultra_extras.cpp, mod_api.cpp,
#   rom_versions.cpp, overlays.cpp, null_renderer.cpp, conker_config.cpp,
#   frontend.cpp, audio_output.cpp. Their SSSV counterparts are the upstream
#   src/main/*.cpp + src/game/*.cpp below, plus the Android glue in
#   src/sssv_android_frontend.cpp (attach touch controller, apply pending
#   PauseMenu options, register android_* config options, parse --data/--rom).
#
# Android specifics kept from the donor pattern (all verified in the donor build):
#   - SHARED library libSssvRecomp.so (SDLActivity loads it; desktop builds an
#     executable instead — this file only builds the library).
#   - SDL2 + FreeType from source (submodules above), NOT from the system.
#   - nfd stub for Android (host/src/android/nfd_android.cpp): NFD has no
#     Android backend; the ROM picker is SAF in MainActivity (ACTION_OPEN_DOCUMENT).
#     The in-game NFD calls (Load ROM, install mods) return NFD_CANCEL until the
#     host wires them to SAF — same limitation as the donor.
#   - 16K page size on arm64-v8a: -Wl,-z,max-page-size=16384 (Android 15+ 16K devices).
#   - DXC runs on the BUILD machine: DXC_ARCH from CMAKE_HOST_SYSTEM_PROCESSOR,
#     never CMAKE_SYSTEM_PROCESSOR (aarch64 target would pick the arm64 DXC binary
#     and die with "Exec format error" — the donor hit this at 92% of its build).
#   - FILE_TO_C as a CMake script when cross-compiling.
#   - X11 is NOT linked on Android: the Linux-desktop X11/Xrandr path (and the
#     NFD portal) lives only in the non-ANDROID branch of the upstream/RecompFrontend
#     build. If RecompFrontend's CMake pulls X11 unconditionally, that is a
#     RecompFrontend patch the build agent must add — see ADAPTACION_ANDROID.md §6.
#   - No Gradle: this CMake is driven directly by the NDK toolchain file
#     (see build/package_apk_sssv_v01.sh for the packaging half).
#   - No INTERNET, no Turnip, no driver downloads: only the system's Vulkan
#     driver (volkInitialize in plume).

cmake_minimum_required(VERSION 3.20)

# SSSV: Recompiled — Space Station Silicon Valley (USA 1.0).
# program_id "SSSVRecompiled", game_id sssv.n64.us.1.0, save Eep4k,
# rom_hash 0x912A068AADB0D0C5 (upstream src/main/main.cpp, supported_games[]).
project(SssvRecomp C CXX)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED True)
set(CMAKE_CXX_EXTENSIONS OFF)
set(CMAKE_C_STANDARD 11)

# Upstream root CMakeLists.txt line 43 sets this globally: rt64's shared
# HLSL headers (rt64_hlsl.h, rt64_color_combiner.h) only define their CPU
# types (hlslpp float4, select, ...) under HLSL_CPU. Without it, any target
# including them — CellenseresSDK's launcher_model3d.cpp first — fails to
# compile. (Donor pattern: same definition on its main target.)
add_compile_definitions(HLSL_CPU)

# OFF builds a headless host (null renderer, no input or sound), for tests.
option(SSSV_RT64 "Render with RT64 in an SDL window" ON)

# Layout: this file lives in <ANDROID_PORT>/host/; the game repo root is staged
# next to it by the build agent (see the header). REPO_ROOT is overridable so a
# different checkout can be used without editing this file.
set(REPO_ROOT "${CMAKE_CURRENT_SOURCE_DIR}/../../upstream" CACHE PATH "SSSV upstream checkout (sssv.us.toml, src/, lib/, assets/)")
set(RT64_DIR "${REPO_ROOT}/lib/rt64")
set(N64MR_DIR "${REPO_ROOT}/lib/N64ModernRuntime")
set(FRONTEND_DIR "${REPO_ROOT}/lib/RecompFrontend")

if(NOT EXISTS "${REPO_ROOT}/sssv.us.toml")
    message(FATAL_ERROR "SSSV upstream checkout not found at REPO_ROOT=${REPO_ROOT}: expected sssv.us.toml there (clone Cellenseres/SSSV_Recomp, init submodules, generate RecompiledFuncs/ with the user's ROM first).")
endif()

add_subdirectory("${N64MR_DIR}" "${CMAKE_CURRENT_BINARY_DIR}/N64ModernRuntime")

# The recompiled game code. Generated on the host with N64Recomp from sssv.us.toml
# (+ RSPRecomp from aspMain.toml, + patches.toml); the stamp records the inputs
# that shape it, and the build stops if any changed since generation, so it never
# quietly uses stale code. (Donor equivalent: conker.toml + code_rewrites.txt +
# audio_ucode.toml — all Conker-specific, NOT reused.)
set(RECOMP_INPUTS sssv.us.toml aspMain.toml patches.toml SSSVRecompSyms/sssv.us.syms.toml)
set(RECOMP_STAMP "${REPO_ROOT}/RecompiledFuncs/inputs.sha256")
if (NOT EXISTS "${RECOMP_STAMP}")
    message(FATAL_ERROR "RecompiledFuncs/ is missing or predates input tracking: generate it on the host first (N64Recomp sssv.us.toml + RSPRecomp aspMain.toml with the user's sssv.us.z64 ROM), or run the upstream build steps.")
endif()
file(READ "${RECOMP_STAMP}" RECOMP_STAMP_TEXT)
set(RECOMP_EXPECTED "")
foreach(input ${RECOMP_INPUTS})
    file(READ "${REPO_ROOT}/${input}" input_text)
    string(REPLACE "\r" "" input_text "${input_text}")
    string(SHA256 input_hash "${input_text}")
    string(APPEND RECOMP_EXPECTED "${input_hash} ${input}\n")
    set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS "${REPO_ROOT}/${input}")
endforeach()
set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS "${RECOMP_STAMP}")
if (NOT RECOMP_STAMP_TEXT STREQUAL RECOMP_EXPECTED)
    message(FATAL_ERROR "RecompiledFuncs/ is out of date (${RECOMP_INPUTS} changed since it was generated): regenerate it, then build again.")
endif()
file(GLOB RECOMPILED_FUNCS CONFIGURE_DEPENDS "${REPO_ROOT}/RecompiledFuncs/funcs_*.c" "${REPO_ROOT}/RecompiledFuncs/*.cpp")
add_library(RecompiledFuncs STATIC ${RECOMPILED_FUNCS})
# Same definitions as the upstream desktop build (CMakeLists.txt):
# the VI scale functions are renamed in the recompiled code.
target_compile_definitions(RecompiledFuncs PRIVATE
    osViSetXScale_recomp=sssv_osViSetXScale_recomp
    osViSetYScale_recomp=sssv_osViSetYScale_recomp
)
target_include_directories(RecompiledFuncs PRIVATE
    "${REPO_ROOT}/include"
    "${N64MR_DIR}/ultramodern/include"
    "${N64MR_DIR}/librecomp/include"
    "${N64MR_DIR}/N64Recomp/include"
    "${REPO_ROOT}/RecompiledFuncs"
)
if (MSVC)
    target_compile_options(RecompiledFuncs PRIVATE /W0 /bigobj /FIsetjmp.h)
else()
    target_compile_options(RecompiledFuncs PRIVATE
        -include setjmp.h
        -Wno-implicit-function-declaration
        -Wno-unused-label
        -Wno-unused-variable
        -Wno-unused-but-set-variable
        -fno-strict-aliasing
    )
endif()

# The recompiled game patches (generated on the host from patches/*.c with
# the MIPS toolchain + N64Recomp; see RecompiledPatches/). Upstream links
# this as PatchesLib; the Android build only compiles it.
if (NOT EXISTS "${REPO_ROOT}/RecompiledPatches/patches.c")
    message(FATAL_ERROR "RecompiledPatches/ is missing: generate it on the host first (patches/Makefile with mips64-elf-gcc, then N64Recomp patches.toml + fix_generated_patch_calls.cmake + file_to_c for patches.bin).")
endif()
add_library(PatchesLib STATIC
    "${REPO_ROOT}/RecompiledPatches/patches.c"
    "${REPO_ROOT}/RecompiledPatches/patches_bin.c"
)
target_compile_options(PatchesLib PRIVATE
    -fno-strict-aliasing
    -Wno-unused-variable
    -Wno-implicit-function-declaration
)
target_include_directories(PatchesLib PRIVATE
    "${REPO_ROOT}/include"
    "${N64MR_DIR}/ultramodern/include"
    "${N64MR_DIR}/librecomp/include"
    "${N64MR_DIR}/N64Recomp/include"
)

# 1.1 (UN SOLO APK USA+EU): el código generado EU, renombrado con prefijo
# eu_ por work/rename_eu_1.1.py (ver RecompiledFuncs_eu/RENAMED_FROM).
# Sin renombrar, RECOMP_FUNC (extern inline weak en Clang) haría que el
# enlace se quedara silenciosamente con una sola copia por nombre y la
# otra región ejecutaría código ajeno. lookup.cpp y aspMain.cpp NO se
# duplican: son byte a byte idénticos y se compila la copia USA una vez.
if (NOT EXISTS "${REPO_ROOT}/RecompiledFuncs_eu/funcs.h")
    message(FATAL_ERROR "RecompiledFuncs_eu/ is missing: run work/rename_eu_1.1.py first (it copies + renames the EU tree).")
endif()
if (NOT EXISTS "${REPO_ROOT}/RecompiledPatches_eu/patches.c")
    message(FATAL_ERROR "RecompiledPatches_eu/ is missing: run work/rename_eu_1.1.py first.")
endif()
file(GLOB RECOMPILED_FUNCS_EU CONFIGURE_DEPENDS "${REPO_ROOT}/RecompiledFuncs_eu/funcs_*.c" "${REPO_ROOT}/RecompiledFuncs_eu/lookup_eu.cpp")
add_library(RecompiledFuncsEU STATIC ${RECOMPILED_FUNCS_EU})
target_compile_definitions(RecompiledFuncsEU PRIVATE
    osViSetXScale_recomp=sssv_osViSetXScale_recomp
    osViSetYScale_recomp=sssv_osViSetYScale_recomp
)
target_include_directories(RecompiledFuncsEU PRIVATE
    "${REPO_ROOT}/include"
    "${N64MR_DIR}/ultramodern/include"
    "${N64MR_DIR}/librecomp/include"
    "${N64MR_DIR}/N64Recomp/include"
    "${REPO_ROOT}/RecompiledFuncs_eu"
)
if (MSVC)
    target_compile_options(RecompiledFuncsEU PRIVATE /W0 /bigobj /FIsetjmp.h)
else()
    target_compile_options(RecompiledFuncsEU PRIVATE
        -include setjmp.h
        -Wno-implicit-function-declaration
        -Wno-unused-label
        -Wno-unused-variable
        -Wno-unused-but-set-variable
        -fno-strict-aliasing
    )
endif()
add_library(PatchesLibEU STATIC
    "${REPO_ROOT}/RecompiledPatches_eu/patches.c"
    "${REPO_ROOT}/RecompiledPatches_eu/patches_bin.c"
)
target_compile_options(PatchesLibEU PRIVATE
    -fno-strict-aliasing
    -Wno-unused-variable
    -Wno-implicit-function-declaration
)
target_include_directories(PatchesLibEU PRIVATE
    "${REPO_ROOT}/include"
    "${N64MR_DIR}/ultramodern/include"
    "${N64MR_DIR}/librecomp/include"
    "${N64MR_DIR}/N64Recomp/include"
    "${REPO_ROOT}/RecompiledPatches_eu"
)
# 1.1: los registros por región van en librerías propias y separadas:
# register_overlays_eu.cpp incluye RecompiledFuncs_eu/recomp_overlays.inl
# (su "funcs.h" es la EU) y register_patches_eu.cpp incluye
# RecompiledPatches_eu/recomp_overlays.inl (su "funcs.h" es la de parches
# EU). Con un solo include path, uno de los dos resolvería mal.
add_library(SssvOverlaysEU STATIC "${REPO_ROOT}/src/main/register_overlays_eu.cpp")
target_include_directories(SssvOverlaysEU PRIVATE
    "${REPO_ROOT}/RecompiledFuncs_eu"
    "${REPO_ROOT}/include"
    "${REPO_ROOT}/src/main"
    "${CMAKE_CURRENT_SOURCE_DIR}/src"
    "${N64MR_DIR}/ultramodern/include"
    "${N64MR_DIR}/librecomp/include"
    "${N64MR_DIR}/N64Recomp/include"
    "${N64MR_DIR}/thirdparty/sse2neon"
    "${N64MR_DIR}/thirdparty/concurrentqueue"
    "${N64MR_DIR}/thirdparty"
    "${RT64_DIR}/src/contrib/dxc/inc"
    "${RT64_DIR}/src/rhi"
    "${RT64_DIR}/src/render"
    "${FRONTEND_DIR}/recompinput/include"
    "${FRONTEND_DIR}/recompui/include"
    "${FRONTEND_DIR}/recompui/src"
    "${CMAKE_CURRENT_BINARY_DIR}"
)
add_library(SssvPatchesEU STATIC "${REPO_ROOT}/src/main/register_patches_eu.cpp")
target_include_directories(SssvPatchesEU PRIVATE
    "${REPO_ROOT}/RecompiledPatches_eu"
    "${REPO_ROOT}/include"
    "${REPO_ROOT}/src/main"
    "${CMAKE_CURRENT_SOURCE_DIR}/src"
    "${N64MR_DIR}/ultramodern/include"
    "${N64MR_DIR}/librecomp/include"
    "${N64MR_DIR}/N64Recomp/include"
    "${N64MR_DIR}/thirdparty/sse2neon"
    "${N64MR_DIR}/thirdparty/concurrentqueue"
    "${N64MR_DIR}/thirdparty"
    "${RT64_DIR}/src/contrib/dxc/inc"
    "${RT64_DIR}/src/rhi"
    "${RT64_DIR}/src/render"
    "${FRONTEND_DIR}/recompinput/include"
    "${FRONTEND_DIR}/recompui/include"
    "${FRONTEND_DIR}/recompui/src"
    "${CMAKE_CURRENT_BINARY_DIR}"
)

if (ANDROID)
    # A library for the app in app/ to load (libSssvRecomp.so). With RT64, SDL's
    # SDLActivity calls SDL_main() in upstream src/main/main.cpp (renamed from
    # main() by <SDL_main.h> on Android — see the note in
    # src/sssv_android_frontend.h); the headless build is started
    # through src/android_main.cpp, which also sends the output to logcat.
    add_library(SssvRecomp SHARED src/android_main.cpp)
    target_link_libraries(SssvRecomp PRIVATE log android)

    # No custom GPU drivers in this build: only the system's Vulkan driver
    # (volkInitialize in plume). The 16K page size is applied to the main
    # library below instead of the removed driver targets.
    if (ANDROID_ABI STREQUAL "arm64-v8a")
        target_link_options(SssvRecomp PRIVATE "-Wl,-z,max-page-size=16384")
    endif()
else()
    message(FATAL_ERROR "This CMakeLists.txt is the Android adaptation only. For desktop, use the upstream repo's root CMakeLists.txt.")
endif()

# SSSV host sources, staged from the upstream checkout (NOT the donor's
# host/src/*.cpp — none of those exist for SSSV). main.cpp is renamed to
# SDL_main by <SDL_main.h> on Android (see the __ANDROID__ block at the top
# of upstream src/main/main.cpp); sssv_android_frontend.cpp wires the
# Android app around it (data dir, ROM selection, touch controls).
target_sources(SssvRecomp PRIVATE
    src/sssv_android_frontend.cpp
    "${REPO_ROOT}/src/main/main.cpp"
    "${REPO_ROOT}/src/main/register_overlays.cpp"
    "${REPO_ROOT}/src/main/register_patches.cpp"
    "${REPO_ROOT}/src/main/register_region.cpp"
    "${REPO_ROOT}/src/main/theme.cpp"
    "${REPO_ROOT}/src/main/launcher_animation.cpp"
    "${REPO_ROOT}/src/game/config.cpp"
    "${REPO_ROOT}/src/game/recomp_api.cpp"
    "${REPO_ROOT}/src/game/sssv_log.cpp"
    "${REPO_ROOT}/src/game/trophy_collision_patch.cpp"
    "${REPO_ROOT}/src/game/trophy_collision_patch_eu.cpp"
    # The audio microcode, recompiled by RSPRecomp (aspMain.toml; rsp/aspMain.cpp
    # is committed in upstream, unlike the generated RecompiledFuncs/).
    "${REPO_ROOT}/rsp/aspMain.cpp"
)
target_include_directories(SssvRecomp PRIVATE
    "${CMAKE_CURRENT_SOURCE_DIR}/src"
    "${N64MR_DIR}/N64Recomp/include"
    "${REPO_ROOT}/RecompiledFuncs"
    "${REPO_ROOT}/include"
    "${REPO_ROOT}/src/main"
    "${N64MR_DIR}/thirdparty/sse2neon"
    "${RT64_DIR}/src/contrib/dxc/inc"
    "${RT64_DIR}/src/rhi"
    "${RT64_DIR}/src/render"
    "${FRONTEND_DIR}/recompinput/include"
    "${FRONTEND_DIR}/recompui/include"
    "${FRONTEND_DIR}/recompui/src"
    "${CMAKE_CURRENT_BINARY_DIR}"
)
# Same options as the upstream desktop build on non-x86_64.
target_compile_options(SssvRecomp PRIVATE -fno-strict-aliasing -fms-extensions)
target_link_libraries(SssvRecomp PRIVATE PatchesLib RecompiledFuncs PatchesLibEU RecompiledFuncsEU SssvOverlaysEU SssvPatchesEU librecomp ultramodern)

if (SSSV_RT64)
    set(RT64_STATIC ON CACHE BOOL "" FORCE)
    # RT64 only needs zstd's library. Its programs also copy man pages with a shell
    # command that breaks on a path with an apostrophe.
    set(ZSTD_BUILD_PROGRAMS OFF CACHE BOOL "" FORCE)
    if (ANDROID)
        # SDL2 from source (staged tools/SDL2), as the shared library SDLActivity loads.
        if (NOT EXISTS "${REPO_ROOT}/tools/SDL2/CMakeLists.txt")
            message(FATAL_ERROR "Staged SDL2 not found at ${REPO_ROOT}/tools/SDL2: stage the donor's SDL2 submodule checkout there first (upstream SSSV does not vendor SDL2).")
        endif()
        set(SDL_SHARED ON CACHE BOOL "" FORCE)
        set(SDL_STATIC OFF CACHE BOOL "" FORCE)
        set(SDL_TEST OFF CACHE BOOL "" FORCE)
        add_subdirectory("${REPO_ROOT}/tools/SDL2" "${CMAKE_CURRENT_BINARY_DIR}/SDL2")
        # Both <SDL.h> and <SDL2/SDL.h>: SDL's build copies its headers into include/SDL2.
        set(SDL2_INCLUDE_DIRS "${REPO_ROOT}/tools/SDL2/include" "${CMAKE_CURRENT_BINARY_DIR}/SDL2/include")
        # zstd's dictionary builder needs qsort_r, which Android lacks; RT64 doesn't use it.
        set(ZSTD_BUILD_DICTBUILDER OFF CACHE BOOL "" FORCE)
        set(SDL2_LIBRARIES SDL2::SDL2)
        # FreeType from source (staged tools/freetype) for RmlUi, found by its find_package(Freetype).
        if (NOT EXISTS "${REPO_ROOT}/tools/freetype/CMakeLists.txt")
            message(FATAL_ERROR "Staged FreeType not found at ${REPO_ROOT}/tools/freetype: stage the donor's FreeType submodule checkout there first (upstream SSSV uses the system FreeType on Linux).")
        endif()
        foreach(option FT_DISABLE_ZLIB FT_DISABLE_BZIP2 FT_DISABLE_PNG FT_DISABLE_HARFBUZZ FT_DISABLE_BROTLI)
            set(${option} ON CACHE BOOL "" FORCE)
        endforeach()
        add_subdirectory("${REPO_ROOT}/tools/freetype" "${CMAKE_CURRENT_BINARY_DIR}/freetype" EXCLUDE_FROM_ALL)
        add_library(Freetype::Freetype ALIAS freetype)
        set(FREETYPE_LIBRARY freetype CACHE STRING "" FORCE)
        set(FREETYPE_INCLUDE_DIR_ft2build "${REPO_ROOT}/tools/freetype/include" CACHE PATH "" FORCE)
        set(FREETYPE_INCLUDE_DIR_freetype2 "${REPO_ROOT}/tools/freetype/include" CACHE PATH "" FORCE)
        # Android has no native file dialog: RT64 and RecompFrontend get this nfd instead.
        add_library(nfd STATIC src/android/nfd_android.cpp)
        target_include_directories(nfd PUBLIC "${RT64_DIR}/src/contrib/nativefiledialog-extended/src/include")
        # RT64 renders with Vulkan into the SDL window's ANativeWindow (plume's Android path).
        # NOTE: RT64_SDL_WINDOW_VULKAN is deliberately NOT set on Android (donor pattern).
    endif()
    add_subdirectory("${RT64_DIR}" "${CMAKE_CURRENT_BINARY_DIR}/rt64")

    # RecompFrontend: the launcher, config and mod menus (recompui, on RmlUi) and
    # remappable input (recompinput). On Android it takes its headers from
    # SDL2_INCLUDE_DIRS (same as the donor); the system-SDL2 find_package branch
    # is desktop-only. X11: see the header — nothing X11 is linked on Android.
    set(RECOMP_FRONTEND_N64MODERNRUNTIME_PATH "${N64MR_DIR}")
    set(RECOMP_FRONTEND_RT64_PATH "${RT64_DIR}")
    # recompui compiles its shaders with rt64's build_*_shader functions, which use
    # these variables from rt64's own directory scope: repeat them here.
    set(DXC_COMMON_OPTS "-I${RT64_DIR}/src")
    set(DXC_DXIL_OPTS "-Wno-ignored-attributes")
    set(DXC_SPV_OPTS "-spirv" "-fspv-target-env=vulkan1.0" "-fvk-use-dx-layout")
    set(DXC_PS_OPTS "${DXC_COMMON_OPTS}" "-E" "PSMain" "-T ps_6_0" "-D DYNAMIC_RENDER_PARAMS")
    set(DXC_VS_OPTS "${DXC_COMMON_OPTS}" "-E" "VSMain" "-T vs_6_0" "-D DYNAMIC_RENDER_PARAMS" "-fvk-invert-y")
    # DXC runs on the BUILD machine (it compiles the shaders), so its architecture
    # is the host's, not the target's: when cross-compiling for Android/arm64 from
    # an x86_64 host, CMAKE_SYSTEM_PROCESSOR is aarch64 and would wrongly pick the
    # arm64 DXC binary (Exec format error). Fixed in the donor build (Mali v0.1);
    # kept here verbatim — it is the single most important Android CMake detail.
    if (CMAKE_HOST_SYSTEM_PROCESSOR MATCHES "x86_64|AMD64")
        set(DXC_ARCH x64)
    else()
        set(DXC_ARCH arm64)
    endif()
    # rt64's shader functions also run file_to_c: a CMake script when cross-compiling
    # (as rt64's CMakeLists.txt sets it), the program otherwise.
    if (CMAKE_CROSSCOMPILING)
        set(FILE_TO_C "${CMAKE_COMMAND}" -P "${RT64_DIR}/src/tools/file_to_c/file_to_c.cmake")
        set(FILE_TO_C_DEPENDS "${RT64_DIR}/src/tools/file_to_c/file_to_c.cmake")
    else()
        set(FILE_TO_C file_to_c)
        set(FILE_TO_C_DEPENDS file_to_c)
    endif()
    if (CMAKE_CROSSCOMPILING AND CMAKE_HOST_WIN32)
        # Android from Windows: DXC runs on the build machine.
        set(DXC "${RT64_DIR}/src/contrib/dxc/bin/x64/dxc.exe")
    elseif (WIN32)
        set(DXC "${RT64_DIR}/src/contrib/dxc/bin/x64/dxc.exe")
    elseif (APPLE)
        # recompui's shaders also go through spirv_cross_msl (rt64's target) and xcrun metal.
        set(DXC "DYLD_LIBRARY_PATH=${RT64_DIR}/src/contrib/dxc/lib/${DXC_ARCH}" "${RT64_DIR}/src/contrib/dxc/bin/${DXC_ARCH}/dxc-macos")
    else()
        set(DXC "LD_LIBRARY_PATH=${RT64_DIR}/src/contrib/dxc/lib/${DXC_ARCH}" "${RT64_DIR}/src/contrib/dxc/bin/${DXC_ARCH}/dxc-linux")
    endif()
    add_subdirectory("${FRONTEND_DIR}" "${CMAKE_CURRENT_BINARY_DIR}/RecompFrontend")
    target_link_libraries(SssvRecomp PRIVATE recompui recompinput nfd)

    # CellenseresSDK (launcher 3D model + music; in-repo, not a submodule).
    # It resolves its paths against ${PROJECT_SOURCE_DIR} and its shader paths
    # relative to the upstream repo root, and its build_*_shader calls need the
    # DXC variables set above — so evaluate it with PROJECT_SOURCE_DIR pointed
    # at REPO_ROOT, then restore it. Its own include dirs also used that
    # variable, so add the real ones afterwards.
    set(_SSSV_SAVED_PROJECT_SOURCE_DIR "${PROJECT_SOURCE_DIR}")
    set(PROJECT_SOURCE_DIR "${REPO_ROOT}")
    add_subdirectory("${REPO_ROOT}/lib/CellenseresSDK" "${CMAKE_CURRENT_BINARY_DIR}/CellenseresSDK")
    set(PROJECT_SOURCE_DIR "${_SSSV_SAVED_PROJECT_SOURCE_DIR}")
    target_include_directories(cellenseres_sdk PRIVATE
        "${RT64_DIR}/src"
        "${RT64_DIR}/src/rhi"
        "${RT64_DIR}/src/render"
        "${RT64_DIR}/src/contrib"
        "${RT64_DIR}/src/contrib/plume"
        "${RT64_DIR}/src/contrib/plume/contrib/volk"
        "${RT64_DIR}/src/contrib/plume/contrib/VulkanMemoryAllocator/include"
        "${RT64_DIR}/src/contrib/plume/contrib/Vulkan-Headers/include"
        "${RT64_DIR}/src/contrib/plume/contrib/D3D12MemoryAllocator/include"
        "${RT64_DIR}/src/contrib/hlslpp/include"
        "${FRONTEND_DIR}/recompui/include"
        "${FRONTEND_DIR}/recompui/lib/RmlUi/Include"
        "${FRONTEND_DIR}/recompui/src"
        "${FRONTEND_DIR}/recompinput/include"
        "${FRONTEND_DIR}/lib/GamepadMotionHelpers"
        "${N64MR_DIR}/librecomp/include"
        "${N64MR_DIR}/N64Recomp/include"
        "${N64MR_DIR}/ultramodern/include"
        "${N64MR_DIR}/thirdparty/concurrentqueue"
        ${SDL2_INCLUDE_DIRS}
    )
    target_link_libraries(SssvRecomp PRIVATE cellenseres_sdk)
    # recompui loads its fonts, icons and style sheet from assets/ next to the executable.
    # On Android the APK assets are copied to SSSVRecompiled/assets/ by MainActivity
    # (see build/package_apk_sssv_v01.sh, -A staged-assets); there is no POST_BUILD
    # copy here because the library's output dir is not the game folder.
    # (Donor equivalent: add_custom_command copy_directory assets -> target dir.)

    target_sources(SssvRecomp PRIVATE src/android/touch_controls.cpp)
    # SSSV_RT64 selects the window build; the rest are what rt64 compiles its own headers with.
    target_compile_definitions(SssvRecomp PRIVATE SSSV_RT64 HLSL_CPU)
    # rt64 sets its include paths per directory, so repeat the ones its headers need.
    target_include_directories(SssvRecomp PRIVATE
        "${RT64_DIR}/src"
        "${RT64_DIR}/src/contrib"
        "${RT64_DIR}/src/contrib/plume"
        "${RT64_DIR}/src/contrib/imgui"
        "${RT64_DIR}/src/contrib/hlslpp/include"
        "${RT64_DIR}/src/contrib/mupen64plus-core/src/api"
        "${RT64_DIR}/src/contrib/nativefiledialog-extended/src/include"
    )
    target_link_libraries(SssvRecomp PRIVATE rt64)

    target_include_directories(SssvRecomp PRIVATE ${SDL2_INCLUDE_DIRS})
    target_link_libraries(SssvRecomp PRIVATE ${SDL2_LIBRARIES})
endif()

if (NOT MSVC AND CMAKE_SYSTEM_PROCESSOR MATCHES "x86_64|AMD64")
    # The recompiled audio microcode's vector unit uses SSSE3 and SSE4.1 intrinsics,
    # which GCC and Clang only allow when targeting them (MSVC always does).
    # (Android arm64 never takes this branch.)
    target_compile_options(SssvRecomp PRIVATE -msse4.1)
endif()

if (UNIX)
    # Exported symbols let the crash handler's backtrace name recompiled functions.
    target_link_options(SssvRecomp PRIVATE -rdynamic)
endif()
