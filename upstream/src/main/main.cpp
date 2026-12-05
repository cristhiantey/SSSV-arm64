#include <cstdio>
#include <cassert>
#include <atomic>
#include <chrono>
#include <thread>
#include <unordered_map>
#include <vector>
#include <array>
#include <algorithm>
#include <filesystem>
#include <numeric>
#include <stdexcept>
#include <cinttypes>
#include <string>
#include <cstdlib>

#include "nfd.h"

#include "ultramodern/ultra64.h"
#include "ultramodern/ultramodern.hpp"
#include "ultramodern/config.hpp"
#if defined(__ANDROID__)
// Android port (Mali v0.1): SDLActivity starts the game by calling SDL_main,
// so main() must be renamed to it (donor pattern). SDL_MAIN_HANDLED must
// stay UNDEFINED here: SDL.h includes SDL_main.h, which then defines
// SDL_MAIN_NEEDED and `#define main SDL_main`. (Defining it first and
// undefining it later does NOT work: SDL_main.h's include guard makes the
// second include a no-op, so main() would stay main() and SDLActivity
// would find no SDL_main in the library.)
#else
#define SDL_MAIN_HANDLED
#endif
#ifdef _WIN32
#include "SDL.h"
#else
#include "SDL2/SDL.h"
#include "SDL2/SDL_syswm.h"
#undef None
#undef Status
#undef LockMask
#undef ControlMask
#undef Success
#undef Always
#endif

#if defined(__ANDROID__)
// Android port (Mali v0.1): main() above was renamed to SDL_main by
// <SDL_main.h> (via SDL.h, since SDL_MAIN_HANDLED is undefined on Android).
// The glue header wires the Android app around main() (data dir, ROM
// selection, touch controls, output redirection).
#include "sssv_android_frontend.h"
#endif

#include "recompui/recompui.h"
#include "recompui/program_config.h"
#define private public
#include "recompui/renderer.h"
#undef private
#include "recompui/config.h"
#include "util/file.h"
#include "recompinput/input_events.h"
#include "recompinput/recompinput.h"
#include "recompinput/profiles.h"
#include "sssv_config.h"
#include "sssv_game.h"
#include "sssv_launcher.h"
#include "theme.h"
#include "librecomp/game.hpp"
#include "librecomp/mods.hpp"
#include "librecomp/helpers.hpp"
#include "cs_sdk/launcher_model3d.h"
#include "cs_sdk/launcher_music.h"
#include "rt64_render_hooks.h"

#ifdef _WIN32
#include <unknwn.h>
#include <objidl.h>
#endif

#include "hle/rt64_application.h"
#include "render/rt64_mali_fallback.h"
#include "gbi/rt64_gbi_rdp.h"
#include "gbi/rt64_gbi_f3dex.h"
#include "gbi/rt64_gbi_s2d.h"
#include "gbi/rt64_gbi_s2dex.h"

#ifdef _WIN32
#define WIN32_LEAN_AND_MEAN
#include <Windows.h>
#include <DbgHelp.h>
#include <timeapi.h>
#include "SDL_syswm.h"
#endif

const std::string version_string = "1.3.0";

// 1.0-beta (FPS reales / carga rápida): reloj de arranque y FPS reales.
// El FPS se cuenta en update_gfx() mirando presentProfiler.index() de RT64:
// avanza un puesto por present real, así que contar sus cambios en una
// ventana de 1 s es el FPS presentado de verdad. (Su average() NO sirve para
// un contador vivo: sus 120 puestos empiezan en cero y diluyen la media
// hasta llenarse.) La lectura corre en el hilo principal de recomp mientras
// el hilo de present escribe; igual que el depurador ImGui de RT64, que lee
// el mismo profiler desde otro hilo.
static std::chrono::steady_clock::time_point sssv_boot_start = std::chrono::steady_clock::now();
static std::atomic<double> sssv_present_fps{0.0};
// 1.0 FINAL: true cuando RT64 presentó su primer fotograma; la pantalla de
// carga de GameActivity se quita al verlo.
static std::atomic<bool> sssv_has_presented{false};
// 1.1 (F7): true solo cuando el primer present es DEL JUEGO (después de
// start_game). El dummy del VI y el launcher también presentan, y eso no es
// un arranque con éxito: boot_ok.txt solo se escribe con este flag.
static std::atomic<bool> sssv_game_presented{false};
// 1.1.1 (B1): el auto-start diferido se intentó una sola vez y se rechazó
// (hay modos de juego o la ROM no es válida): el destino legítimo es el
// launcher, no el juego. Solo en ese caso un present cualquiera puede
// quitar la splash (para mostrar el launcher usable); en cualquier otro
// caso la splash solo se quita con un present del juego.
static std::atomic<bool> sssv_auto_start_declined{false};
static RT64::Application* sssv_rt64_app = nullptr; // se fija en create_render_context

// 1.0.1: definido abajo (supported_games, el juego soportado: USA/EU según
// el árbol). update_gfx() lo necesita antes de su definición para el
// auto-start diferido.
extern std::vector<recomp::GameEntry> supported_games;

static long long sssv_boot_ms() {
    return std::chrono::duration_cast<std::chrono::milliseconds>(
        std::chrono::steady_clock::now() - sssv_boot_start).count();
}

#if defined(__ANDROID__)
// Leído por GameActivity (JNI) para el contador de FPS en pantalla.
double sssv_android_present_fps() {
    return sssv_present_fps.load();
}

// 1.0 FINAL: leído por GameActivity (JNI) para quitar la pantalla de carga.
bool sssv_android_has_presented() {
    return sssv_has_presented.load();
}

// 1.1 (F7): leído por GameActivity (JNI) para escribir boot_ok.txt solo
// cuando el juego de verdad presentó su primer fotograma.
bool sssv_android_has_game_presented() {
    return sssv_game_presented.load();
}

// 1.1.1 (B1): leído por GameActivity (JNI) para quitar la splash. Solo con
// un present DEL JUEGO, o con un present cualquiera cuando el auto-start
// ya se rechazó y el destino es el launcher (modos de juego / ROM no
// válida). Un cuelgue tras un present dummy/launcher sin juego iniciado
// deja la splash puesta hasta el error de los 60 s, nunca pantalla negra.
bool sssv_android_should_hide_splash() {
    if (sssv_game_presented.load()) {
        return true;
    }
    return sssv_has_presented.load() && sssv_auto_start_declined.load();
}

// 1.3 (pre-carga de shaders con barra REAL, SHADER_PRELOAD_DESIGN.md §5):
// antes de arrancar el juego, con la splash puesta, se calientan los
// shaders que el primer nivel necesita: el ubershader (8 pipelines) y los
// descriptores del censo medido (SSSVRecompiled/.rt64/shader-census-<región>-<modo>.txt,
// grabado por RasterShaderCache::submit en cada sesión). El warmup corre
// en su propio hilo para que la splash siga animándose y Cancelar
// responda; el juego arranca cuando termina (o se cancela, o agota 30 s
// por fase: nunca convierte un arranque lento en un arranque imposible).
// Primera ejecución (sin censo ni caché en disco): modo descubrimiento —
// el arranque es como el de 1.2 y la mejora se nota desde el segundo.
// La caché de pipelines del driver (VkPipelineCache, mismo .rt64/) se
// carga al crear el dispositivo Vulkan y se guarda al terminar el warmup.
// Límites honestos: el censo cubre el primer nivel; cada zona/efecto
// nuevo compila bajo demanda (con uber de respaldo, como hoy), y las
// texturas del nivel NO se pre-cargan (solo existen tras cargarlas en
// TMEM). Ningún fallo de la pre-carga impide arrancar.
namespace {
    std::atomic<int> sssv_warmup_phase{ 0 }; // 0 inactivo, 1 uber, 2 censo, 3 hecho, 4 cancelado
    std::atomic<int> sssv_warmup_done{ 0 };
    std::atomic<int> sssv_warmup_total{ 0 };
    std::atomic<bool> sssv_warmup_cancel{ false };
    std::atomic<bool> sssv_warmup_finished{ false };
    std::string sssv_warmup_census_path;
    std::string sssv_warmup_cache_path;
    std::string sssv_warmup_region = "us"; // "us" | "eu"
    std::string sssv_warmup_mode = "safe"; // "safe" | "quality"
    bool sssv_warmup_started = false; // solo el hilo principal
    bool sssv_warmup_pending_start = false; // solo el hilo principal
    std::u8string sssv_warmup_pending_game_id;
    std::string sssv_warmup_pending_mod_game_id;

    bool sssv_warmup_read_census(std::vector<RT64::ShaderDescription>& out) {
        out.clear();
        if (sssv_warmup_census_path.empty()) {
            return false;
        }
        std::ifstream in(sssv_warmup_census_path);
        if (!in) {
            return false;
        }
        std::string line;
        if (!std::getline(in, line)) {
            return false;
        }
        // Cabecera: "# SSSV shader census v1 <región> <modo> <versión>".
        // Si no coincide con esta región/modo, el censo no sirve y se ignora.
        char header_region[16] = "", header_mode[16] = "";
        if (std::sscanf(line.c_str(), "# SSSV shader census v1 %15s %15s", header_region, header_mode) != 2 ||
            (sssv_warmup_region != header_region) || (sssv_warmup_mode != header_mode)) {
            std::fprintf(stderr, "[SSSV][WARMUP] censo ignorado (otra región/modo o formato viejo): %s\n",
                sssv_warmup_census_path.c_str());
            return false;
        }
        std::unordered_set<uint64_t> seen;
        while (std::getline(in, line)) {
            if (line.empty() || (line[0] == '#')) {
                continue;
            }
            unsigned ccL = 0, ccH = 0, omL = 0, omH = 0, flags = 0;
            if (std::sscanf(line.c_str(), "%X %X %X %X %X", &ccL, &ccH, &omL, &omH, &flags) != 5) {
                continue;
            }
            RT64::ShaderDescription desc{};
            desc.colorCombiner.L = ccL;
            desc.colorCombiner.H = ccH;
            desc.otherMode.L = omL;
            desc.otherMode.H = omH;
            desc.flags.value = flags;
            if (seen.insert(desc.hash()).second) {
                out.push_back(desc);
            }
        }
        return !out.empty();
    }

