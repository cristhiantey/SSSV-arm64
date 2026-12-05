package com.cristhiantey.sssvrecompiled;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;

import org.libsdl.app.SDLActivity;

import java.util.ArrayList;
import java.util.List;

/**
 * The game: SDL's activity, running main.cpp's main in libSssvRecomp.so, with the
 * on-screen controls over it.
 */
public class GameActivity extends SDLActivity {
    private TouchControlsView touchControls;

    // 1.0-beta: contador de FPS reales en pantalla (RT64 presentProfiler, no
    // la tasa de la pantalla). JNI en touch_controls.cpp.
    static native double nativeGetFps();
    // 1.3 (pre-carga): progreso del warmup de shaders [fase, listos, total]
    // (fase 1 uber, 2 censo, 3 hecho, 4 cancelado; total 0 = descubrimiento).
    static native int[] nativeWarmupProgress();
    // 1.3 (pre-carga): cancelar el warmup (el juego entra con lo compilado).
    static native void nativeCancelWarmup();
    // 1.3 (F8): detalle de FPS [fps, target RT64, VI, pantalla, interp 0/1,
    // cuadros interpolados saltados] para el contador en pantalla.
    static native double[] nativeFpsDetail();
    // 1.0 FINAL: true cuando RT64 presentó su primer fotograma (main.cpp).
    // Ya no quita la splash por sí solo (1.1.1 B1: un present dummy o del
    // launcher no es el juego); se conserva para diagnóstico.
    static native boolean nativeHasPresented();
    // 1.1.1 (B1): true cuando la splash ya puede quitarse: present DEL
    // JUEGO, o present cualquiera con el auto-start ya rechazado (el
    // destino es el launcher). JNI en touch_controls.cpp.
    static native boolean nativeShouldHideSplash();
    // 1.1 (F7): true solo cuando el primer present es DEL JUEGO (después
    // de start_game). boot_ok.txt solo se escribe con este flag.
    static native boolean nativeHasGamePresented();
    private TextView fpsOverlay;
    private Handler fpsHandler;
    private Runnable fpsRunnable;
    // 1.1: sondeo aparte para boot_ok.txt (independiente de la splash: el
    // launcher también presenta, y eso no es un arranque con éxito).
    private Handler bootOkHandler;
    private Runnable bootOkRunnable;
    private boolean bootOkWritten = false;

