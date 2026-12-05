package com.cristhiantey.sssvrecompiled;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/**
 * The game's settings for a phone, in plain words. It edits the same files the game's own
 * menus do (general.json, graphics.json and sound.json in SSSVRecompiled/), which the game
 * reads when it starts.
 */
public class SettingsActivity extends Activity {
    private static final String TAG = "SssvRecomp";
    // 1.0-beta: paleta morada (antes naranja #F08A24). Sin naranja en toda la pantalla.
    private static final int PURPLE = 0xFF8B5CF6, PURPLE_LIGHT = 0xFFA78BFA,
        PURPLE_DARK = 0xFF6D28D9, MUTED = 0xFFC4B5FD, CARD_BG = 0xFF2A1650;
    // Tarjetas que entran con animación (fade + subida escalonada) al abrir Ajustes.
    private final List<View> animatedCards = new ArrayList<>();

    private JSONObject general, graphics, sound;
    private float density;

    // Graphics presets: resolution and antialiasing (the frame rate is chosen on its own).
    private enum Preset {
        PERFORMANCE("Fluido", "Resolución media (480p): lo más fluido, menos calor y batería."),
        BALANCED("Equilibrado", "Resolución según tu teléfono (960p en los potentes, 480p en los demás). Recomendado."),
        QUALITY("Calidad", "La resolución de la pantalla, con bordes suaves (antialiasing). Muy exigente.");

        final String label, description;