    void sssv_warmup_thread(RT64::Application* app) {
        const auto warmup_deadline = [](int seconds) {
            return std::chrono::steady_clock::now() + std::chrono::seconds(seconds);
        };
        RT64::RasterShaderCache* cache = (app != nullptr) ? app->rasterShaderCache.get() : nullptr;
        // Fase 1: ubershader (8 pipelines). Solo se sondea el contador: el
        // join (waitForPipelineCreation) lo hace el primer workload, como
        // en 1.2 — llamarlo aquí y allí a la vez sería un doble join.
        sssv_warmup_phase.store(1);
        sssv_warmup_total.store(8);
        sssv_warmup_done.store(0);
        if ((cache != nullptr) && (cache->shaderUber != nullptr)) {
            const auto uber_deadline = warmup_deadline(30);
            while (cache->shaderUber->createdPipelineCount() < 8) {
                if (sssv_warmup_cancel.load() || (std::chrono::steady_clock::now() > uber_deadline)) {
                    break;
                }
                sssv_warmup_done.store((int)cache->shaderUber->createdPipelineCount());
                std::this_thread::sleep_for(std::chrono::milliseconds(50));
            }
            sssv_warmup_done.store((int)cache->shaderUber->createdPipelineCount());
            std::fprintf(stderr, "[SSSV][WARMUP] uber: %u/8 pipelines\n",
                cache->shaderUber->createdPipelineCount());
        }
        // Fase 2: descriptores del censo (si lo hay).
        std::vector<RT64::ShaderDescription> census;
        const bool has_census = sssv_warmup_read_census(census);
        sssv_warmup_phase.store(2);
        bool timed_out = false;
        if (has_census && (cache != nullptr)) {
            sssv_warmup_total.store((int)census.size());
            for (const auto& desc : census) {
                if (sssv_warmup_cancel.load()) {
                    break;
                }
                cache->submit(desc);
            }
            const auto census_deadline = warmup_deadline(30);
            while (!sssv_warmup_cancel.load() && (std::chrono::steady_clock::now() < census_deadline)) {
                // Progreso real: cuántos descriptores del censo ya están
                // compilados (getGPUShader), no solo cuántos se enviaron.
                int done = 0;
                for (const auto& desc : census) {
                    if (cache->getGPUShader(desc) != nullptr) {
                        done++;
                    }
                }
                sssv_warmup_done.store(done);
                if ((done >= (int)census.size()) && cache->isQueueDrained()) {
                    break;
                }
                std::this_thread::sleep_for(std::chrono::milliseconds(100));
            }
            timed_out = !sssv_warmup_cancel.load() &&
                (std::chrono::steady_clock::now() >= census_deadline);
            int done = 0;
            for (const auto& desc : census) {
                if (cache->getGPUShader(desc) != nullptr) {
                    done++;
                }
            }
            sssv_warmup_done.store(done);
            std::fprintf(stderr, "[SSSV][WARMUP] censo: %d/%d shaders%s\n",
                done, (int)census.size(), timed_out ? " (tiempo agotado, se sigue con lo compilado)" : "");
        } else {
            // Modo descubrimiento (primera ejecución): no hay censo; el
            // uber ya calentó y el censo se va grabando durante el juego.
            sssv_warmup_total.store(0);
            sssv_warmup_done.store(0);
            std::fprintf(stderr, "[SSSV][WARMUP] sin censo (primera ejecución, modo descubrimiento)\n");
        }
        // Guardar la caché de pipelines del driver con lo acumulado.
        if ((app != nullptr) && (app->device != nullptr) && !sssv_warmup_cache_path.empty()) {
            app->device->savePipelineCache(sssv_warmup_cache_path);
        }
        sssv_warmup_phase.store(sssv_warmup_cancel.load() ? 4 : 3);
        sssv_warmup_finished.store(true);
    }
}

void sssv_android_warmup_progress(int* phase, int* done, int* total) {
    if (phase != nullptr) {
        *phase = sssv_warmup_phase.load();
    }
    if (done != nullptr) {
        *done = sssv_warmup_done.load();
    }
    if (total != nullptr) {
        *total = sssv_warmup_total.load();
    }
}

void sssv_android_cancel_warmup() {
    sssv_warmup_cancel.store(true);
}

// 1.3 (F8): tasa de la pantalla medida por RT64 (swapChainRate), 0 si el
// renderer aún no existe. La pausa solo ofrece FPS por debajo de este valor.
uint32_t sssv_android_display_rate() {
    if ((sssv_rt64_app == nullptr) || (sssv_rt64_app->sharedQueueResources == nullptr)) {
        return 0;
    }
    return sssv_rt64_app->sharedQueueResources->swapChainRate;
}

// 1.3 (F8): detalle de FPS para el contador en pantalla: FPS presentados,
// target RT64, tasa lógica del juego (VI), tasa de la pantalla,
// interpolación activa (0/1) y cuadros interpolados saltados acumulados.
std::atomic<uint32_t> sssv_interp_skipped_total{ 0 };

void sssv_android_fps_detail(double* fps, int* target, int* vi_orig, int* swap_rate, int* interp, int* skipped) {
    if (fps != nullptr) {
        *fps = sssv_present_fps.load();
    }
    uint32_t t = 0, v = 0, s = 0;
    if ((sssv_rt64_app != nullptr) && (sssv_rt64_app->sharedQueueResources != nullptr)) {
        t = sssv_rt64_app->sharedQueueResources->targetRate;
        v = sssv_rt64_app->sharedQueueResources->viOriginalRate;
        s = sssv_rt64_app->sharedQueueResources->swapChainRate;
    }
    if (target != nullptr) {
        *target = (int)t;
    }
    if (vi_orig != nullptr) {
        *vi_orig = (int)v;
    }
    if (swap_rate != nullptr) {
        *swap_rate = (int)s;
    }
    if (interp != nullptr) {
        // Misma condición que RT64 (workload_queue.cpp): target > tasa
        // lógica del juego. La interpolación real puede no activarse si no
        // hay framebuffer candidato; el log [SSSV][FPS] lo dice igual.
        *interp = ((t > 0) && (v > 0) && (t > v)) ? 1 : 0;
    }
    if (skipped != nullptr) {
        *skipped = (int)sssv_interp_skipped_total.load();
    }
}

#endif

template<typename... Ts>
void exit_error(const char* str, Ts ...args) {
    ((void)fprintf(stderr, str, args), ...);
    assert(false);
    ultramodern::error_handling::quick_exit(__FILE__, __LINE__, __FUNCTION__);
}

ultramodern::gfx_callbacks_t::gfx_data_t create_gfx() {
    SDL_SetHint(SDL_HINT_WINDOWS_DPI_AWARENESS, "permonitorv2");
    SDL_SetHint(SDL_HINT_GAMECONTROLLER_USE_BUTTON_LABELS, "0");
    SDL_SetHint(SDL_HINT_JOYSTICK_HIDAPI_PS4_RUMBLE, "1");
    SDL_SetHint(SDL_HINT_JOYSTICK_HIDAPI_PS5_RUMBLE, "1");
    SDL_SetHint(SDL_HINT_MOUSE_FOCUS_CLICKTHROUGH, "1");
    SDL_SetHint(SDL_HINT_JOYSTICK_ALLOW_BACKGROUND_EVENTS, "1");

    if (SDL_Init(SDL_INIT_VIDEO | SDL_INIT_GAMECONTROLLER | SDL_INIT_JOYSTICK | SDL_INIT_HAPTIC) > 0) {
        exit_error("Failed to initialize SDL2: %s\n", SDL_GetError());
    }

#if defined(__ANDROID__)
    // Android port (Mali v0.1): attach the on-screen controls' virtual controller.
    sssv_android_on_gfx_created();
#endif

    fprintf(stdout, "SDL Video Driver: %s\n", SDL_GetCurrentVideoDriver());

    return {};
}

ultramodern::input::connected_device_info_t get_connected_device_info(int controller_num) {
    if (recompinput::players::is_single_player_mode() || recompinput::players::get_player_is_assigned(controller_num)) {
        return ultramodern::input::connected_device_info_t{
            .connected_device = ultramodern::input::Device::Controller,
            .connected_pak = ultramodern::input::Pak::RumblePak,
        };
    }

    return ultramodern::input::connected_device_info_t{
        .connected_device = ultramodern::input::Device::None,
        .connected_pak = ultramodern::input::Pak::None,
    };
}

SDL_Window* window;

ultramodern::renderer::WindowHandle create_window(ultramodern::gfx_callbacks_t::gfx_data_t) {
    uint32_t flags = SDL_WINDOW_RESIZABLE;

#if defined(__APPLE__)
    flags |= SDL_WINDOW_METAL;
#elif defined(RT64_SDL_WINDOW_VULKAN) || defined(__ANDROID__)
    // Android port (Mali v0.1): without SDL_WINDOW_VULKAN, SDL makes an EGL
    // surface on the window and Vulkan then can't have it
    // (VK_ERROR_NATIVE_WINDOW_IN_USE_KHR) — donor pattern.
    flags |= SDL_WINDOW_VULKAN;
#endif

    window = SDL_CreateWindow("Space Station Silicon Valley: Recompiled", SDL_WINDOWPOS_CENTERED, SDL_WINDOWPOS_CENTERED, 1280, 720, flags);

    if (window == nullptr) {
        exit_error("Failed to create window: %s\n", SDL_GetError());
    }

#if defined(__ANDROID__)
    // Android port (Mali v0.1): plume (rt64.patch) recreates the swap-chain
    // surface when the app comes back from the background; it asks this
    // provider for the ANativeWindow SDL shows now (donor pattern).
    sssv_android_register_window_provider();
#endif

    SDL_SysWMinfo wmInfo;
    SDL_VERSION(&wmInfo.version);
    SDL_GetWindowWMInfo(window, &wmInfo);

#if defined(_WIN32)
    return ultramodern::renderer::WindowHandle{ wmInfo.info.win.window, GetCurrentThreadId() };
#elif defined(__linux__) || defined(__ANDROID__)
    return ultramodern::renderer::WindowHandle{ window };
#elif defined(__APPLE__)
    SDL_MetalView view = SDL_Metal_CreateView(window);
    return ultramodern::renderer::WindowHandle{ wmInfo.info.cocoa.window, SDL_Metal_GetLayer(view) };
#else
    static_assert(false && "Unimplemented");
#endif
}

// Launcher music volume scale (0–1): applied on top of main volume so launcher music is quieter.
static constexpr float LAUNCHER_MUSIC_VOLUME_SCALE = 0.1f;