    // 1.0 FINAL: pantalla de carga propia (morada) mientras el juego
    // arranca: el launcher de PC ya no existe en el camino (auto-start
    // nativo), pero RT64 + la caché de shaders tardan unos segundos en
    // frío y sin esto se vería la pantalla negra. Se quita al primer
    // fotograma DEL JUEGO (1.1.1 B1: no con un present dummy/launcher); si
    // tarda más de 15 s, avisa; a los 60 s sin presentar (1.1.1 B4: antes
    // 25 s; el primer arranque en frío es el más lento y no hay caché de
    // shaders en disco) se convierte en vista de error con "Reintentar".
    // 1.3: mientras dura la pre-carga de shaders (barra real) no sale el
    // error de los 60 s: el warmup tiene tope propio de 30 s por fase.
    private android.view.View splashView;
    private TextView splashStatus;
    private ProgressBar warmupBar;
    private Button warmupCancelButton;
    private Handler splashHandler;
    private Runnable splashRunnable;
    private long splashStartedMs;
    // 1.1.1 (B5): inicio del arranque en tiempo de pared, para validar la
    // antigüedad de logs/last_boot_error.txt (un error viejo no es de este
    // intento).
    private long splashStartedWallMs;
    // 1.0.1: la vista de error de los 60 s ya se mostró.
    private boolean splashErrorShown = false;
    // 1.1.1 (B4): último estado de arranque visto y cuándo cambió, para
    // saber si "Reintentar" debe esperar (el arranque sigue avanzando) o
    // reiniciar de verdad.
    private String lastBootState = null;
    private long lastBootStateChangeMs = 0;
    private long splashErrorShownMs = 0;
    private Button splashRetryButton = null;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        // The log players can send (GameLog), before the game's library starts writing to it.
        GameLog.begin(this);
        // 1.0-beta: marcas de arranque. elapsedRealtime es ms desde el arranque
        // del teléfono (absoluto); los tiempos relativos entre etapas están en
        // las líneas [SSSV][BOOT] del propio log y en logs/boot.txt.
        GameLog.append("[BOOT] GameActivity onCreate (elapsedRealtime "
            + SystemClock.elapsedRealtime() + "ms)\n");
        GameLog.append(MainActivity.bootReport());
        // 1.1.1 (B5): cada arranque empieza sin errores ni estados viejos:
        // un last_boot_error.txt de un intento anterior no debe mostrarse
        // como si fuera de este, y un boot_state.txt viejo no debe pintar
        // un estado que ya no es. El nativo los vuelve a escribir si hace
        // falta (last_boot_error solo cuando hay un fallo de verdad).
        try {
            File logsDir = new File(MainActivity.gameFolder(), "logs");
            new File(logsDir, "last_boot_error.txt").delete();
            new File(logsDir, "boot_state.txt").delete();
            new File(logsDir, "boot_ok.txt").delete();
        } catch (Exception e) {
            // Sin limpieza: las validaciones de antigüedad cubren el resto.
        }
        // Vulkan: always the system's driver (volkInitialize in plume); no custom drivers.
        // The Balanced preset's resolution (SettingsActivity.resolutionScale), read by the renderer.
        try {
            android.util.DisplayMetrics metrics = getResources().getDisplayMetrics();
            int scale = SettingsActivity.resolutionScale(Math.min(metrics.widthPixels, metrics.heightPixels));
            android.system.Os.setenv("SSSV_RES_SCALE", Integer.toString(scale), true);
            GameLog.append("[android] GPU " + GpuInfo.renderer() + ", resolution scale "
                + (scale > 0 ? scale + "x" : "of the settings") + "\n");
        } catch (Exception e) {
            // The screen's resolution then.
        }
        super.onCreate(savedInstanceState);
        // Orientación v0.3: siempre horizontal, esté el teléfono como esté.
        // El manifiesto ya dice sensorLandscape, pero SDL lo anula en tiempo de
        // ejecución: al crear la ventana SDL pide FULL_USER (sin hint y con
        // ventana redimensionable) y con el teléfono derecho la actividad gira
        // a vertical. El hint SDL_HINT_ORIENTATIONS (capa nativa) es la primera
        // defensa; esta es la segunda, y cubre también el rato entre que la
        // actividad arranca y SDL crea la ventana.
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        // Draw under the camera cutout too: the game fills the whole screen.
        getWindow().getAttributes().layoutInDisplayCutoutMode =
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        if (mLayout != null) {
            touchControls = new TouchControlsView(this);
            touchControls.setOnSaveCopies(this::showSaveCopies);
            touchControls.setOnMenu(() -> new PauseMenu(this, touchControls).show());
            touchControls.setOnDeviceLost(this::onDeviceLost);
            addContentView(touchControls, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        hideSystemBars();
        // 1.0 FINAL: pantalla de carga morada sobre el juego hasta el primer
        // fotograma (ver showSplash/hideSplash). Se añade la última para
        // quedar por encima de los controles táctiles y del contador de FPS.
        showSplash();
        // 1.1 (F7): boot_ok.txt solo cuando el JUEGO presentó (no el
        // launcher ni el dummy del VI). Sondeo aparte cada 500 ms hasta
        // que ocurra; si el juego nunca arranca, no se escribe nada y
        // MainActivity cuenta el intento como fallo.
        bootOkHandler = new Handler(getMainLooper());
        bootOkRunnable = new Runnable() {
            @Override
            public void run() {
                if (bootOkWritten) {
                    return;
                }
                boolean gamePresented = false;
                try {
                    gamePresented = nativeHasGamePresented();
                } catch (Throwable e) {
                    // La librería nativa aún no está: seguir esperando.
                }
                if (gamePresented) {
                    writeBootOk();
                    return;
                }
                bootOkHandler.postDelayed(this, 500);
            }
        };
        bootOkHandler.post(bootOkRunnable);
        // The screen at least as fast as the game's frame rate.
        FrameRates.requestFor(this, SettingsActivity.currentFrameRate(
            SettingsActivity.read("graphics.json"), FrameRates.displayMax(this)));
        // 1.0-beta: contador de FPS reales en pantalla (Ajustes > Gráficos >
        // "Mostrar FPS en pantalla"). Arriba a la izquierda, sobre el juego.
        if (showFps()) {
            float density = getResources().getDisplayMetrics().density;
            fpsOverlay = new TextView(this);
            fpsOverlay.setTextColor(Color.WHITE);
            fpsOverlay.setTextSize(14);
            fpsOverlay.setBackgroundColor(0x80000000);
            fpsOverlay.setPadding(Math.round(8 * density), Math.round(4 * density),
                Math.round(8 * density), Math.round(4 * density));
            fpsOverlay.setText("— FPS");
            addContentView(fpsOverlay, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            fpsHandler = new Handler(getMainLooper());
            fpsRunnable = new Runnable() {
                @Override
                public void run() {
                    // 1.3 (F8): detalle de FPS: "60 FPS · interp" cuando la
                    // interpolación RT64 está activa; si el JNI falla, el
                    // contador simple de siempre.
                    String label = "— FPS";
                    try {
                        double[] detail = nativeFpsDetail();
                        if (detail != null && detail.length >= 6 && detail[0] > 0) {
                            label = ((int) Math.round(detail[0])) + " FPS"
                                + (detail[4] > 0 ? " · interp" : "");
                        }
                    } catch (Throwable ignored) {
                    }
                    if ("— FPS".equals(label)) {
                        try {
                            double fps = nativeGetFps();
                            label = fps > 0 ? ((int) Math.round(fps)) + " FPS" : "— FPS";
                        } catch (Throwable ignored) {
                        }
                    }
                    fpsOverlay.setText(label);
                    fpsHandler.postDelayed(this, 500);
                }
            };
        }
    }

    /** Ajustes > Gráficos > "Mostrar FPS en pantalla" (general.json).
     * 1.3 (F3): el valor puede ser booleano JSON o "On" de versiones
     * anteriores. */
    private boolean showFps() {
        try {
            return SettingsActivity.showFpsOn(SettingsActivity.read("general.json"));
        } catch (Exception e) {
            return false;
        }
    }

    // 1.0 FINAL: pantalla de carga propia. Morada, con el nombre del juego y
    // "Cristhian Tey", como la pantalla de inicio y los Ajustes. Tapa la
    // pantalla negra mientras RT64 arranca; abajo, un botón discreto para
    // volver al inicio sin esperar (sale al menú, no reintenta solo).
    private void showSplash() {
        float density = getResources().getDisplayMetrics().density;
        LinearLayout splash = new LinearLayout(this);
        splash.setOrientation(LinearLayout.VERTICAL);
        splash.setGravity(Gravity.CENTER);
        splash.setBackgroundColor(0xFF150826);
        int pad = Math.round(24 * density);
        splash.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(this);
        title.setText("SSSV arm64");
        title.setTextColor(Color.WHITE);
        title.setTextSize(34);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        title.setGravity(Gravity.CENTER);
        splash.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText("Space Station Silicon Valley");
        subtitle.setTextColor(0xFFA78BFA);
        subtitle.setTextSize(16);
        subtitle.setGravity(Gravity.CENTER);
        splash.addView(subtitle);

        splashStatus = new TextView(this);
        splashStatus.setText("Cargando el juego…");
        splashStatus.setTextColor(0xFFC4B5FD);
        splashStatus.setTextSize(16);
        splashStatus.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams statusParams = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        statusParams.setMargins(0, Math.round(28 * density), 0, 0);
        splash.addView(splashStatus, statusParams);

        // 1.3 (pre-carga): barra REAL del warmup de shaders: determinate
        // con el censo (X/Y), indeterminada en descubrimiento (primera
        // vez: aún no se sabe cuántos shaders tiene el primer nivel).
        warmupBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        warmupBar.setMax(100);
        warmupBar.setVisibility(android.view.View.GONE);
        LinearLayout.LayoutParams barParams = new LinearLayout.LayoutParams(
            Math.round(280 * density), ViewGroup.LayoutParams.WRAP_CONTENT);
        barParams.setMargins(0, Math.round(20 * density), 0, 0);
        splash.addView(warmupBar, barParams);

        warmupCancelButton = new Button(this);
        warmupCancelButton.setText("Cancelar pre-carga");
        warmupCancelButton.setAllCaps(false);
        warmupCancelButton.setTextColor(Color.WHITE);
        warmupCancelButton.setBackgroundResource(R.drawable.btn_secondary);
        warmupCancelButton.setVisibility(android.view.View.GONE);
        warmupCancelButton.setOnClickListener(v -> {
            try {
                nativeCancelWarmup();
            } catch (Throwable ignored) {
            }
            warmupCancelButton.setVisibility(android.view.View.GONE);
            if (splashStatus != null) {
                splashStatus.setText("Entrando sin terminar la pre-carga…");
            }
        });
        LinearLayout.LayoutParams cancelParams = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cancelParams.setMargins(0, Math.round(12 * density), 0, 0);
        splash.addView(warmupCancelButton, cancelParams);

        Button back = new Button(this);
        back.setText("‹  Volver al inicio");
        back.setAllCaps(false);
        back.setTextColor(Color.WHITE);
        back.setBackgroundResource(R.drawable.btn_secondary);
        back.setOnClickListener(v -> exitToStart());
        LinearLayout.LayoutParams backParams = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        backParams.setMargins(0, Math.round(32 * density), 0, 0);
        splash.addView(back, backParams);

        TextView watermark = new TextView(this);
        watermark.setText("Cristhian Tey");
        watermark.setTextColor(0xFF8A7BB8);
        watermark.setTextSize(12);
        watermark.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams markParams = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        markParams.setMargins(0, Math.round(24 * density), 0, 0);
        splash.addView(watermark, markParams);

        splashView = splash;
        addContentView(splash, new ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        splashStartedMs = SystemClock.elapsedRealtime();
        splashStartedWallMs = System.currentTimeMillis();
        splashHandler = new Handler(getMainLooper());
        splashRunnable = new Runnable() {
            @Override
            public void run() {
                if (splashView == null) {
                    return;
                }
                boolean shouldHide = false;
                try {
                    // 1.1.1 (B1): solo con present del juego (o del
                    // launcher cuando el auto-start se rechazó).
                    shouldHide = nativeShouldHideSplash();
                } catch (Throwable e) {
                    // La librería nativa aún no está: seguir esperando.
                }
                if (shouldHide) {
                    hideSplash();
                    return;
                }
                // 1.3 (pre-carga): barra real del warmup. Mientras la fase
                // es 1/2, el error de los 60 s NO sale: la pre-carga tiene
                // tope propio (30 s por fase) y el juego entra igual.
                boolean warmingUp = false;
                try {
                    int[] warmup = nativeWarmupProgress();
                    if (warmup != null && warmup.length >= 3 && (warmup[0] == 1 || warmup[0] == 2)) {
                        warmingUp = true;
                        if (warmupBar != null) {
                            warmupBar.setVisibility(android.view.View.VISIBLE);
                            if (warmup[2] > 0) {
                                warmupBar.setIndeterminate(false);
                                warmupBar.setProgress(Math.min(100, warmup[1] * 100 / warmup[2]));
                            } else {
                                warmupBar.setIndeterminate(true);
                            }
                        }
                        if (warmupCancelButton != null) {
                            warmupCancelButton.setVisibility(android.view.View.VISIBLE);
                        }
                        if (splashStatus != null && !splashErrorShown) {
                            splashStatus.setText(warmup[2] > 0
                                ? "Compilando shaders " + warmup[1] + "/" + warmup[2] + "…"
                                : "Compilando shaders… (" + warmup[1] + " listos)");
                        }
                    }
                } catch (Throwable ignored) {
                }
                if (!warmingUp) {
                    if (warmupBar != null) {
                        warmupBar.setVisibility(android.view.View.GONE);
                    }
                    if (warmupCancelButton != null) {
                        warmupCancelButton.setVisibility(android.view.View.GONE);
                    }
                }
                // 1.1: estados visibles en español desde logs/boot_state.txt
                // (nativo): ROM encontrada / verificada, motor, juego.
                String state = readBootState();
                if (state != null && !state.equals(lastBootState)) {
                    lastBootState = state;
                    lastBootStateChangeMs = SystemClock.elapsedRealtime();
                }
                if (state != null && splashStatus != null && !splashErrorShown && !warmingUp) {
                    String text = bootStateText(state);
                    if (text != null) {
                        splashStatus.setText(text);
                    }
                }
                long waited = SystemClock.elapsedRealtime() - splashStartedMs;
                // 1.1.1 (B4): el error llega a los 60 s, no a los 25 s.
                if (waited > 60000 && !splashErrorShown && !warmingUp) {
                    showSplashError();
                } else if (waited > 15000 && splashStatus != null && !splashErrorShown && state == null && !warmingUp) {
                    splashStatus.setText("Sigue cargando… si no entra, vuelve al inicio e inténtalo de nuevo.");
                }
                splashHandler.postDelayed(this, 250);
            }
        };
        splashHandler.post(splashRunnable);
    }

    private void hideSplash() {
        if (splashHandler != null && splashRunnable != null) {
            splashHandler.removeCallbacks(splashRunnable);
        }
        splashRunnable = null;
        if (splashView != null) {
            final android.view.View splash = splashView;
            splashView = null;
            splash.animate().alpha(0f).setDuration(300).withEndAction(() -> {
                ViewGroup parent = (ViewGroup) splash.getParent();
                if (parent != null) {
                    parent.removeView(splash);
                }
            }).start();
        }
    }

    /** 1.1 (F7): marca de éxito de arranque para MainActivity: solo cuando el juego presentó. */
    private void writeBootOk() {
        bootOkWritten = true;
        try {
            File logs = new File(MainActivity.gameFolder(), "logs");
            logs.mkdirs();
            try (OutputStream out = new FileOutputStream(new File(logs, "boot_ok.txt"))) {
                out.write(Long.toString(System.currentTimeMillis())
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
        } catch (Exception e) {
            // Sin marca: MainActivity decide por la salida normal.
        }
    }

    /** El estado de arranque del nativo (logs/boot_state.txt), o null si no hay. */
    private String readBootState() {
        try (java.io.InputStream in = new java.io.FileInputStream(
                new File(new File(MainActivity.gameFolder(), "logs"), "boot_state.txt"))) {
            String text = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).trim();
            return text.isEmpty() ? null : text;
        } catch (Exception e) {
            return null;
        }
    }

    /** Texto en español para un estado de logs/boot_state.txt, o null si no se reconoce. */
    private String bootStateText(String state) {
        if (state.startsWith("ROM_USA ")) {
            return "ROM encontrada: USA · " + formatBytes(state.substring(8)) + " bytes";
        }
        if (state.startsWith("ROM_EU ")) {
            return "ROM encontrada: Europa · " + formatBytes(state.substring(7)) + " bytes";
        }
        if (state.startsWith("ROM_VERIFICADA")) {
            return "ROM verificada ✓" + (state.length() > 15 ? " (" + state.substring(15).trim() + ")" : "");
        }
        if (state.equals("ROM_NO_VALIDA")) {
            String reason = readBootError();
            return reason != null ? reason : "ROM no válida.";
        }
        if (state.equals("MOTOR")) {
            return "Motor inicializando…";
        }
        if (state.equals("JUEGO")) {
            return "Juego cargando…";
        }
        if (state.equals("LAUNCHER")) {
            return "Launcher: elige una opción para entrar.";
        }
        if (state.equals("PRIMER_FOTOGRAMA")) {
            return "Primer fotograma…";
        }
        return null;
    }

    private static String formatBytes(String digits) {
        try {
            long n = Long.parseLong(digits.trim());
            return String.format(java.util.Locale.US, "%,d", n).replace(',', '.');
        } catch (Exception e) {
            return digits.trim();
        }
    }

    // 1.0.1: a los ~60 s sin primer fotograma del juego, la splash se
    // convierte en vista de error en español: el motivo si el nativo lo
    // dejó en logs/last_boot_error.txt, si no el mensaje genérico. Nunca
    // más una espera sin salida: "Volver al inicio" (ya estaba) y
    // "Reintentar" (1.1.1 B4: no reinicia si el arranque sigue avanzando).
    private void showSplashError() {
        if (splashErrorShown || splashView == null || splashStatus == null) {
            return;
        }
        splashErrorShown = true;
        splashErrorShownMs = SystemClock.elapsedRealtime();
        String reason = readBootError();
        splashStatus.setText(reason != null ? reason
            : "El juego no arrancó. Revisa que la ROM sea la correcta.");
        float density = getResources().getDisplayMetrics().density;
        Button retry = new Button(this);
        retry.setText("Reintentar");
        retry.setAllCaps(false);
        retry.setTextColor(Color.WHITE);
        retry.setBackgroundResource(R.drawable.btn_primary);
        retry.setOnClickListener(v -> onSplashRetry());
        splashRetryButton = retry;
        LinearLayout.LayoutParams retryParams = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        retryParams.setMargins(0, Math.round(16 * density), 0, 0);
        LinearLayout layout = (LinearLayout) splashView;
        // Antes de la marca "Cristhian Tey" (último hijo).
        layout.addView(retry, layout.getChildCount() - 1, retryParams);
    }

    // 1.1.1 (B4): "Reintentar" NO mata el proceso si el arranque sigue
    // avanzando (boot_state.txt cambió desde que se mostró el error, o
    // cambió hace menos de 10 s): el primer arranque en frío es lento y
    // matar el proceso lo tira a la basura. En ese caso se quita el botón,
    // se vuelve a esperar otros 60 s y se avisa con un Toast. Si el
    // arranque está parado, el reintento es manual: se marca para que
    // MainActivity NO lo cuente como fallo (el usuario ya sabe que falló
    // y está reintentando a propósito).
    private void onSplashRetry() {
        long now = SystemClock.elapsedRealtime();
        boolean stillAdvancing = lastBootStateChangeMs > splashErrorShownMs
            || (now - lastBootStateChangeMs < 10000 && lastBootState != null);
        if (stillAdvancing) {
            Toast.makeText(this, "El juego sigue cargando, espera un poco más.",
                Toast.LENGTH_LONG).show();
            if (splashRetryButton != null && splashView instanceof LinearLayout) {
                ((LinearLayout) splashView).removeView(splashRetryButton);
                splashRetryButton = null;
            }
            splashErrorShown = false;
            splashStartedMs = now;
            return;
        }
        try {
            getSharedPreferences("sssv_boot", MODE_PRIVATE).edit()
                .putBoolean("manual_retry_pending", true).apply();
        } catch (Exception e) {
            // Sin marca: el reintento contará como un intento normal.
        }
        restartWith(MainActivity.RESTART_ONLY);
    }

    /** El motivo de logs/last_boot_error.txt (nativo), o null si no hay o es viejo. */
    private String readBootError() {
        try {
            File error = new File(new File(MainActivity.gameFolder(), "logs"), "last_boot_error.txt");
            // 1.1.1 (B5): igual que MainActivity.readBootError(sinceMs):
            // un error anterior a este arranque no es de este intento.
            if (!error.isFile() || error.lastModified() < splashStartedWallMs) {
                return null;
            }
            try (java.io.InputStream in = new java.io.FileInputStream(error)) {
                String text = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).trim();
                return text.isEmpty() ? null : text;
            }
        } catch (Exception e) {
            return null;
        }
    }

    // Save copies (SaveSlots): the overlay's save button.

    void showSaveCopies() {
        float density = getResources().getDisplayMetrics().density;
        int pad = Math.round(16 * density);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(pad, pad / 2, pad, 0);

        TextView about = new TextView(this);
        about.setText("Una copia guarda tu partida tal como el juego la guardó en el último checkpoint "
            + "(no el momento exacto en que tocas Guardar). Al cargarla, el juego se reinicia: "
            + "elige tu partida en su menú para seguir desde ese checkpoint.");
        about.setTextColor(Color.LTGRAY);
        about.setTextSize(13);
        list.addView(about);

        AlertDialog dialog = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Copias de partida")
            .setView(list)
            .setNegativeButton("Cerrar", null)
            .create();

        for (int slot = 1; slot <= SaveSlots.COUNT; slot++) {
            final int n = slot;
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, pad, 0, 0);
            TextView label = new TextView(this);
            String when = SaveSlots.describe(n);
            String state = when == null ? "Vacío"
                : when + (SaveSlots.sameAsSave(n) ? "\nIgual a tu partida actual" : "");
            label.setText("Espacio " + n + "\n" + state);
            label.setTextColor(Color.WHITE);
            label.setTextSize(15);
            row.addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

            Button save = new Button(this);
            save.setText("Guardar");
            save.setAllCaps(false);
            save.setEnabled(SaveSlots.hasSave());
            save.setOnClickListener(v -> {
                try {
                    SaveSlots.save(n);
                    Toast.makeText(this, "Copia guardada en el espacio " + n, Toast.LENGTH_SHORT).show();
                } catch (IOException e) {
                    Toast.makeText(this, "No se pudo guardar la copia: " + e.getMessage(), Toast.LENGTH_LONG).show();
                }
                dialog.dismiss();
            });
            row.addView(save);

            Button load = new Button(this);
            load.setText("Cargar");
            load.setAllCaps(false);
            load.setEnabled(SaveSlots.hasSlot(n));
            load.setOnClickListener(v -> {
                dialog.dismiss();
                new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle("¿Cargar el espacio " + n + "?")
                    .setMessage((SaveSlots.sameAsSave(n)
                            ? "Esta copia es igual a tu partida actual: el juego no ha guardado nada desde entonces.\n\n"
                            : "")
                        + "El juego se reiniciará con esa copia. Después, elige tu partida en el menú del juego. "
                        + "Lo que hayas avanzado desde tu último checkpoint se perderá.")
                    .setNegativeButton("Cancelar", null)
                    .setPositiveButton("Cargar", (d, w) -> restartWith(n))
                    .show();
            });
            row.addView(load);
            list.addView(row);
        }
        if (!SaveSlots.hasSave()) {
            TextView none = new TextView(this);
            none.setText("Todavía no hay partida guardada: el juego guarda al llegar a un checkpoint.");
            none.setTextColor(0xFFF08A24);
            none.setTextSize(13);
            none.setPadding(0, pad, 0, 0);
            list.addView(none);
        }
        dialog.show();
    }

    /**
     * The renderer lost the GPU (the driver reset it: a fault, or a job that took too long, more
     * likely with the screen being recorded). Nothing more can be drawn, so the game starts again
     * from its last save.
     */
    private void onDeviceLost() {
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Error de la GPU")
            .setMessage("La GPU del teléfono se reinició y el juego no puede seguir dibujando. "
                + "Se volverá a abrir desde tu último guardado.\n\n"
                + "Si pasa seguido, prueba la calidad gráfica \"Fluido\".")
            .setCancelable(false)
            .setPositiveButton("Reiniciar el juego", (d, w) -> restartWith(MainActivity.RESTART_ONLY))
            .setNegativeButton("Salir al inicio", (d, w) -> restartWith(0))
            .show();
    }

    /**
     * Ends the game, and the start screen restores the copy (if any, or plays again with
     * RESTART_ONLY). The game's process just ends: waiting for the game to wind down hangs once
     * the renderer has lost the GPU. Its save is already written (librecomp writes it at once).
     */
    /** Back to the start screen: the game's process ends at once (see restartWith). */
    void exitToStart() {
        restartWith(0);
    }

    /** 1.3 (F5): reiniciar el juego con la misma partida (lo usa la pausa
     * cuando cambia el modo de render, que solo aplica al reiniciar). */
    public void restartGame() {
        restartWith(MainActivity.RESTART_ONLY);
    }

    private void restartWith(int slot) {
        Intent intent = new Intent(this, MainActivity.class);
        if (slot != 0) {
            intent.putExtra(MainActivity.EXTRA_RESTORE_SLOT, slot);
        } else {
            // 1.0 FINAL: salida normal al inicio (pausa ☰, botón de la
            // pantalla de carga, error de GPU): quedarse en el menú, sin
            // volver a entrar solo al juego. Con una copia o un reinicio
            // (slot != 0) no se pone: el inicio restaura y entra directo.
            intent.putExtra(MainActivity.EXTRA_SHOW_MENU, true);
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(intent);
        android.os.Process.killProcess(android.os.Process.myPid());
    }

    // The phone's gyro only while the game shows.
    @Override
    protected void onPause() {
        if (fpsHandler != null && fpsRunnable != null) {
            fpsHandler.removeCallbacks(fpsRunnable);
        }
        if (touchControls != null) {
            touchControls.pauseSensors();
        }
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (touchControls != null && touchControls.isAttachedToWindow()) {
            touchControls.resumeSensors();
        }
        if (fpsHandler != null && fpsRunnable != null) {
            fpsHandler.post(fpsRunnable);
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (splashHandler != null && splashRunnable != null) {
            splashHandler.removeCallbacks(splashRunnable);
        }
        if (bootOkHandler != null && bootOkRunnable != null) {
            bootOkHandler.removeCallbacks(bootOkRunnable);
        }
        // The game runs in its own process (":game" in the manifest): end it with the game,
        // so the next one starts clean (SDL and the runtime only start once per process).
        if (isFinishing()) {
            System.exit(0);
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            hideSystemBars();
        }
    }

    /** Immersive: no status or navigation bar; a swipe from an edge shows them for a moment. */
    private void hideSystemBars() {
        getWindow().setDecorFitsSystemWindows(false);
        WindowInsetsController controller = getWindow().getInsetsController();
        if (controller != null) {
            controller.hide(WindowInsets.Type.systemBars());
            controller.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        }
    }

    @Override
    protected String[] getLibraries() {
        return new String[] { "SDL2", "SssvRecomp" };
    }

    /**
     * Orientación v0.3: SDL (SDLActivity.setOrientation) llama a este método
     * cada vez que crea la ventana o cambia su tamaño, y su lógica por defecto
     * (sin hint, ventana redimensionable) pide FULL_USER, que gira la
     * actividad a vertical con el teléfono derecho. SDLActivity lo documenta
     * como sobreescribible ("This can be overridden") y lo invoca sobre
     * mSingleton, que es esta actividad, así que esta anulación intercepta
     * todas sus peticiones: el juego queda siempre en horizontal
     * (sensorLandscape: horizontal normal o girado 180°, nunca vertical),
     * sin depender de cómo se sostenga el teléfono ni de la rotación
     * automática. Si algún día se quiere horizontal fijo sin giro de 180°,
     * cambiar SENSOR_LANDSCAPE por SCREEN_ORIENTATION_LANDSCAPE aquí, en el
     * hint nativo y en el manifiesto.
     */
    @Override
    public void setOrientationBis(int w, int h, boolean resizable, String hint) {
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
    }

    @Override
    protected String[] getArguments() {
        File folder = MainActivity.gameFolder();
        List<String> args = new ArrayList<>();
        args.add("--data");
        args.add(folder.getAbsolutePath());
        // MainActivity is the launcher: straight into the game.
        args.add("--start");
        // 1.1: la región activa (por hash de la ROM en el nativo; Java solo
        // indica la preferencia). El nativo prueba esa región primero.
        args.add("--region");
        args.add(MainActivity.activeRegion());
        // The ROM picked on the start screen is checked and kept the first time.
        File rom = new File(folder, MainActivity.activeRomFile());
        if (rom.isFile()) {
            args.add("--rom");
            args.add(rom.getAbsolutePath());
        }
        return args.toArray(new String[0]);
    }
}