        Preset(String label, String description) {
            this.label = label;
            this.description = description;
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        density = getResources().getDisplayMetrics().density;
        general = read("general.json");
        graphics = read("graphics.json");
        sound = read("sound.json");
        // 1.3: migración de 20 FPS (eliminado: no tenía limitador y
        // presentaba a ~30): las instalaciones que lo tenían guardado pasan
        // a 30, el ritmo original del juego.
        try {
            if (graphics.optString("rr_option", "").equals("Manual")
                    && graphics.optInt("rr_manual_value", 60) < 30) {
                applyFrameRate(graphics, 30);
            }
        } catch (Exception e) {
            Log.w(TAG, "fps migration", e);
        }
        setContentView(build());
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            getWindow().setDecorFitsSystemWindows(false);
            WindowInsetsController controller = getWindow().getInsetsController();
            if (controller != null) {
                controller.hide(WindowInsets.Type.systemBars());
                controller.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        write("general.json", general);
        write("graphics.json", graphics);
        write("sound.json", sound);
    }

    // 1.3 (F7): los cambios se guardan al tocarlos (put con escritura
    // inmediata), no solo en onPause: si el sistema mata el launcher en
    // segundo plano, ya no se pierden. onPause sigue como respaldo.
    private void saveAll() {
        write("general.json", general);
        write("graphics.json", graphics);
        write("sound.json", sound);
    }

    /** «Mostrar FPS en pantalla»: el valor puede ser booleano JSON (1.3, lo
     * escribe el nativo) o la cadena "On"/"Off" de versiones anteriores. */
    static boolean showFpsOn(JSONObject generalJson) {
        Object value = generalJson.opt("android_show_fps");
        if (value instanceof Boolean) {
            return (Boolean) value;
        }
        return "On".equals(value);
    }

    /** true cuando el modo de render es Seguro (Mali): los presets de
     * calidad no tienen efecto y la UI debe decirlo (1.3 F2). */
    static boolean isSafeMode(JSONObject graphicsJson) {
        return !graphicsJson.optString("sssv_render_mode", "safe").equals("quality")
            && graphicsJson.optBoolean("sssv_mali_safe_mode", true);
    }

    // Once, the Balanced preset rather than the desktop's defaults (full resolution, MSAA and the
    // display's refresh rate, too much for a phone). Kept from then on.
    // SSSV: Balanced on Mali-G68 = 480p (2x, GpuInfo.isHighEnd() false), 60 FPS, no MSAA.
    // The game's own "2D Sprite Upscaling" option (sssv_2d_sprite_upscaling, upstream
    // default Upscaled) is NOT touched here; it stays at the upstream default unless the
    // player changes it in the game's Graphics menu.
    static void writeDefaults() {
        File marker = new File(MainActivity.gameFolder(), ".android_graphics_defaults");
        if (marker.exists()) {
            return;
        }
        JSONObject json = read("graphics.json");
        try {
            applyPreset(json, Preset.BALANCED);
            // 1.1: FPS por defecto según la región activa (USA 60, EU 50 PAL).
            applyFrameRate(json, MainActivity.activeIsEu() ? 50 : 60);
            // 1.2: modo de render por defecto Seguro (Mali) en Android.
            if (!json.has("sssv_render_mode")) {
                json.put("sssv_render_mode", "safe");
                json.put("sssv_mali_safe_mode", true);
            }
            // 1.0-beta: VSync activado por defecto (igual que el valor nativo
            // de sssv_vsync en config.cpp). Solo si aún no está guardado.
            if (!json.has("sssv_vsync")) {
                json.put("sssv_vsync", true);
            }
            if (!json.has("ar_option")) {
                json.put("ar_option", "Expand");
                json.put("hr_option", "Clamp16x9");
                json.put("wm_option", "Windowed");
                json.put("api_option", "Auto");
                json.put("hpfb_option", "Off");
                json.put("ds_option", 0);
                json.put("developer_mode", false);
            }
            write("graphics.json", json);
            marker.createNewFile();
        } catch (Exception e) {
            Log.w(TAG, "Couldn't write the graphics defaults", e);
        }
    }

    /**
     * Balanced renders at up to 4x the N64's 240 lines (960p) on fast GPUs and 2x (480p) on the rest
     * (GpuInfo), not at the screen's resolution: as sharp on a phone, and far less GPU work, so frame
     * rates hold steady. Quality keeps the screen's (this marker), which the game's own "Auto" means.
     */
    private static File nativeResolutionMarker() {
        return new File(MainActivity.gameFolder(), ".android_native_resolution");
    }

    /** The resolution scale the game should use instead of the screen's, or 0 for the screen's. */
    static int resolutionScale(int screenHeight) {
        JSONObject json = read("graphics.json");
        if (!json.optString("res_option", "Auto").equals("Auto") || nativeResolutionMarker().exists()) {
            return 0;
        }
        int screenScale = Math.max(1, screenHeight / 240);
        int scale = GpuInfo.isHighEnd() ? 4 : 2;
        return screenScale > scale ? scale : 0;
    }

    private static void applyPreset(JSONObject json, Preset preset) throws Exception {
        try {
            if (preset == Preset.QUALITY) {
                nativeResolutionMarker().createNewFile();
            } else {
                nativeResolutionMarker().delete();
            }
        } catch (Exception e) {
            Log.w(TAG, "Couldn't set the resolution marker", e);
        }
        switch (preset) {
            case PERFORMANCE:
                json.put("res_option", "Original2x");
                json.put("msaa_option", "None");
                break;
            case BALANCED:
                json.put("res_option", "Auto");
                json.put("msaa_option", "None");
                break;
            case QUALITY:
                json.put("res_option", "Auto");
                json.put("msaa_option", "MSAA2X");
                break;
        }
        if (!json.has("rr_option")) {
            applyFrameRate(json, 60);
        }
    }

    /**
     * 30 is the game's own rate (rr_option Original: RT64 presents every VI, no cap).
     * Anything else — 50, 60, the screen's faster rates — is RT64's manual rate
     * (rr_option Manual with rr_manual_value), whatever the screen runs at.
     * 1.3: 20 is gone (no limiter below the game's own rate; it presented at ~30).
     */
    private static void applyFrameRate(JSONObject json, int fps) throws Exception {
        if (fps == 30) {
            json.put("rr_option", "Original");
        } else {
            json.put("rr_option", "Manual");
            json.put("rr_manual_value", fps);
        }
    }

    /** The frame rate set (the Display option counts as the screen's maximum). */
    static int currentFrameRate(JSONObject json, int displayMax) {
        switch (json.optString("rr_option", "Manual")) {
            case "Original": return 30;
            case "Display": return displayMax;
            // 1.1: sin valor guardado, USA 60 / EU 50 PAL según la región activa.
            // 1.3: un 20 guardado de versiones anteriores pasa a 30 (20 eliminado).
            default: {
                int manual = json.optInt("rr_manual_value", MainActivity.activeIsEu() ? 50 : 60);
                return manual < 30 ? 30 : manual;
            }
        }
    }

    private Preset currentPreset() {
        String res = graphics.optString("res_option", "Auto");
        String msaa = graphics.optString("msaa_option", "None");
        if (res.equals("Original2x") || res.equals("Original")) {
            return Preset.PERFORMANCE;
        }
        if (!msaa.equals("None") || nativeResolutionMarker().exists()) {
            return Preset.QUALITY;
        }
        return Preset.BALANCED;
    }

    // The screen.

    private View build() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundResource(R.drawable.bg_launcher);

        LinearLayout bar = new LinearLayout(this);
        bar.setAlpha(0f);
        bar.animate().alpha(1f).setDuration(300).start();
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(24), dp(14), dp(24), dp(6));
        Button back = new Button(this);
        back.setText("‹  Volver");
        back.setAllCaps(false);
        back.setTextColor(Color.WHITE);
        back.setBackgroundResource(R.drawable.btn_secondary);
        back.setOnClickListener(v -> finish());
        bar.addView(back, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44)));
        TextView title = text("Ajustes", 24, Color.WHITE, true);
        title.setPadding(dp(18), 0, 0, 0);
        bar.addView(title);
        page.addView(bar);

        LinearLayout columns = new LinearLayout(this);
        columns.setOrientation(LinearLayout.HORIZONTAL);
        columns.setPadding(dp(16), 0, dp(16), dp(16));
        LinearLayout left = column(), right = column();
        columns.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        columns.addView(right, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(columns);
        page.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        // Graphics.
        LinearLayout card = card(left, "Gráficos");
        TextView presetDescription = text(currentPreset().description, 13, 0xFFC4B5FD, false);
        LinearLayout presets = new LinearLayout(this);
        Button[] presetButtons = new Button[Preset.values().length];
        // 1.3 (F2): en modo Seguro los presets NO tienen efecto (el motor
        // fija 240p/1x sin MSAA). Se desactivan y se dice por qué, en vez
        // de marcar «Calidad» mientras el render va a 1x.
        final boolean safeMode = isSafeMode(graphics);
        for (Preset preset : Preset.values()) {
            Button button = new Button(this);
            button.setText(preset.label);
            button.setAllCaps(false);
            button.setTextColor(Color.WHITE);
            presetButtons[preset.ordinal()] = button;
            button.setEnabled(!safeMode);
            button.setOnClickListener(v -> {
                try {
                    applyPreset(graphics, preset);
                } catch (Exception e) {
                    Log.w(TAG, "preset", e);
                }
                presetDescription.setText(preset.description);
                highlight(presetButtons, preset.ordinal());
            });
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(46), 1);
            params.setMargins(dp(3), 0, dp(3), 0);
            presets.addView(button, params);
        }
        highlight(presetButtons, currentPreset().ordinal());
        if (safeMode) {
            presetDescription.setText("Modo Seguro (Mali): la resolución está fijada a 240p (1x) y sin MSAA. "
                + "Los presets no tienen efecto aquí: cambia a Calidad para usarlos.");
        }
        card.addView(presets);
        card.addView(presetDescription);
        card.addView(frameRateRow());
        card.addView(renderModeRow());
        // 1.0-beta: VSync de verdad, no etiqueta. Es la opción sssv_vsync del
        // juego (graphics.json, booleano): con VSync, RT64 presenta en FIFO
        // (al ritmo de la pantalla); sin VSync, en IMMEDIATE si el driver lo
        // permite (main.cpp, apply_mali_render_options: recrea la swapchain
        // en el siguiente present). Se aplica en cuanto se cambia, sin
        // reiniciar. El valor por defecto (true) se escribe en writeDefaults.
        card.addView(toggle("VSync",
            "Sincroniza la imagen con la pantalla (sin tearing). Apagado: el juego presenta en cuanto puede si el driver lo permite; en pantallas de 60 Hz el modo PAL 50 va más suave sin VSync.",
            graphics.optBoolean("sssv_vsync", true),
            on -> put(graphics, "sssv_vsync", on)));
        // 1.0-beta: contador de FPS reales (presents de RT64, no la tasa de
        // la pantalla). Lo dibuja GameActivity; se aplica al abrir el juego.
        // 1.3 (F3): se guarda como booleano JSON, no "On"/"Off": el nativo
        // ya registra la clave y no la borra al guardar general.json.
        card.addView(toggle("Mostrar FPS en pantalla",
            "Contador pequeño arriba a la izquierda con los cuadros reales por segundo que presenta el juego.",
            showFpsOn(general),
            on -> put(general, "android_show_fps", on)));
        card.addView(toggle("Pantalla ancha", "Usa todo el ancho del teléfono en vez del 4:3 original.",
            !graphics.optString("ar_option", "Expand").equals("Original"),
            on -> put(graphics, "ar_option", on ? "Expand" : "Original")));

        // Vulkan: always the system's driver; no custom drivers in this build.

        // Sound.
        card = card(left, "Sonido");
        card.addView(slider("Volumen", sound.optInt("main_volume", 100), 0, 100, "%",
            value -> put(sound, "main_volume", value)));

        // Touch controls.
        card = card(right, "Controles táctiles");
        String visibility = general.optString("android_touch_visibility", "Auto");
        card.addView(toggle("Ocultar con un mando conectado",
            "Si conectas un mando Bluetooth o USB, los botones en pantalla desaparecen solos.",
            !visibility.equals("Always"),
            on -> put(general, "android_touch_visibility", on ? "Auto" : "Always")));
        card.addView(slider("Transparencia de los botones", general.optInt("android_touch_opacity", 60), 10, 100, "%",
            value -> put(general, "android_touch_opacity", value)));
        card.addView(toggle("Vibrar al tocar un botón", null,
            general.optString("android_touch_haptics", "On").equals("On"),
            on -> put(general, "android_touch_haptics", on ? "On" : "Off")));
        card.addView(text("Para mover o cambiar el tamaño de los botones, toca ✎ arriba en el juego.",
            13, 0xFFC4B5FD, false));

        // Motion and vibration.
        card = card(right, "Vibración");
        // 1.3 (F4): el giro por teléfono QUEDÓ FUERA: SSSV no tiene
        // R-Look/look_aim.cpp y sssv_android_take_gyro() nunca tuvo
        // consumidor, así que apuntar con el teléfono no hacía nada. Quedan
        // solo la vibración y su fuerza; ningún texto promete el giro.
        card.addView(toggle("Vibrar con el juego",
            "El teléfono vibra con los golpes y explosiones, como el Rumble Pak.",
            general.optString("android_phone_rumble", "On").equals("On"),
            on -> put(general, "android_phone_rumble", on ? "On" : "Off")));
        card.addView(slider("Fuerza de la vibración", general.optInt("rumble_strength", 25), 0, 100, "%",
            value -> put(general, "rumble_strength", value)));

        // Marca de agua «Cristhian Tey»: discreta, al pie, sin tapar nada.
        TextView watermark = text("Cristhian Tey  ·  SSSV arm64  ·  1.3", 12, 0xFF9A8AC2, false);
        watermark.setGravity(Gravity.CENTER);
        watermark.setPadding(0, dp(4), 0, dp(12));
        page.addView(watermark);
        // Entrada animada de las tarjetas: aparecen una tras otra, subiendo.
        for (int i = 0; i < animatedCards.size(); i++) {
            View cardView = animatedCards.get(i);
            cardView.setAlpha(0f);
            cardView.setTranslationY(dp(24));
            cardView.animate().alpha(1f).translationY(0f)
                .setStartDelay(80 + i * 70).setDuration(350).start();
        }
        return page;
    }

    // 1.2: los dos modos de render (Vulkan). RT64 no tiene backend OpenGL
    // en Android (solo Vulkan/Metal/D3D12), así que los dos modos son dos
    // perfiles de Vulkan: Calidad (dual-source, MSAA 2X, HDR Auto) y
    // Seguro (Mali) (sin dual-source, 1x, sin MSAA ni HDR, Nearest, sin
    // copias de framebuffer, sprites originales). Escribe
    // graphics.json: sssv_render_mode ("quality"|"safe", la fuente de
    // verdad del nativo) + sssv_mali_safe_mode + msaa/hpfb. El cambio de
    // modo reconstruye los shaders: aplica al volver a abrir el juego.
    private View renderModeRow() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(12), 0, dp(4));
        box.addView(text("Modo de render (Vulkan)", 16, Color.WHITE, false));
        TextView description = text("", 13, 0xFFC4B5FD, false);
        LinearLayout row = new LinearLayout(this);
        Button[] buttons = new Button[2];
        boolean safe = !graphics.optString("sssv_render_mode", "safe").equals("quality")
            && graphics.optBoolean("sssv_mali_safe_mode", true);
        String[] labels = {"Calidad", "Seguro (Mali)"};
        for (int i = 0; i < 2; i++) {
            final boolean modeSafe = (i == 1);
            final int index = i;
            Button button = new Button(this);
            button.setText(labels[i]);
            button.setAllCaps(false);
            button.setTextColor(Color.WHITE);
            button.setOnClickListener(v -> {
                try {
                    applyRenderMode(graphics, modeSafe);
                } catch (Exception e) {
                    Log.w(TAG, "render mode", e);
                }
                saveAll();
                Toast.makeText(SettingsActivity.this,
                    "Aplica al volver a abrir el juego", Toast.LENGTH_SHORT).show();
                description.setText(renderModeDescription(modeSafe));
                highlight(buttons, index);
            });
            buttons[i] = button;
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(44), 1);
            params.setMargins(dp(3), dp(6), dp(3), dp(4));
            row.addView(button, params);
        }
        highlight(buttons, safe ? 1 : 0);
        description.setText(renderModeDescription(safe));
        box.addView(row);
        box.addView(description);
        return box;
    }

    private static void applyRenderMode(JSONObject json, boolean safe) throws Exception {
        json.put("sssv_render_mode", safe ? "safe" : "quality");
        json.put("sssv_mali_safe_mode", safe);
        json.put("msaa_option", safe ? "None" : "MSAA2X");
        json.put("hpfb_option", safe ? "Off" : "Auto");
    }

    static String renderModeDescription(boolean safe) {
        if (safe) {
            return "Seguro (Mali): Vulkan con los ajustes seguros para Mali-G68 (sin mezcla dual-source, 1x, sin MSAA ni HDR). Recomendado. Aplica al volver a abrir el juego.";
        }
        return "Calidad: Vulkan con lo que el driver dice soportar (mezcla dual-source, MSAA 2X, HDR Auto). Si la pantalla se queda en negro o se cierra, vuelve a Seguro (Mali). Aplica al volver a abrir el juego.";
    }

    // The frame rate: 30, 50, 60 and the screen's faster rates, up to its maximum.
    private View frameRateRow() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(12), 0, dp(4));
        int max = FrameRates.displayMax(this);
        box.addView(text("Cuadros por segundo", 16, Color.WHITE, false));
        TextView description = text("", 13, 0xFFC4B5FD, false);
        TextView note = text("En Ajustes, el cambio aplica al volver a abrir el juego. "
            + "En la pausa sí se aplica al momento.", 13, 0xFFB9A8B8, false);
        java.util.List<Integer> rates = FrameRates.choices(this);
        LinearLayout row = new LinearLayout(this);
        Button[] buttons = new Button[rates.size()];
        int current = currentFrameRate(graphics, max);
        int selected = 0;
        for (int i = 0; i < rates.size(); i++) {
            final int fps = rates.get(i);
            final int index = i;
            Button button = new Button(this);
            button.setText(fps == max && fps > 60 ? fps + " (máx)" : String.valueOf(fps));
            button.setAllCaps(false);
            button.setTextColor(Color.WHITE);
            button.setOnClickListener(v -> {
                try {
                    applyFrameRate(graphics, fps);
                } catch (Exception e) {
                    Log.w(TAG, "fps", e);
                }
                saveAll();
                description.setText(frameRateDescription(fps));
                highlight(buttons, index);
            });
            buttons[i] = button;
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(44), 1);
            params.setMargins(dp(3), dp(6), dp(3), dp(4));
            row.addView(button, params);
            if (Math.abs(fps - current) < Math.abs(rates.get(selected) - current)) {
                selected = i;
            }
        }
        highlight(buttons, selected);
        description.setText(frameRateDescription(rates.get(selected)));
        box.addView(row);
        box.addView(description);
        box.addView(note);
        return box;
    }

    static String frameRateDescription(int fps) {
        if (fps <= 30) {
            return "Ritmo original del juego (sin interpolación). Lo más ligero.";
        }
        if (fps <= 50) {
            return "PAL (Europa, 50 Hz): Suavizado de movimiento — la interpolación RT64 re-renderiza el movimiento a 50. En pantallas de 60 Hz va más suave con VSync apagado.";
        }
        if (fps <= 60) {
            return "Suavizado de movimiento (interpolación RT64): 30 cuadros del juego → 60 presents. Recomendado.";
        }
        return "Suavizado de movimiento a lo que tu pantalla dé. Exigente: si el render no da abasto, RT64 salta cuadros interpolados (tirones).";
    }

    private void highlight(Button[] buttons, int selected) {
        for (int i = 0; i < buttons.length; i++) {
            if (i == selected) {
                buttons[i].setBackgroundResource(R.drawable.btn_primary);
                bounce(buttons[i]);
            } else {
                buttons[i].setBackgroundResource(R.drawable.btn_secondary);
            }
        }
    }

    // Rebote al elegir una opción: el botón se encoge un poco y vuelve (120 ms).
    private void bounce(View view) {
        view.animate().scaleX(0.94f).scaleY(0.94f).setDuration(90)
            .withEndAction(() -> view.animate().scaleX(1f).scaleY(1f).setDuration(140).start())
            .start();
    }

    // Building blocks.

    private interface OnToggle { void changed(boolean on); }
    private interface OnValue { void changed(int value); }

    private LinearLayout column() {
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(dp(8), 0, dp(8), 0);
        return column;
    }

    private LinearLayout card(LinearLayout parent, String title) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.panel);
        card.setPadding(dp(18), dp(14), dp(18), dp(14));
        TextView heading = text(title, 18, PURPLE_LIGHT, true);
        heading.setPadding(0, 0, 0, dp(8));
        card.addView(heading);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.setMargins(0, dp(8), 0, dp(8));
        parent.addView(card, params);
        animatedCards.add(card);
        return card;
    }

    private View toggle(String label, String description, boolean checked, OnToggle listener) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(0, dp(8), 0, dp(8));
        Switch toggle = new Switch(this);
        toggle.setText(label);
        toggle.setTextSize(16);
        toggle.setTextColor(Color.WHITE);
        toggle.setChecked(checked);
        toggle.setThumbTintList(ColorStateList.valueOf(PURPLE));
        toggle.setTrackTintList(ColorStateList.valueOf(0x668B5CF6));
        toggle.setOnCheckedChangeListener((b, on) -> listener.changed(on));
        row.addView(toggle);
        if (description != null) {
            row.addView(text(description, 13, 0xFFC4B5FD, false));
        }
        return row;
    }

    private View slider(String label, int value, int min, int max, String unit, OnValue listener) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(0, dp(8), 0, dp(8));
        TextView title = text(label + ": " + value + unit, 16, Color.WHITE, false);
        row.addView(title);
        SeekBar bar = new SeekBar(this);
        bar.setMin(min);
        bar.setMax(max);
        bar.setProgress(value);
        bar.setProgressTintList(ColorStateList.valueOf(PURPLE));
        bar.setThumbTintList(ColorStateList.valueOf(PURPLE_LIGHT));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                title.setText(label + ": " + progress + unit);
                listener.changed(progress);
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {}

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {}
        });
        row.addView(bar);
        return row;
    }

    private TextView text(String value, int sizeSp, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(sizeSp);
        view.setTextColor(color);
        if (bold) {
            view.setTypeface(Typeface.DEFAULT_BOLD);
        }
        return view;
    }

    private int dp(float value) {
        return Math.round(value * density);
    }

    // The files.

    // 1.3 (F7): put escribe el cambio en disco al momento (saveAll), no
    // solo en onPause: si el sistema mata el launcher, no se pierde.
    private void put(JSONObject json, String key, Object value) {
        try {
            json.put(key, value);
        } catch (Exception e) {
            Log.w(TAG, "Couldn't set " + key, e);
            return;
        }
        saveAll();
    }

    static JSONObject read(String name) {
        File file = new File(MainActivity.gameFolder(), name);
        if (file.isFile()) {
            try (InputStream in = new FileInputStream(file)) {
                return new JSONObject(new String(in.readAllBytes(), StandardCharsets.UTF_8));
            } catch (Exception e) {
                Log.w(TAG, "Couldn't read " + file, e);
            }
        }
        return new JSONObject();
    }

    private static void write(String name, JSONObject json) {
        writeFile(new File(MainActivity.gameFolder(), name), json);
    }

    private static void writeFile(File file, JSONObject json) {
        try (OutputStream out = new FileOutputStream(file)) {
            out.write(json.toString(4).getBytes(StandardCharsets.UTF_8));
        } catch (IOException | org.json.JSONException e) {
            Log.w(TAG, "Couldn't write " + file, e);
        }
    }
}