void update_gfx(void*) {
#if defined(__ANDROID__)
    // 1.0.1: auto-start DIFERIDO (antes: recomp::start_game() ANTES de
    // recomp::start(), en main()). Es el mismo orden del clic "Start Game"
    // del launcher (ui_launcher.cpp:457-465): update_game_mod_id, y si no
    // hay modos de juego, start_game + hide_all_contexts. Aquí ya
    // ocurrieron create_gfx (ventana, renderer, create_menus), el escaneo
    // de mods y check_all_stored_roms() — idéntico a 1.0-beta, sin launcher
    // visible. Solo se intenta UNA vez y solo con el contexto RT64 creado;
    // si la ROM no es válida, el launcher queda visible (beta). El VI ya
    // no puede fallar aquí: events.cpp inicializa el modo dummy antes de
    // lanzar el hilo VI y lo repone si es nullptr en cada tick.
    if (sssv_android_start_directly()) {
        static bool auto_start_attempted = false;
        if (!auto_start_attempted && sssv_rt64_app != nullptr) {
            auto_start_attempted = true;
            // 1.1: la región activa la eligió el frontend por hash
            // (sssv_android_active_game_id), no supported_games[0]. Los
            // overlays/parches de esa región ya se registraron en main()
            // (sssv::register_region) antes de recomp::start().
            std::u8string game_id = sssv_android_active_game_id();
            std::string mod_game_id = "sssv";
            for (const auto& game : supported_games) {
                if (game.game_id == game_id) {
                    mod_game_id = game.mod_game_id;
                    break;
                }
            }
            if (recomp::is_rom_valid(game_id)) {
                if (recomp::mods::game_mode_count(mod_game_id, false) == 0) {
                    // 1.3 (pre-carga): calentar shaders ANTES de arrancar
                    // el juego, en hilo aparte (la splash sigue puesta y
                    // Cancelar responde). El arranque real ocurre abajo,
                    // cuando sssv_warmup_finished sea true.
                    if (!sssv_warmup_started) {
                        sssv_warmup_started = true;
                        sssv_warmup_pending_start = true;
                        sssv_warmup_pending_game_id = game_id;
                        sssv_warmup_pending_mod_game_id = mod_game_id;
                        sssv_warmup_phase.store(1);
                        std::thread(sssv_warmup_thread, sssv_rt64_app).detach();
                        std::fprintf(stderr, "[SSSV][WARMUP] pre-carga de shaders iniciada (censo %s)\n",
                            sssv_warmup_census_path.empty() ? "(sin ruta)" : sssv_warmup_census_path.c_str());
                    }
                } else {
                    // 1.1.1 (B1): el auto-start se rechazó: el launcher es
                    // el destino legítimo y un present ya puede quitar la
                    // splash para mostrarlo (ver sssv_auto_start_declined).
                    sssv_auto_start_declined.store(true);
                    sssv_android_write_boot_state("LAUNCHER");
                    fprintf(stderr, "[SSSV][BOOT] auto-start NO: hay modos de juego, queda el launcher t+%lldms\n", sssv_boot_ms());
                    fprintf(stderr, "[SSSV][BOOT] auto-start NO: hay un modo de juego instalado: elige el modo en el launcher para entrar.\n");
                }
            } else {
                // 1.1.1 (B1): igual que arriba: launcher como destino.
                sssv_auto_start_declined.store(true);
                sssv_android_write_boot_state("LAUNCHER");
                fprintf(stderr, "[SSSV][BOOT] auto-start NO: ROM no válida, queda el launcher t+%lldms\n", sssv_boot_ms());
            }
        }
    }
    // 1.3 (pre-carga): arranque diferido tras el warmup. El juego entra
    // directo solo cuando los shaders del censo + el uber están listos (o
    // se canceló, o se agotó el tiempo): la splash sigue puesta hasta el
    // primer present del juego, como antes.
    if (sssv_warmup_pending_start && sssv_warmup_finished.load()) {
        sssv_warmup_pending_start = false;
        recompui::update_game_mod_id(sssv_warmup_pending_mod_game_id);
        recomp::start_game(sssv_warmup_pending_game_id, {});
        recompui::hide_all_contexts();
        sssv_android_write_boot_state("JUEGO");
        fprintf(stderr, "[SSSV][BOOT] auto-start: launcher saltado, entrando directo al juego t+%lldms (tras warmup)\n", sssv_boot_ms());
    }
    // Android port (Mali v0.1): apply settings changed from the pause menu.
    sssv_android_on_gfx_update();
#endif
    recompinput::handle_events();
    float main_vol = static_cast<float>(recompui::config::sound::get_main_volume()) / 100.0f;
    float launcher_volume = main_vol * LAUNCHER_MUSIC_VOLUME_SCALE;
    csdk::launcher_music::update(launcher_volume);

    // 1.0-beta: FPS reales contando los presents de RT64 (ver nota en
    // sssv_boot_start). update_gfx corre cada ~1 ms en el hilo principal,
    // así que ningún present se escapa entre dos lecturas del índice.
    if (sssv_rt64_app != nullptr && sssv_rt64_app->presentQueue != nullptr) {
        static uint32_t last_present_index = 0;
        static bool present_index_seen = false;
        static uint32_t presents_in_window = 0;
        static bool first_present_logged = false;
        static std::chrono::steady_clock::time_point window_start = std::chrono::steady_clock::now();
        static std::chrono::steady_clock::time_point last_log = std::chrono::steady_clock::now();
        const uint32_t index = sssv_rt64_app->presentQueue->presentProfiler.index();
        if (!present_index_seen) {
            present_index_seen = true;
            last_present_index = index;
        }
        else if (index != last_present_index) {
            // Un present por puesto; el índice da la vuelta cada 120.
            const uint32_t delta = (index + 120 - last_present_index) % 120;
            if (delta > 0) {
                presents_in_window += delta;
                if (!first_present_logged) {
                    first_present_logged = true;
                    sssv_has_presented.store(true);
                    // 1.1 (F7): boot_ok solo si el juego ya arrancó. El
                    // primer present puede ser del workload dummy del VI o
                    // del launcher; eso quita la splash pero no es éxito.
                    if (ultramodern::is_game_started()) {
                        sssv_game_presented.store(true);
                        sssv_android_write_boot_state("PRIMER_FOTOGRAMA");
                    }
                    fprintf(stderr, "[SSSV][BOOT] first present t+%lldms (juego iniciado: %s)\n", sssv_boot_ms(),
                        ultramodern::is_game_started() ? "si" : "no");
                } else if (!sssv_game_presented.load() && ultramodern::is_game_started()) {
                    // El primer present fue del launcher/dummy y el juego
                    // arrancó después: este present ya es del juego.
                    sssv_game_presented.store(true);
                    sssv_android_write_boot_state("PRIMER_FOTOGRAMA");
                    fprintf(stderr, "[SSSV][BOOT] first present del juego t+%lldms\n", sssv_boot_ms());
                }
            }
            last_present_index = index;
        }
        const auto now = std::chrono::steady_clock::now();
        if (now - window_start >= std::chrono::seconds(1)) {
            const double window_seconds = std::chrono::duration<double>(now - window_start).count();
            sssv_present_fps.store(presents_in_window / window_seconds);
            presents_in_window = 0;
            window_start = now;
#if defined(__ANDROID__)
            // 1.3 (F8): contar los workloads con cuadros interpolados
            // saltados (la guarda de workload_queue.cpp:1070-1080 era
            // silenciosa: judder sin explicación). Se lee el flag de los
            // dos contadores de fotogramas interpolados y se cuenta cada
            // transición a true una sola vez.
            if (sssv_rt64_app->sharedQueueResources != nullptr) {
                auto* shared = sssv_rt64_app->sharedQueueResources.get();
                std::lock_guard<std::mutex> lock(shared->interpolatedMutex);
                // Empiezan en true (updateMultisampling los marca al
                // construir): no contar ese estado inicial como saltos.
                static bool last_skipped[2] = { true, true };
                for (int i = 0; i < 2; i++) {
                    const bool skipped = shared->interpolatedFrames[i].skipped;
                    if (skipped && !last_skipped[i]) {
                        sssv_interp_skipped_total.fetch_add(1);
                    }
                    last_skipped[i] = skipped;
                }
            }
#endif
            if (now - last_log >= std::chrono::seconds(5)) {
                last_log = now;
                const uint32_t target = (sssv_rt64_app->sharedQueueResources != nullptr)
                    ? sssv_rt64_app->sharedQueueResources->targetRate : 0;
#if defined(__ANDROID__)
                // 1.3 (F8): viOriginalRate, tasa de la pantalla, interpolación
                // y saltos, para saber si el suavizado está funcionando o si
                // está en fallback a 1 present/VI. El contador de FPS cuenta
                // presents, no cuadros lógicos: con interpolación, 60 son 30
                // lógicos + 30 interpolados.
                const uint32_t vi_orig = (sssv_rt64_app->sharedQueueResources != nullptr)
                    ? sssv_rt64_app->sharedQueueResources->viOriginalRate : 0;
                const uint32_t swap_rate = (sssv_rt64_app->sharedQueueResources != nullptr)
                    ? sssv_rt64_app->sharedQueueResources->swapChainRate : 0;
                const bool interp = (target > 0) && (vi_orig > 0) && (target > vi_orig);
                const float res_mult = sssv_rt64_app->userConfig.resolutionMultiplier;
                fprintf(stderr, "[SSSV][FPS] %.1f FPS (target RT64 %u, VI %u, pantalla %u, interp %s, saltos interp %u, res %.2fx, vsync %s)\n",
                    sssv_present_fps.load(), target, vi_orig, swap_rate,
                    interp ? "si" : "no", sssv_interp_skipped_total.load(), res_mult,
                    sssv::get_vsync_enabled() ? "on" : "off");
#else
                fprintf(stderr, "[SSSV][FPS] %.1f FPS (target RT64 %u, vsync %s)\n",
                    sssv_present_fps.load(), target, sssv::get_vsync_enabled() ? "on" : "off");
#endif
            }
        }
    }
}

static SDL_AudioCVT audio_convert;
static SDL_AudioDeviceID audio_device = 0;
static SDL_AudioDeviceID launcher_audio_device = 0;
static bool launcher_audio_failed = false;
static uint32_t launcher_audio_sample_rate = 0;
static uint32_t launcher_audio_channels = 0;

static uint32_t sample_rate = 48000;
static uint32_t output_sample_rate = 48000;
constexpr uint32_t input_channels = 2;
static uint32_t output_channels = 2;

constexpr uint32_t duplicated_input_frames = 4;
static uint32_t discarded_output_frames;

constexpr uint32_t bytes_per_frame = input_channels * sizeof(float);

void queue_samples(int16_t* audio_data, size_t sample_count) {
    static std::vector<float> swap_buffer;
    static std::array<float, duplicated_input_frames * input_channels> duplicated_sample_buffer;

    size_t resampled_sample_count = sample_count + duplicated_input_frames * input_channels;
    size_t max_sample_count = std::max(resampled_sample_count, resampled_sample_count * audio_convert.len_mult);
    if (max_sample_count > swap_buffer.size()) {
        swap_buffer.resize(max_sample_count);
    }

    for (size_t i = 0; i < duplicated_input_frames * input_channels; i++) {
        swap_buffer[i] = duplicated_sample_buffer[i];
    }

    float cur_main_volume = static_cast<float>(recompui::config::sound::get_main_volume()) / 100.0f;
    for (size_t i = 0; i < sample_count; i += input_channels) {
        swap_buffer[i + 0 + duplicated_input_frames * input_channels] = audio_data[i + 1] * (0.5f / 32768.0f) * cur_main_volume;
        swap_buffer[i + 1 + duplicated_input_frames * input_channels] = audio_data[i + 0] * (0.5f / 32768.0f) * cur_main_volume;
    }

    assert(sample_count > duplicated_input_frames * input_channels);

    for (size_t i = 0; i < duplicated_input_frames * input_channels; i++) {
        duplicated_sample_buffer[i] = swap_buffer[i + sample_count];
    }

    audio_convert.buf = reinterpret_cast<Uint8*>(swap_buffer.data());
    audio_convert.len = (sample_count + duplicated_input_frames * input_channels) * sizeof(swap_buffer[0]);

    int ret = SDL_ConvertAudio(&audio_convert);

    if (ret < 0) {
        printf("Error using SDL audio converter: %s\n", SDL_GetError());
        throw std::runtime_error("Error using SDL audio converter");
    }

    uint64_t cur_queued_microseconds = uint64_t(SDL_GetQueuedAudioSize(audio_device)) / bytes_per_frame * 1000000 / sample_rate;
    uint32_t num_bytes_to_queue = audio_convert.len_cvt - output_channels * discarded_output_frames * sizeof(swap_buffer[0]);
    float* samples_to_queue = swap_buffer.data() + output_channels * discarded_output_frames / 2;

    uint32_t skip_factor = cur_queued_microseconds / 100000;
    if (skip_factor != 0) {
        uint32_t skip_ratio = 1 << skip_factor;
        num_bytes_to_queue /= skip_ratio;
        for (size_t i = 0; i < num_bytes_to_queue / (output_channels * sizeof(swap_buffer[0])); i++) {
            samples_to_queue[2 * i + 0] = samples_to_queue[2 * skip_ratio * i + 0];
            samples_to_queue[2 * i + 1] = samples_to_queue[2 * skip_ratio * i + 1];
        }
    }

    SDL_QueueAudio(audio_device, samples_to_queue, num_bytes_to_queue);
}

size_t get_frames_remaining() {
    constexpr float buffer_offset_frames = 1.0f;
    uint64_t buffered_byte_count = SDL_GetQueuedAudioSize(audio_device);

    buffered_byte_count = buffered_byte_count * 2 * sample_rate / output_sample_rate / output_channels;

    uint32_t frames_per_vi = (sample_rate / 60);
    if (buffered_byte_count > (buffer_offset_frames * bytes_per_frame * frames_per_vi)) {
        buffered_byte_count -= (buffer_offset_frames * bytes_per_frame * frames_per_vi);
    }
    else {
        buffered_byte_count = 0;
    }
    return static_cast<uint32_t>(buffered_byte_count / bytes_per_frame);
}

void update_audio_converter() {
    int ret = SDL_BuildAudioCVT(&audio_convert, AUDIO_F32, input_channels, sample_rate, AUDIO_F32, output_channels, output_sample_rate);

    if (ret < 0) {
        printf("Error creating SDL audio converter: %s\n", SDL_GetError());
        throw std::runtime_error("Error creating SDL audio converter");
    }

    discarded_output_frames = duplicated_input_frames * output_sample_rate / sample_rate;
}

void set_frequency(uint32_t freq) {
    sample_rate = freq;
    update_audio_converter();
}

bool reset_audio(uint32_t output_freq) {
    SDL_AudioSpec spec_desired{
        .freq = (int)output_freq,
        .format = AUDIO_F32,
        .channels = (Uint8)output_channels,
        .silence = 0,
        .samples = 0x100,
        .padding = 0,
        .size = 0,
        .callback = nullptr,
        .userdata = nullptr
    };

    audio_device = SDL_OpenAudioDevice(nullptr, false, &spec_desired, nullptr, 0);
    if (audio_device == 0) {
        std::string audio_error = std::string("No audio device could be found. Please make sure an audio device is available.\nError opening audio device: ") + std::string(SDL_GetError());
        recompui::message_box(audio_error.c_str());
        return false;
    }

    SDL_PauseAudioDevice(audio_device, 0);

    output_sample_rate = output_freq;
    update_audio_converter();

    return true;
}

namespace {
bool is_sssv_trace_ucode_enabled() {
    static int cached_enabled = -1;
    if (cached_enabled < 0) {
        const char* env_value = std::getenv("SSSV_TRACE_UCODE");
        cached_enabled = ((env_value != nullptr) && (env_value[0] == '1')) ? 1 : 0;
    }

    return (cached_enabled != 0);
}

bool ensure_launcher_audio_device() {
    if (launcher_audio_device != 0) {
        return true;
    }
    if (launcher_audio_failed) {
        return false;
    }

    SDL_AudioSpec spec_desired{
        .freq = (int)output_sample_rate,
        .format = AUDIO_F32,
        .channels = (Uint8)output_channels,
        .silence = 0,
        .samples = 0x100,
        .padding = 0,
        .size = 0,
        .callback = nullptr,
        .userdata = nullptr
    };

    launcher_audio_device = SDL_OpenAudioDevice(nullptr, false, &spec_desired, nullptr, 0);
    if (launcher_audio_device == 0) {
        printf("Launcher BGM: failed to open audio device: %s\n", SDL_GetError());
        launcher_audio_failed = true;
        return false;
    }

    SDL_PauseAudioDevice(launcher_audio_device, 1);
    launcher_audio_sample_rate = output_sample_rate;
    launcher_audio_channels = output_channels;
    return true;
}

bool launcher_start_playback() {
    if (!ensure_launcher_audio_device()) {
        return false;
    }
    SDL_ClearQueuedAudio(launcher_audio_device);
    SDL_PauseAudioDevice(launcher_audio_device, 0);
    return true;
}

void launcher_stop_playback() {
    if (launcher_audio_device == 0) {
        return;
    }
    SDL_ClearQueuedAudio(launcher_audio_device);
    SDL_PauseAudioDevice(launcher_audio_device, 1);
}

uint32_t launcher_get_queued_ms() {
    if (!ensure_launcher_audio_device() || launcher_audio_sample_rate == 0 || launcher_audio_channels == 0) {
        return 0;
    }
    const uint32_t frame_bytes = launcher_audio_channels * sizeof(float);
    if (frame_bytes == 0) {
        return 0;
    }
    uint32_t queued_bytes = SDL_GetQueuedAudioSize(launcher_audio_device);
    uint32_t queued_frames = queued_bytes / frame_bytes;
    return (queued_frames * 1000) / launcher_audio_sample_rate;
}

bool launcher_queue_audio(const float* samples, size_t frames) {
    if (!ensure_launcher_audio_device()) {
        return false;
    }
    if (frames == 0) {
        return true;
    }
    const uint32_t bytes = static_cast<uint32_t>(frames * launcher_audio_channels * sizeof(float));
    SDL_QueueAudio(launcher_audio_device, samples, bytes);
    return true;
}

// Music plays until "Start Game" is clicked; keep playing in Controls, Settings, Mods.
bool launcher_is_visible() {
    return !ultramodern::is_game_started();
}

bool launcher_game_started() {
    return ultramodern::is_game_started();
}

void shutdown_launcher_audio_device() {
    if (launcher_audio_device != 0) {
        SDL_CloseAudioDevice(launcher_audio_device);
        launcher_audio_device = 0;
    }
    launcher_audio_failed = false;
}

enum class UnknownGBIFallback {
    None,
    F3DEX,
    S2D,
    S2DEX,
};

const char* unknown_gbi_fallback_name(UnknownGBIFallback fallback) {
    switch (fallback) {
    case UnknownGBIFallback::F3DEX:
        return "F3DEX";
    case UnknownGBIFallback::S2D:
        return "S2D";
    case UnknownGBIFallback::S2DEX:
        return "S2DEX";
    default:
        return "None";
    }
}

std::string read_ucode_name(uint8_t* rdram, uint32_t data_address) {
    if (rdram == nullptr) {
        return {};
    }

    constexpr uint32_t rdram_mask = 0x7FFFFF;
    // v0.2: scan the whole data segment, not just the first 0x800 bytes. The
    // S2D/S2DEX data segments are 0xFC0/0x3C0 bytes and the version string
    // can sit past 0x800 in other ucodes; 0x17E0 covers every known one.
    constexpr size_t read_size = 0x17E0;
    std::array<uint8_t, read_size> data_segment{};

    for (size_t i = 0; i < read_size; i++) {
        uint32_t address = (data_address + static_cast<uint32_t>(i)) & rdram_mask;
        data_segment[i] = rdram[address ^ 0x3];
    }

    const uint8_t rsp_pattern[] = "RSP";
    auto* segment_begin = data_segment.data();
    auto* segment_end = data_segment.data() + data_segment.size();
    auto* pattern_begin = rsp_pattern;
    auto* pattern_end = rsp_pattern + sizeof(rsp_pattern) - 1;
    auto* search_result = std::search(segment_begin, segment_end, pattern_begin, pattern_end);
    if (search_result == segment_end) {
        return {};
    }

    size_t valid_chars = 0;
    while ((search_result + valid_chars) < segment_end) {
        uint8_t c = search_result[valid_chars];
        if (c <= 0x0A || c > 0x7E) {
            break;
        }

        valid_chars++;
    }

    if (valid_chars == 0) {
        return {};
    }

    return std::string(reinterpret_cast<const char*>(search_result), valid_chars);
}

UnknownGBIFallback get_unknown_gbi_fallback(uint8_t* rdram, const OSTask* task, std::string* out_ucode_name) {
    if (task == nullptr || task->t.type != M_GFXTASK) {
        return UnknownGBIFallback::None;
    }

    std::string ucode_name = read_ucode_name(rdram, task->t.ucode_data & 0x3FFFFFF);
    if (out_ucode_name != nullptr) {
        *out_ucode_name = ucode_name;
    }

    if (ucode_name.find("F3DTEX/A") != std::string::npos) {
        return UnknownGBIFallback::F3DEX;
    }

    if (ucode_name.find("F3DEX") != std::string::npos || ucode_name.find("F3D") != std::string::npos) {
        return UnknownGBIFallback::F3DEX;
    }

    // S2DEX must be checked before S2D: "S2DEX" contains "S2D".
    if (ucode_name.find("S2DEX") != std::string::npos) {
        return UnknownGBIFallback::S2DEX;
    }

    // v0.2: the 2D ucode in this ROM names itself "RSP SW Version: 2.0H,
    // 02-12-97" — it contains no "S2D" substring — so match its version
    // string too. (Measured on the USA 1.0 ROM: there is no S2DEX ucode in
    // the ROM at all; the 2D ucode is S2D 2.0H and the 3D one F3DEX 1.23.)
    if (ucode_name.find("S2D") != std::string::npos || ucode_name.find("2.0H") != std::string::npos ||
        ucode_name.find("SW Version") != std::string::npos) {
        return UnknownGBIFallback::S2D;
    }

    return UnknownGBIFallback::None;
}

void apply_unknown_gbi_fallback(RT64::Application* app, UnknownGBIFallback fallback) {
    if (app == nullptr || app->interpreter == nullptr) {
        return;
    }

    auto& unknown_gbi = app->interpreter->gbiManager.gbiCache[static_cast<uint32_t>(RT64::GBIUCode::Unknown)];
    unknown_gbi = RT64::GBI{};

    switch (fallback) {
    case UnknownGBIFallback::F3DEX:
        unknown_gbi.ucode = RT64::GBIUCode::F3DEX;
        RT64::GBI_RDP::setup(&unknown_gbi, true);
        RT64::GBI_F3DEX::setup(&unknown_gbi);
        break;
    case UnknownGBIFallback::S2D:
        unknown_gbi.ucode = RT64::GBIUCode::S2D;
        RT64::GBI_RDP::setup(&unknown_gbi, true);
        RT64::GBI_S2D::setup(&unknown_gbi);
        break;
    case UnknownGBIFallback::S2DEX:
        unknown_gbi.ucode = RT64::GBIUCode::S2DEX;
        RT64::GBI_RDP::setup(&unknown_gbi, true);
        RT64::GBI_S2DEX::setup(&unknown_gbi);
        break;
    case UnknownGBIFallback::None:
    default:
        break;
    }
}

class RT64CompatContext final : public ultramodern::renderer::RendererContext {
public:
    RT64CompatContext(std::unique_ptr<ultramodern::renderer::RendererContext> inner_context, uint8_t* rdram)
        : inner(std::move(inner_context)), rdram(rdram) {
        refresh_sprite_upscaling();
        apply_sprite_upscaling_config();
        apply_mali_render_options();
    }

    bool valid() override {
        return inner != nullptr && inner->valid();
    }

    ultramodern::renderer::SetupResult get_setup_result() const override {
        return inner->get_setup_result();
    }

    ultramodern::renderer::GraphicsApi get_chosen_api() const override {
        return inner->get_chosen_api();
    }

    bool update_config(const ultramodern::renderer::GraphicsConfig& old_config, const ultramodern::renderer::GraphicsConfig& new_config) override {
        // v0.3: refresh the safe-mode flag before the inner context applies
        // the menu values, so set_application_user_config (resolution cap)
        // and the shader cache helpers read the CURRENT option, not the one
        // from app startup. The shader cache itself is built once, so the
        // no-dual-source part still needs a restart (the option text says
        // so); everything else follows live.
        setenv("SSSV_MALI_SAFE_MODE", sssv::get_mali_safe_mode_enabled() ? "1" : "0", 1);

        bool changed = inner->update_config(old_config, new_config);
        changed = refresh_sprite_upscaling() || changed;

        // v0.2: the Mali render options live in the same graphics config, so
        // they arrive here too; apply them after the inner context so the
        // safe-mode overrides win over the menu values.
        changed = apply_mali_render_options() || changed;

        return changed;
    }

    void enable_instant_present() override {
        inner->enable_instant_present();
    }

    void send_dl(const OSTask* task) override {
        maybe_apply_unknown_ucode_fallback(task);
        maybe_apply_mali_fallback();
        inner->send_dl(task);
    }

    void send_dummy_workload(uint32_t fb_address) override {
        inner->send_dummy_workload(fb_address);
    }

    void update_screen() override {
        inner->update_screen();
    }

    void shutdown() override {
        inner->shutdown();
    }

    uint32_t get_display_framerate() const override {
        return inner->get_display_framerate();
    }

    float get_resolution_scale() const override {
        return inner->get_resolution_scale();
    }

private:
    std::unique_ptr<ultramodern::renderer::RendererContext> inner;
    uint8_t* rdram = nullptr;
    UnknownGBIFallback active_fallback = UnknownGBIFallback::None;
    bool s2dSpriteUpscalingEnabled = true;
    // v0.2: last vsync value pushed to the swapchain (plume starts with
    // vsync on, i.e. FIFO, at swapchain creation).
    bool maliVsyncEnabled = true;
    // 1.3 (F6/F8): último modo VSync efectivo (FIFO/IMMEDIATE) visto en la
    // swapchain: el driver puede no ofrecer IMMEDIATE y "off" sigue en FIFO.
    bool lastEffectiveVsync = true;
    // v0.3: automatic fallback state (RT64::maliFallbackLevel). Once the
    // renderer reports whole scenes skipped, the minimal render stays
    // forced until the app restarts — the driver was rejecting every draw,
    // so un-forcing would only re-trigger. Recover by restarting the app
    // (with "Modo seguro Mali" on, see the level-2 log line).
    bool maliFallbackActive = false;
    bool maliFallbackLevel2Noted = false;
    // v0.3: last draw-distance mode pushed to the game patches
    // (0 = near, 1 = far); 0xFFFFFFFF = not pushed yet.
    uint32_t lastDrawDistanceMode = 0xFFFFFFFFu;
    // 1.0-beta: last "Texturas seguras" state, so its one-line log only
    // fires when the option actually flips.
    bool lastSafeTextures = false;
    // 1.1.1 (B8): último estado publicado del interruptor de Fix A
    // (sssv_fix_a_rawtmem, default ON). RT64 lo lee por entorno
    // (SSSV_FIX_A_RAWTEM) en cada workload, así que se publica en vivo.
    bool lastFixA = true;

    // v0.3: the minimal render ("Modo previa") is active when the user
    // turned preview mode on OR the automatic fallback fired.
    bool minimal_render_active() const {
        return maliFallbackActive || sssv::get_preview_mode_enabled();
    }

    // v0.3: recomputes whether hi-res sprites are wanted (safe mode,
    // preview mode and the automatic fallback all force Original) and
    // pushes the change. Returns true if anything changed.
    bool refresh_sprite_upscaling() {
        // 1.0-beta: "Texturas seguras" also forces Original sprites, like
        // the minimal render does.
        const bool wanted = sssv::get_2d_sprite_upscaling_enabled() && !minimal_render_active() && !sssv::get_safe_textures_enabled();
        if (wanted == s2dSpriteUpscalingEnabled) {
            return false;
        }
        s2dSpriteUpscalingEnabled = wanted;
        apply_sprite_upscaling_config();
        return true;
    }

    void apply_sprite_upscaling_config() {
        auto* rt64_context = dynamic_cast<recompui::renderer::RT64Context*>(inner.get());
        if ((rt64_context == nullptr) || (rt64_context->app == nullptr)) {
            return;
        }

        RT64::UserConfiguration::SpriteUpscaling targetMode = s2dSpriteUpscalingEnabled
            ? RT64::UserConfiguration::SpriteUpscaling::Upscaled
            : RT64::UserConfiguration::SpriteUpscaling::Original;

        if (rt64_context->app->userConfig.spriteUpscaling == targetMode) {
            return;
        }

        rt64_context->app->userConfig.spriteUpscaling = targetMode;
        if (rt64_context->app->sharedQueueResources != nullptr) {
            rt64_context->app->updateUserConfig(false);
        }
    }

    // v0.2 (Mali): applies the manual render options from the graphics
    // settings that RT64 does not expose itself. All of these take effect
    // live (no restart): filtering is read per present, the framebuffer-copy
    // flag is checked per copy, and vsync recreates the swapchain through
    // needsResize(). The safe-mode overrides below are the runtime part of
    // "Modo seguro Mali"; its startup part (no dual-source, no MSAA, no HDR,
    // resolution capped at 1x) runs in Application::setup and
    // set_application_user_config, driven by SSSV_MALI_SAFE_MODE (set in the
    // create_render_context callback before the inner context is built, and
    // refreshed in update_config).
    // v0.3: the minimal render ("Modo previa", manual or automatic
    // fallback) implies the safe-mode overrides and adds the simplest
    // present path: nearest filtering, no framebuffer copies, no
    // three-point texture filtering, original sprites. Returns true if
    // anything changed.
    bool apply_mali_render_options() {
        auto* rt64_context = dynamic_cast<recompui::renderer::RT64Context*>(inner.get());
        if ((rt64_context == nullptr) || (rt64_context->app == nullptr)) {
            return false;
        }

        RT64::Application* app = rt64_context->app.get();
        bool changed = false;
        bool resolutionChanged = false;
        const bool maliSafe = sssv::get_mali_safe_mode_enabled();
        const bool minimal = minimal_render_active();
        // 1.0-beta: "Texturas seguras" — diagnostic toggle for the striped
        // textures of the v0.4 capture. It forces the same texture levers
        // as the minimal render (nearest filtering, no framebuffer copies,
        // no three-point filtering, original sprites via
        // refresh_sprite_upscaling) but leaves resolution, MSAA and HDR
        // alone, so the test isolates the texture paths.
        const bool safeTextures = sssv::get_safe_textures_enabled();
        if (safeTextures != lastSafeTextures) {
            fprintf(stderr, "[SSSV][MALI] texturas seguras %s: sin copias de framebuffer, sin filtrado de tres puntos, filtrado cercano, sprites originales (resolucion, MSAA y HDR sin cambios).\n",
                safeTextures ? "ACTIVADAS" : "desactivadas");
            lastSafeTextures = safeTextures;
            changed = true;
        }

        // 1.1.1 (B8): interruptor temporal de Fix A (re-evaluación
        // rawTMEM por coordenadas reales), default ON, independiente de
        // "Texturas seguras". Se publica por entorno para RT64 en cada
        // cambio: con OFF, RT64 vuelve al guarda upstream
        // (bigTextureCheck) y el A/B en teléfono aísla el fix.
        {
            const bool fixA = sssv::get_fix_a_rawtmem_enabled();
            setenv("SSSV_FIX_A_RAWTEM", fixA ? "1" : "0", 1);
            if (fixA != lastFixA) {
                fprintf(stderr, "[SSSV][MALI] fix A rawTMEM %s (re-evaluacion por coordenadas reales).\n",
                    fixA ? "ACTIVADO" : "DESACTIVADO");
                lastFixA = fixA;
                changed = true;
            }
        }

        // Draw distance (v0.3): push the option to the game patches through
        // the loaded function (0x8F00000C). The patches read it once per
        // classified object, so it applies live, no restart.
        {
            const uint32_t mode = (sssv::get_draw_distance() == sssv::DrawDistance::Far) ? 1 : 0;
            if (mode != lastDrawDistanceMode) {
                sssv::set_draw_distance_mode(mode);
                fprintf(stderr, "[SSSV][MALI] distancia de dibujado: %s\n",
                    (mode != 0) ? "completa (todo dibujado)" : "cercana (LOD y descarte de lejania originales)");
                lastDrawDistanceMode = mode;
                changed = true;
            }
        }

        // Texture filtering (VI present path reads userConfig.filtering).
        // The minimal render forces Nearest: the simplest present path.
        // 1.0-beta: "Texturas seguras" forces Nearest too.
        RT64::UserConfiguration::Filtering targetFiltering = RT64::UserConfiguration::Filtering::AntiAliasedPixelScaling;
        if (minimal || safeTextures) {
            targetFiltering = RT64::UserConfiguration::Filtering::Nearest;
        }
        else {
            switch (sssv::get_texture_filtering()) {
            case sssv::TextureFiltering::Nearest:
                targetFiltering = RT64::UserConfiguration::Filtering::Nearest;
                break;
            case sssv::TextureFiltering::Linear:
                targetFiltering = RT64::UserConfiguration::Filtering::Linear;
                break;
            case sssv::TextureFiltering::PixelScaling:
                targetFiltering = RT64::UserConfiguration::Filtering::AntiAliasedPixelScaling;
                break;
            }
        }
        if (app->userConfig.filtering != targetFiltering) {
            app->userConfig.filtering = targetFiltering;
            changed = true;
        }

        // Framebuffer copies RDRAM <-> GPU (M5 fallback path). The minimal
        // render disables them: on Mali-G68 the texel-buffer copy path is
        // the first thing the driver skips, and the game still draws without
        // it (it only loses copied effects, transitions and HUD).
        if (app->shaderLibrary != nullptr) {
            const bool targetCopies = !minimal && !safeTextures && (sssv::get_framebuffer_copy_mode() == sssv::FramebufferCopyMode::Automatic);
            if (app->shaderLibrary->framebufferCopies != targetCopies) {
                app->shaderLibrary->framebufferCopies = targetCopies;
                fprintf(stderr, "[SSSV][MALI] framebuffer copies %s\n", targetCopies ? "automatic" : "DISABLED by option");
                changed = true;
            }
        }

        // VSync (plume: FIFO when on, IMMEDIATE when off and supported,
        // FIFO otherwise; the swapchain recreates on the next present).
        if (app->swapChain != nullptr) {
            const bool targetVsync = sssv::get_vsync_enabled();
            if (maliVsyncEnabled != targetVsync) {
                app->swapChain->setVsyncEnabled(targetVsync);
                fprintf(stderr, "[SSSV][MALI] vsync %s\n", targetVsync ? "on (FIFO)" : "off (IMMEDIATE if supported, else FIFO)");
                maliVsyncEnabled = targetVsync;
                changed = true;
            }
            // 1.3 (F6/F8): modo VSync EFECTIVO en la swapchain. Si el
            // driver no ofrece IMMEDIATE, apagar VSync no cambia nada
            // visible y el log lo dice (antes no había forma de saberlo).
            const bool effectiveVsync = app->swapChain->isVsyncEnabled();
            if (effectiveVsync != lastEffectiveVsync) {
                fprintf(stderr, "[SSSV][MALI] vsync efectivo: %s\n",
                    effectiveVsync ? "FIFO (con VSync, o el driver no ofrece IMMEDIATE)" : "IMMEDIATE (sin VSync)");
                lastEffectiveVsync = effectiveVsync;
            }
        }

        // Texture quality (v0.3): three-point texture filtering. The
        // minimal render forces it off (exact N64 sampling, cheapest).
        // 1.0-beta: "Texturas seguras" forces it off too.
        {
            const bool targetThreePoint = !minimal && !safeTextures && (sssv::get_texture_quality() == sssv::TextureQuality::Smooth);
            if (app->userConfig.threePointFiltering != targetThreePoint) {
                app->userConfig.threePointFiltering = targetThreePoint;
                fprintf(stderr, "[SSSV][MALI] three-point texture filtering %s\n", targetThreePoint ? "on (suave)" : "off (original)");
                changed = true;
            }
        }

        // Safe-mode runtime overrides: no MSAA, no HDR, and no render above
        // the original 240p. (The no dual-source part cannot be switched
        // live — the shader cache is built once at startup — so it needs a
        // restart; the option text says so.) The minimal render implies the
        // same overrides.
        if (maliSafe || minimal) {
            if (app->userConfig.antialiasing != RT64::UserConfiguration::Antialiasing::None) {
                app->userConfig.antialiasing = RT64::UserConfiguration::Antialiasing::None;
                app->updateUserConfig(false);
                app->updateMultisampling();
                fprintf(stderr, "[SSSV][MALI] safe mode: MSAA forced off\n");
                changed = true;
            }
            if (app->userConfig.internalColorFormat != RT64::UserConfiguration::InternalColorFormat::Standard) {
                app->userConfig.internalColorFormat = RT64::UserConfiguration::InternalColorFormat::Standard;
                fprintf(stderr, "[SSSV][MALI] safe mode: HDR forced off (takes full effect after restart)\n");
                changed = true;
            }
            if ((app->userConfig.resolution != RT64::UserConfiguration::Resolution::Manual) ||
                (app->userConfig.resolutionMultiplier != 1.0)) {
                app->userConfig.resolution = RT64::UserConfiguration::Resolution::Manual;
                app->userConfig.resolutionMultiplier = 1.0;
                app->userConfig.downsampleMultiplier = 1;
                fprintf(stderr, "[SSSV][MALI] safe mode: render resolution capped at Original (1x)\n");
                resolutionChanged = true;
                changed = true;
            }
        }

        if (changed && (app->sharedQueueResources != nullptr)) {
            app->updateUserConfig(resolutionChanged);
        }
        return changed;
    }

    // v0.3 (Mali): automatic fallback. The renderer (RT64::maliFallbackLevel)
    // raises level 1 when whole scenes keep drawing nothing and level 2
    // when the minimal render did not help either. Polled once per display
    // list, on the game thread — the same thread update_config runs on.
    // Level 1 switches to the minimal render and stays there until the app
    // restarts; level 2 only logs what to do next (restart with safe mode
    // on so the shaders are rebuilt without dual-source blending).
    void maybe_apply_mali_fallback() {
        const uint32_t level = RT64::maliFallbackLevel();
        if ((level >= 1) && !maliFallbackActive) {
            maliFallbackActive = true;
            fprintf(stderr, "[SSSV][MALI] fallback automatico ACTIVADO: el driver saltaba todos los dibujos; render simple (res 1x, sin MSAA/HDR, sin copias de framebuffer, filtrado cercano). Se mantiene hasta reiniciar la app.\n");
            refresh_sprite_upscaling();
            apply_mali_render_options();
        }
        if ((level >= 2) && !maliFallbackLevel2Noted) {
            maliFallbackLevel2Noted = true;
            fprintf(stderr, "[SSSV][MALI] fallback NIVEL 2: el render simple TAMPOCO dibuja nada. Cierra y vuelve a abrir la app con «Modo seguro Mali» activado para reconstruir los shaders sin mezcla dual-source, y pasa el game.log.\n");
        }
    }

    void maybe_apply_unknown_ucode_fallback(const OSTask* task) {
        if (task == nullptr || task->t.type != M_GFXTASK) {
            return;
        }

        auto* rt64_context = dynamic_cast<recompui::renderer::RT64Context*>(inner.get());
        if (rt64_context == nullptr || rt64_context->app == nullptr) {
            return;
        }

        std::string ucode_name;
        UnknownGBIFallback fallback = get_unknown_gbi_fallback(rdram, task, &ucode_name);
        // v0.2: default an unrecognized ucode to S2D, not F3DEX. The USA 1.0
        // ROM contains no S2DEX ucode (only S2D 2.0H for 2D screens and
        // F3DEX 1.23 for 3D), so when the name cannot be read the 2D ucode
        // is the least-wrong guess for the title/menu screens where the
        // black-screen symptom occurs. (The task brief said S2DEX; the ROM
        // measurement says S2D — see INFORME_BUILD_v0.2_FINAL.md.)
        if (fallback == UnknownGBIFallback::None) {
            fallback = UnknownGBIFallback::S2D;
        }

        if (is_sssv_trace_ucode_enabled()) {
            fprintf(stderr,
                "[SSSV][UCODE][TASK_FALLBACK] task_ucode=0x%08X task_ucode_data=0x%08X read_name=\"%s\" chosen=%s active_before=%s\n",
                task->t.ucode & 0x3FFFFFF,
                task->t.ucode_data & 0x3FFFFFF,
                ucode_name.c_str(),
                unknown_gbi_fallback_name(fallback),
                unknown_gbi_fallback_name(active_fallback));
        }

        if (fallback == active_fallback) {
            return;
        }

        apply_unknown_gbi_fallback(rt64_context->app.get(), fallback);
        active_fallback = fallback;

        const char* fallback_name = unknown_gbi_fallback_name(fallback);
        if (ucode_name.empty()) {
            fprintf(stderr, "[SSSV] RT64 unknown ucode fallback -> %s (default)\n", fallback_name);
        }
        else {
            fprintf(stderr, "[SSSV] RT64 unknown ucode fallback -> %s for \"%s\"\n", fallback_name, ucode_name.c_str());
        }
    }
};
} // namespace

// RSP microcode - SSSV uses audio RSP
extern RspUcodeFunc aspMain;

RspUcodeFunc* get_rsp_microcode(const OSTask* task) {
    switch (task->t.type) {
    case M_AUDTASK:
        return aspMain;

    default:
        fprintf(stderr, "Unknown task: %" PRIu32 "\n", task->t.type);
        return nullptr;
    }
}

extern "C" void recomp_entrypoint(uint8_t* rdram, recomp_context* ctx);
// 1.1: entrypoint EU (renombrado eu_ en RecompiledFuncs_eu/; mismo valor
// 0x80125900, código distinto). get_rom_name() es la copia USA, una vez.
extern "C" void eu_recomp_entrypoint(uint8_t* rdram, recomp_context* ctx);
gpr get_entrypoint_address();
gpr eu_get_entrypoint_address();

// Array of supported GameEntry objects
// 1.1: UN SOLO APK con las dos regiones. El internal_name USA era
// "SILICON VALLEY" pero el ROM real dice "Silicon Valley" en 0x20 (igual
// que el EU): corregido para que un USA de otra versión se clasifique como
// IncorrectVersion y no como IncorrectRom (select_rom lo compara).
std::vector<recomp::GameEntry> supported_games = {
    {
        .rom_hash = 0x912A068AADB0D0C5ULL,
        .internal_name = "Silicon Valley",
        .display_name = "Space Station Silicon Valley",
        .game_id = u8"sssv.n64.us.1.0",
        .mod_game_id = "sssv",
        .tv_type = 1, // NTSC
        .save_type = recomp::SaveType::Eep4k, // SSSV uses EEPROM
        .thumbnail_bytes = std::span<const char>(),
        .is_enabled = true,
        .entrypoint_address = get_entrypoint_address(),
        .entrypoint = recomp_entrypoint,
        .on_init_callback = sssv::on_init,
    },
    {
        .rom_hash = 0x9113E8C8669617A4ULL,
        .internal_name = "Silicon Valley",
        .display_name = "Space Station Silicon Valley",
        .game_id = u8"sssv.n64.eu.1.0",
        .mod_game_id = "sssv",
        .tv_type = 2, // PAL (1.3 Fix C: antes NTSC=1 también para EU)
        .save_type = recomp::SaveType::Eep4k, // SSSV uses EEPROM
        .thumbnail_bytes = std::span<const char>(),
        .is_enabled = true,
        .entrypoint_address = eu_get_entrypoint_address(),
        .entrypoint = eu_recomp_entrypoint,
        .on_init_callback = sssv::on_init,
    },
};

#ifdef _WIN32

struct PreloadContext {
    HANDLE handle;
    HANDLE mapping_handle;
    SIZE_T size;
    PVOID view;
};

bool preload_executable(PreloadContext& context) {
    wchar_t module_name[MAX_PATH];
    GetModuleFileNameW(NULL, module_name, MAX_PATH);

    context.handle = CreateFileW(module_name, GENERIC_READ, FILE_SHARE_READ, nullptr, OPEN_EXISTING, FILE_ATTRIBUTE_NORMAL, nullptr);
    if (context.handle == INVALID_HANDLE_VALUE) {
        fprintf(stderr, "Failed to load executable into memory!");
        context = {};
        return false;
    }

    LARGE_INTEGER module_size;
    if (!GetFileSizeEx(context.handle, &module_size)) {
        fprintf(stderr, "Failed to get size of executable!");
        CloseHandle(context.handle);
        context = {};
        return false;
    }

    context.size = module_size.QuadPart;

    context.mapping_handle = CreateFileMappingW(context.handle, nullptr, PAGE_READONLY, 0, 0, nullptr);
    if (context.mapping_handle == nullptr) {
        fprintf(stderr, "Failed to create file mapping of executable!");
        CloseHandle(context.handle);
        context = {};
        return EXIT_FAILURE;
    }

    context.view = MapViewOfFile(context.mapping_handle, FILE_MAP_READ, 0, 0, 0);
    if (context.view == nullptr) {
        fprintf(stderr, "Failed to map view of executable!");
        CloseHandle(context.mapping_handle);
        CloseHandle(context.handle);
        context = {};
        return false;
    }

    DWORD pid = GetCurrentProcessId();
    HANDLE process_handle = OpenProcess(PROCESS_SET_QUOTA | PROCESS_QUERY_INFORMATION, FALSE, pid);
    if (process_handle == nullptr) {
        fprintf(stderr, "Failed to open own process!");
        CloseHandle(context.mapping_handle);
        CloseHandle(context.handle);
        context = {};
        return false;
    }

    SIZE_T minimum_set_size, maximum_set_size;
    if (!GetProcessWorkingSetSize(process_handle, &minimum_set_size, &maximum_set_size)) {
        fprintf(stderr, "Failed to get working set size!");
        CloseHandle(context.mapping_handle);
        CloseHandle(context.handle);
        context = {};
        return false;
    }

    if (!SetProcessWorkingSetSize(process_handle, minimum_set_size + context.size, maximum_set_size + context.size)) {
        fprintf(stderr, "Failed to set working set size!");
        CloseHandle(context.mapping_handle);
        CloseHandle(context.handle);
        context = {};
        return false;
    }

    if (VirtualLock(context.view, context.size) == 0) {
        fprintf(stderr, "Failed to lock view of executable! (Error: %08lx)\n", GetLastError());
        CloseHandle(context.mapping_handle);
        CloseHandle(context.handle);
        context = {};
        return false;
    }

    return true;
}

void release_preload(PreloadContext& context) {
    VirtualUnlock(context.view, context.size);
    CloseHandle(context.mapping_handle);
    CloseHandle(context.handle);
    context = {};
}

static LONG WINAPI top_level_exception_filter(EXCEPTION_POINTERS* info) {
    if (info && info->ExceptionRecord) {
        fprintf(stderr, "Unhandled exception 0x%08lX at %p\n",
            info->ExceptionRecord->ExceptionCode,
            info->ExceptionRecord->ExceptionAddress);
        fflush(stderr);

        SYSTEMTIME st{};
        GetLocalTime(&st);
        char dump_name[MAX_PATH];
        snprintf(dump_name, sizeof(dump_name),
            "SSSVRecompiled_crash_%04d%02d%02d_%02d%02d%02d.dmp",
            st.wYear, st.wMonth, st.wDay, st.wHour, st.wMinute, st.wSecond);

        HANDLE dump_file = CreateFileA(dump_name, GENERIC_WRITE, 0, nullptr, CREATE_ALWAYS, FILE_ATTRIBUTE_NORMAL, nullptr);
        if (dump_file != INVALID_HANDLE_VALUE) {
            MINIDUMP_EXCEPTION_INFORMATION dump_info{};
            dump_info.ThreadId = GetCurrentThreadId();
            dump_info.ExceptionPointers = info;
            dump_info.ClientPointers = FALSE;

            MiniDumpWriteDump(GetCurrentProcess(), GetCurrentProcessId(), dump_file, MiniDumpNormal, &dump_info, nullptr, nullptr);
            CloseHandle(dump_file);
            fprintf(stderr, "Wrote crash dump: %s\n", dump_name);
            fflush(stderr);
        }
    }
    return EXCEPTION_EXECUTE_HANDLER;
}

#elif defined(__linux__) || defined(APPLE)

struct PreloadContext {};

bool preload_executable(PreloadContext& context) {
    return true;
}

void release_preload(PreloadContext& context) {}

#else

struct PreloadContext {};

bool preload_executable(PreloadContext& context) {
    return false;
}

void release_preload(PreloadContext& context) {}

#endif

void enable_texture_pack(recomp::mods::ModContext& context, const recomp::mods::ModHandle& mod) {
    recompui::renderer::enable_texture_pack(context, mod);
}

void disable_texture_pack(recomp::mods::ModContext&, const recomp::mods::ModHandle& mod) {
    recompui::renderer::disable_texture_pack(mod);
}

void reorder_texture_pack(recomp::mods::ModContext&) {
    recompui::renderer::trigger_texture_pack_update();
}

void on_launcher_init(recompui::LauncherMenu* menu) {
    // 1.1.1 (B2): el launcher de fallback (modo de juego) debe usar el
    // game_id ACTIVO por hash/región, igual que el auto-start diferido.
    // Antes usaba siempre supported_games[0] (USA): con EU activa, pulsar
    // Start en el launcher arrancaba USA. Si la región activa no está en
    // la lista (no debería pasar), se cae a supported_games[0].
#if defined(__ANDROID__)
    const std::u8string active_game_id = sssv_android_active_game_id();
    const recomp::GameEntry* active_entry = nullptr;
    for (const auto& game : supported_games) {
        if (game.game_id == active_game_id) {
            active_entry = &game;
            break;
        }
    }
    if (active_entry == nullptr) {
        active_entry = &supported_games[0];
    }
#else
    const recomp::GameEntry* active_entry = &supported_games[0];
#endif
    auto game_options_menu = menu->init_game_options_menu(
        active_entry->game_id,
        active_entry->mod_game_id,
        active_entry->display_name,
        active_entry->thumbnail_bytes,
        recompui::GameOptionsMenuLayout::Right
    );

    game_options_menu->add_default_options();
    game_options_menu->set_width(30, recompui::Unit::Percent);

    // Anchor menu in lower-right corner; Start Game at top, Exit at bottom
    game_options_menu->set_align_items(recompui::AlignItems::FlexEnd);
    game_options_menu->set_flex_direction(recompui::FlexDirection::Column);

    for (auto option : game_options_menu->get_options()) {
        option->set_justify_content(recompui::JustifyContent::FlexEnd);
        option->set_border_radius(0);

        std::vector<recompui::Style*> hover_focus = { &option->hover_style, &option->focus_style };
        for (auto style : hover_focus) {
            style->set_background_color(recompui::theme::color::Transparent);
        }
    }

    // Anchor menu container to viewport right edge so menu stays at lower-right when window is resized
    recompui::Element* menu_container = menu->get_menu_container();
    menu_container->set_width(1440);
    menu_container->unset_left();
    menu_container->set_top(sssv::launcher_options_top_offset);
    menu_container->set_bottom(-sssv::launcher_options_top_offset);
    menu_container->set_right(0);   // right edge of container = right edge of viewport
    menu_container->set_translate_2D(0.0f, 0.0f, recompui::Unit::Percent);

    game_options_menu->unset_left();
    game_options_menu->set_bottom(sssv::launcher_options_top_offset);  // offset from bottom edge
    game_options_menu->set_right(sssv::launcher_options_right_position_start);  // offset from right edge

    menu->remove_default_title();

    sssv::launcher_animation_setup(menu);
}

int main(int argc, char** argv) {
#if defined(__ANDROID__)
    // Android port (Mali v0.1): stdout/stderr to logcat + SSSVRecompiled/logs/game.log,
    // and GameActivity's --data/--rom/--start arguments (upstream ignores argv).
    sssv_android_redirect_output();
    sssv_android_setup_data_dir(argc, argv);
    // 1.1.1 (B10a): ya no hay marcador .rom_validated_* (la ROM se
    // re-hashea siempre en start()/load_stored_rom()): no se fija versión
    // para el marcador.
#else
    (void)argc;
    (void)argv;
#endif
    // 1.0-beta: marcas de arranque ([SSSV][BOOT] en game.log). t+0 es la
    // entrada en main(); cada marca es el tiempo desde ahí, para medir
    // antes/después sin adivinar qué etapa retrasa la carga.
    fprintf(stderr, "[SSSV][BOOT] main() t+%lldms\n", sssv_boot_ms());

    recomp::Version project_version{};
    // 1.1.1 (B9): el chequeo de versión es solo una advertencia en log,
    // NUNCA un bloqueo: en 1.1 un version_string inválido hacía
    // EXIT_FAILURE donde v0.4 no comprobaba nada. version_string es una
    // constante de compilación ("1.1.1"), así que esto no debería disparar
    // nunca; si dispara, el arranque sigue igual.
    if (!recomp::Version::from_string(version_string, project_version)) {
        fprintf(stderr, "[SSSV][BOOT] AVISO: version_string inválida (\"%s\"): se sigue sin comprobar la versión.\n", version_string.c_str());
    }

    PreloadContext preload_context;
    bool preloaded = preload_executable(preload_context);

    if (!preloaded) {
        fprintf(stderr, "Failed to preload executable!\n");
    }

#ifdef _WIN32
    timeBeginPeriod(1);
    SetUnhandledExceptionFilter(top_level_exception_filter);

    for (int i = 1; i < argc; i++) {
        if (strcmp(argv[i], "--show-console") == 0) {
            if (GetConsoleWindow() == nullptr) {
                AllocConsole();
                freopen("CONIN$", "r", stdin);
                freopen("CONOUT$", "w", stderr);
                freopen("CONOUT$", "w", stdout);
            }
            setvbuf(stdout, nullptr, _IONBF, 0);
            setvbuf(stderr, nullptr, _IONBF, 0);
            break;
        }
    }

    SetConsoleOutputCP(CP_UTF8);
#endif

#ifdef _WIN32
    SDL_setenv("SDL_AUDIODRIVER", "wasapi", true);
#endif

#if defined(__linux__) && defined(RECOMP_FLATPAK)
    std::error_code ec;
    std::filesystem::current_path("/var/data", ec);
#endif

    NFD_Init();

    recompui::programconfig::set_program_name(sssv::program_name);
    recompui::programconfig::set_program_id(sssv::program_id);

    SDL_InitSubSystem(SDL_INIT_AUDIO);
    if (!reset_audio(48000)) {
#if defined(__ANDROID__)
        // 1.1 (F9): el menú culpaba a la ROM de un fallo de audio. Dejar el
        // motivo exacto en last_boot_error.txt antes de salir.
        sssv_android_write_boot_error("No se pudo abrir el audio del teléfono. Reinicia el teléfono y reintenta.");
#endif
        return EXIT_FAILURE;
    }
    fprintf(stderr, "[SSSV][BOOT] audio listo t+%lldms\n", sssv_boot_ms());

    std::u8string controller_db_path = (recompui::file::get_program_path() / "recompcontrollerdb.txt").u8string();
    if (SDL_GameControllerAddMappingsFromFile(reinterpret_cast<const char*>(controller_db_path.c_str())) < 0) {
        fprintf(stderr, "Failed to load controller mappings: %s\n", SDL_GetError());
    }

    recompui::register_primary_font("LDF-ComicSans.ttf", "LDFComicSans");
    recompui::register_extra_font("InterVariable.ttf");

    csdk::launcher_music::Config launcher_music_config{
        .wav_path = recompui::file::get_asset_path("launcher_music.wav"),
        .output_sample_rate = output_sample_rate,
        .output_channels = output_channels,
        .target_queue_ms = 200,
        .chunk_frames = 1024,
    };
    csdk::launcher_music::Callbacks launcher_music_callbacks{
        .is_launcher_visible = launcher_is_visible,
        .is_game_started = launcher_game_started,
        .get_queued_ms = launcher_get_queued_ms,
        .queue_audio = launcher_queue_audio,
        .start_playback = launcher_start_playback,
        .stop_playback = launcher_stop_playback,
    };

    // Initialize launcher music with Cellenseres SDK
    csdk::launcher_music::init(launcher_music_config, launcher_music_callbacks);
    csdk::launcher_music::set_enabled(true);
    // 1.0-beta: init() ya NO decodifica nada (el WAV de 21 MB se decodifica
    // en un hilo aparte; ver launcher_music.cpp). Esta marca es solo el
    // registro de la config, no la decodificación.
    fprintf(stderr, "[SSSV][BOOT] launcher music init t+%lldms (decode en hilo aparte)\n", sssv_boot_ms());

    recomp::register_config_path(recompui::file::get_app_folder_path());

    for (const auto& game : supported_games) {
        recomp::register_game(game);
    }

    recompui::register_ui_exports();

    recomptheme::set_custom_theme();

    // 1.1: los overlays/parches NO se registran aquí (1.0.1): el registro es
    // por región y la región solo se conoce tras validar la ROM
    // (sssv_android_select_rom_if_any, abajo). Registrar las dos a la vez
    // es imposible (sections_info global único: el segundo registro borra
    // el primero) y registrar dos veces rompe (manual_patch_symbols
    // duplicado -> quick_exit). sssv::register_region() se llama una sola
    // vez, justo antes de recomp::start().

    recompinput::players::set_single_player_mode(true);

    sssv::init_config();

    recompui::register_launcher_init_callback(on_launcher_init);
    recompui::register_launcher_update_callback(sssv::launcher_animation_update);

    recomp::rsp::callbacks_t rsp_callbacks{
        .get_rsp_microcode = get_rsp_microcode,
    };

    ultramodern::renderer::callbacks_t renderer_callbacks{
        .create_render_context = [](uint8_t* rdram, ultramodern::renderer::WindowHandle window_handle, bool developer_mode) -> std::unique_ptr<ultramodern::renderer::RendererContext> {
            RT64::RenderHookInit* before_init = RT64::GetRenderHookInit();
            RT64::RenderHookDraw* before_draw = RT64::GetRenderHookDraw();
            RT64::RenderHookDeinit* before_deinit = RT64::GetRenderHookDeinit();
            fprintf(stdout,
                "[CellenseresSDK] main: create_render_context begin dev_mode=%s hooks_before(init/draw/deinit)=%s/%s/%s\n",
                developer_mode ? "yes" : "no",
                before_init ? "set" : "null",
                before_draw ? "set" : "null",
                before_deinit ? "set" : "null");
            fflush(stdout);

            auto presentation_mode = ultramodern::renderer::PresentationMode::PresentEarly;

            // v0.2 (Mali): publish the safe-mode choice where RT64 setup can
            // read it before the shader cache is built (no dual-source, no
            // MSAA, no HDR in Application::setup). The config was loaded by
            // sssv::init_config() before this callback runs; if it was not,
            // the getter returns the safe Android default (on).
            {
                const bool mali_safe = sssv::get_mali_safe_mode_enabled();
                setenv("SSSV_MALI_SAFE_MODE", mali_safe ? "1" : "0", 1);
                // 1.1.1 (B8): Fix A también desde el primer workload.
                setenv("SSSV_FIX_A_RAWTEM", sssv::get_fix_a_rawtmem_enabled() ? "1" : "0", 1);
                fprintf(stdout, "[SSSV][MALI] safe mode %s (SSSV_MALI_SAFE_MODE=%s) — modo de render (Vulkan): %s\n",
                    mali_safe ? "ON" : "OFF", mali_safe ? "1" : "0",
                    mali_safe ? "Seguro (Mali)" : "Calidad");
                fflush(stdout);
            }

            // 1.3 (pre-carga): rutas del censo de shaders y de la caché de
            // pipelines del driver, en SSSVRecompiled/.rt64/, versionadas
            // por región y modo. Se fijan ANTES de construir el contexto
            // RT64: la caché de pipelines se carga al crear el dispositivo
            // Vulkan y el censo se graba en cada submit() de RT64.
            {
                const char* home = std::getenv("HOME");
                const std::string region = (sssv_android_active_game_id() == u8"sssv.n64.eu.1.0") ? "eu" : "us";
                const std::string mode = sssv::get_mali_safe_mode_enabled() ? "safe" : "quality";
                std::filesystem::path rt64_dir = (home != nullptr)
                    ? (std::filesystem::path(home) / ".rt64") : std::filesystem::path(".rt64");
                std::error_code ec;
                std::filesystem::create_directories(rt64_dir, ec);
                sssv_warmup_region = region;
                sssv_warmup_mode = mode;
                sssv_warmup_census_path = (rt64_dir / ("shader-census-" + region + "-" + mode + ".txt")).string();
                sssv_warmup_cache_path = (rt64_dir / ("vk-pipeline-cache-" + region + "-" + mode + ".bin")).string();
                setenv("SSSV_SHADER_CENSUS_PATH", sssv_warmup_census_path.c_str(), 1);
                setenv("SSSV_SHADER_CENSUS_HEADER", (region + " " + mode + " 1.3.0").c_str(), 1);
                setenv("SSSV_VK_PIPELINE_CACHE_PATH", sssv_warmup_cache_path.c_str(), 1);
                fprintf(stdout, "[SSSV][WARMUP] censo: %s | caché VK: %s\n",
                    sssv_warmup_census_path.c_str(), sssv_warmup_cache_path.c_str());
                fflush(stdout);
            }

            // 1.0-beta: aquí dentro se construye RT64 y su caché de shaders
            // (Application::setup + ubershaders; sin caché persistente en
            // disco — ver informe FPS_Y_CARGA_1.0-beta.md). Medido aparte
            // porque es la etapa que más tarda en frío.
            auto rt64_setup_start = std::chrono::steady_clock::now();
            auto inner_context = recompui::renderer::create_render_context(rdram, window_handle, presentation_mode, developer_mode);
            fprintf(stdout,
                "[SSSV][BOOT] create_render_context (RT64 setup + shader cache) %lldms\n",
                std::chrono::duration_cast<std::chrono::milliseconds>(
                    std::chrono::steady_clock::now() - rt64_setup_start).count());
            fflush(stdout);

            auto* rt64_context = dynamic_cast<recompui::renderer::RT64Context*>(inner_context.get());
            // 1.0-beta: el contador de FPS (update_gfx) lee los presents de aquí.
            if (rt64_context != nullptr && rt64_context->app != nullptr) {
                sssv_rt64_app = rt64_context->app.get();
            }
            fprintf(stdout,
                "[CellenseresSDK] main: create_render_context ready cast_rt64=%s app=%s rhi=%s device=%s\n",
                rt64_context ? "yes" : "no",
                (rt64_context && rt64_context->app) ? "set" : "null",
                (rt64_context && rt64_context->app && rt64_context->app->renderInterface) ? "set" : "null",
                (rt64_context && rt64_context->app && rt64_context->app->device) ? "set" : "null");
            fflush(stdout);

            csdk::launcher3d::install_render_hook_chain();
            csdk::launcher3d::prime_render_backend(
                (rt64_context && rt64_context->app && rt64_context->app->renderInterface) ? rt64_context->app->renderInterface.get() : nullptr,
                (rt64_context && rt64_context->app && rt64_context->app->device) ? rt64_context->app->device.get() : nullptr
            );

            RT64::RenderHookInit* after_init = RT64::GetRenderHookInit();
            RT64::RenderHookDraw* after_draw = RT64::GetRenderHookDraw();
            RT64::RenderHookDeinit* after_deinit = RT64::GetRenderHookDeinit();
            fprintf(stdout,
                "[CellenseresSDK] main: hooks_after_install init=%s draw=%s deinit=%s changed(init/draw/deinit)=%s/%s/%s\n",
                after_init ? "set" : "null",
                after_draw ? "set" : "null",
                after_deinit ? "set" : "null",
                (after_init != before_init) ? "yes" : "no",
                (after_draw != before_draw) ? "yes" : "no",
                (after_deinit != before_deinit) ? "yes" : "no");
            fflush(stdout);

            return std::make_unique<RT64CompatContext>(std::move(inner_context), rdram);
        },
    };

    ultramodern::gfx_callbacks_t gfx_callbacks{
        .create_gfx = create_gfx,
        .create_window = create_window,
        .update_gfx = update_gfx,
    };

    ultramodern::audio_callbacks_t audio_callbacks{
        .queue_samples = queue_samples,
        .get_frames_remaining = get_frames_remaining,
        .set_frequency = set_frequency,
    };

    ultramodern::input::callbacks_t input_callbacks{
        .poll_input = recompinput::poll_inputs,
        .get_input = recompinput::profiles::get_n64_input,
        .set_rumble = recompinput::set_rumble,
        .get_connected_device_info = get_connected_device_info,
    };

    ultramodern::events::callbacks_t thread_callbacks{
        .vi_callback = recompinput::update_rumble,
        .gfx_init_callback = nullptr,
    };

    ultramodern::error_handling::callbacks_t error_handling_callbacks{
        .message_box = recompui::message_box,
    };

    ultramodern::threads::callbacks_t threads_callbacks{
        .get_game_thread_name = sssv::get_game_thread_name,
    };

    recomp::mods::ModContentType texture_pack_content_type{
        .content_filename = "rt64.json",
        .allow_runtime_toggle = true,
        .on_enabled = enable_texture_pack,
        .on_disabled = disable_texture_pack,
        .on_reordered = reorder_texture_pack,
    };
    auto texture_pack_content_type_id = recomp::mods::register_mod_content_type(texture_pack_content_type);

    recomp::mods::register_mod_container_type("rtz", std::vector{ texture_pack_content_type_id }, false);

#if defined(__ANDROID__)
    // Android port (Mali v0.1): validate and store GameActivity's --rom file
    // (the in-game file dialog returns NFD_CANCEL on Android, so this is the
    // only way a ROM gets in). Config path and game are registered above.
    // 1.1: select_rom_if_any prueba USA y luego EU por hash y deja escrita
    // la región activa; si falla, el motivo exacto ya está en
    // logs/last_boot_error.txt (F2: nunca EXIT_FAILURE silencioso).
    // 1.2: ROM NO VÁLIDA YA NO ES EXIT_FAILURE (camino de cierre nº 2):
    // antes, main() salía antes de recomp::start() y la app volvía al
    // menú sin más (se veía como un cierre). Ahora se entra en
    // recomp::start() con destino launcher, como el PC con ROM inválida
    // (botón «Load ROM»): se registra la región por defecto (USA; la
    // activa la elige el frontend por hash cuando hay ROM válida) y se
    // marca el auto-start como rechazado para que la splash se quite al
    // presentar el launcher. NO se llama a start_game() aquí.
    if (!sssv_android_select_rom_if_any()) {
        fprintf(stderr, "[SSSV][BOOT] ROM no válida: se entra al launcher (sin EXIT_FAILURE) t+%lldms\n", sssv_boot_ms());
        sssv_auto_start_declined.store(true);
        sssv_android_write_boot_state("LAUNCHER");
        sssv::register_region(sssv_android_active_game_id());
    } else {
        fprintf(stderr, "[SSSV][BOOT] ROM validada t+%lldms\n", sssv_boot_ms());
        // 1.1: registrar SOLO la región activa (una vez por proceso).
        sssv::register_region(sssv_android_active_game_id());
    }
    sssv_android_write_boot_state("MOTOR");
#else
    sssv::register_region(u8"sssv.n64.us.1.0");
#endif
    // 1.0.1: NO se llama a recomp::start_game() aquí (1.0 FINAL lo hacía y
    // era la causa raíz: con game_status=Running antes de recomp::start(),
    // el hilo VI arrancaba sin modo dummy y hacía SIGSEGV; ver events.cpp).
    // El auto-start se dispara DESDE DENTRO de recomp::start(), en
    // update_gfx(), cuando el contexto RT64 ya existe (ver arriba): mismo
    // orden que el clic "Start Game" de 1.0-beta, sin launcher visible. Si
    // la ROM no es válida, update_gfx no arranca y queda el launcher.

    fprintf(stderr, "[SSSV][BOOT] recomp::start() t+%lldms (launcher + RT64 setup + shader cache)\n", sssv_boot_ms());
    recomp::start(
        project_version,
        {},
        rsp_callbacks,
        renderer_callbacks,
        audio_callbacks,
        input_callbacks,
        gfx_callbacks,
        thread_callbacks,
        error_handling_callbacks,
        threads_callbacks
    );

    csdk::launcher_music::shutdown();
    shutdown_launcher_audio_device();

    NFD_Quit();

    if (preloaded) {
        release_preload(preload_context);
    }

#ifdef _WIN32
    timeEndPeriod(1);
#endif

    return EXIT_SUCCESS;
}
