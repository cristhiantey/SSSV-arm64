package com.cristhiantey.sssvrecompiled;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageInfo;
import android.content.res.AssetManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * The start screen: pick the ROM, turn mods on and off, and play (GameActivity).
 *
 * Everything lives in SSSVRecompiled/ at the root of the shared storage
 * (/storage/emulated/0): the ROM, mods, saves, settings, and the game's menus' assets.
 * Reading and writing it takes "All files access", which this asks for first.
 */
public class MainActivity extends Activity {
    private static final String TAG = "SssvRecomp";
    private static final int PICK_ROM = 1, PICK_MODS = 2;
    // GameActivity asks for a save copy (SaveSlots) to be restored and the game started again.
    static final String EXTRA_RESTORE_SLOT = "restore_slot";
    // 1.0 FINAL: GameActivity asks to stay on this menu when the player
    // leaves the game (pause ☰, splash, GPU error) instead of going straight
    // back in. Without it, the auto-start below would re-enter at once and
    // the player could never reach ROM / Mods / Settings / Report.
    static final String EXTRA_SHOW_MENU = "show_menu";
    // For EXTRA_RESTORE_SLOT: start the game again without restoring a copy.
    static final int RESTART_ONLY = -1;
    // The ROM the game keeps once it has checked it (librecomp's stored_filename()).
    // 1.1: UN SOLO APK con las dos regiones: cada región guarda su ROM con
    // su propio nombre (game_id + ".z64") y no se pisan. La región activa
    // vive en SSSVRecompiled/active_region.txt ("us" o "eu") y la elige el
    // hash de la ROM, nunca el nombre interno de cabecera 0x20 (es
    // "Silicon Valley" en AMBAS ROM).
    private static final String STORED_ROM_US = "sssv.n64.us.1.0.z64";
    private static final String STORED_ROM_EU = "sssv.n64.eu.1.0.z64";
    static final String ROM_FILE_US = "rom-us.z64";
    static final String ROM_FILE_EU = "rom-eu.z64";
    // SSSV 1.0 USA y EU, librecomp rom_hash (upstream src/main/main.cpp,
    // supported_games[]): USA 0x912A068AADB0D0C5, EU 0x9113E8C8669617A4.
    // 1.3 (Fix A/H1): Java ya NO mira solo la cabecera: también el SHA-1
    // del dump 1.0 verificado. Cualquier EU 1.0 de otro dump pasa la
    // cabecera (NSVP) y el nativo la rechazaba en silencio al arrancar.
    private static final String SSSV_US_SHA1 = "e5e09205aa743a9e5043a42df72adc379c746b0b";
    private static final String SSSV_EU_SHA1 = "23710541bb3394072740b0f0236a7cb1a7d41531";
    private static final long SSSV_ROM_SIZE = 8388608L;
    private static final String SSSV_INTERNAL_NAME = "Silicon Valley";

    /** Región activa ("us" o "eu"), del archivo active_region.txt o inferida de lo que hay guardado. */
    static String activeRegion() {
        String region = readText(new File(gameFolder(), "active_region.txt"));
        if (region != null) {
            region = region.trim();
            if (region.equals("us") || region.equals("eu")) {
                return region;
            }
        }
        boolean us = new File(gameFolder(), STORED_ROM_US).isFile()
            || new File(gameFolder(), ROM_FILE_US).isFile();
        boolean eu = new File(gameFolder(), STORED_ROM_EU).isFile()
            || new File(gameFolder(), ROM_FILE_EU).isFile();
        if (eu && !us) {
            return "eu";
        }
        return "us";
    }

    static void setActiveRegion(String region) {
        if (!region.equals("us") && !region.equals("eu")) {
            return;
        }
        try (OutputStream out = new FileOutputStream(new File(gameFolder(), "active_region.txt"))) {
            out.write(region.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            Log.w(TAG, "Couldn't write active_region.txt", e);
        }
    }

    static boolean activeIsEu() {
        return activeRegion().equals("eu");
    }

    static String activeRomFile() {
        return activeIsEu() ? ROM_FILE_EU : ROM_FILE_US;
    }

    static String activeStoredRom() {
        return activeIsEu() ? STORED_ROM_EU : STORED_ROM_US;
    }

    static String activeSaveName() {
        return activeIsEu() ? "sssv.n64.eu.1.0.bin" : "sssv.n64.us.1.0.bin";
    }

    static String regionName(String region) {
        return region.equals("eu") ? "Europa" : "USA";
    }

    // 1.0-beta (carga rápida): cuántos assets se copiaron o se saltaron en
    // prepareFolder, para logs/boot.txt (el game log lo escribe otro proceso).
    private static int bootAssetsCopied, bootAssetsSkipped;

    private TextView romStatus;
    private Button play, romButton, modsButton;
    // 1.3 (Fix E): selector de región (USA/Europa), visible solo con las
    // dos ROM guardadas.
    private android.view.View regionRow;
    private Button regionUsButton, regionEuButton;
    private boolean busy = false;
    // 1.0 FINAL: true cuando hay que quedarse en este menú (el jugador salió
    // del juego) en vez de entrar directo. Se lee del intent en onCreate y
    // onNewIntent; un inicio en frío no lo trae, así que entra directo.
    private boolean showMenu = false;
    // 1.0.1: contador persistente de arranques fallidos (SharedPreferences,
    // no campo de instancia: MainActivity se recrea y el campo se perdía).
    // Dos fallos seguidos -> no más auto-start, quedarse en el menú.
    private android.content.SharedPreferences bootPrefs;
    // 1.0.1: hay un rom.z64 heredado de 1.0 de la OTRA región.
    private boolean legacyOtherRegionRom = false;
    // 1.1 (F16): prepareFolder falló a medias: no auto-arrancar y quedarse
    // en el menú con el error.
    private boolean prepareFailed = false;
    private String prepareError = null;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // Orientación v0.3: el menú siempre en horizontal, como el juego.
        // El manifiesto ya dice sensorLandscape; esta petición en tiempo de
        // ejecución lo hace explícito y lo mantiene aunque el manifiesto
        // cambiara. (GameActivity necesita además su propia anulación porque
        // SDL reescribe la orientación al crear la ventana; aquí no hay SDL.)
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        setContentView(R.layout.activity_main);
        bootPrefs = getSharedPreferences("sssv_boot", MODE_PRIVATE);
        romStatus = findViewById(R.id.rom_status);
        play = findViewById(R.id.play);
        romButton = findViewById(R.id.rom);
        modsButton = findViewById(R.id.mods);
        // 1.3 (Fix E): selector de región visible con las dos ROM.
        regionRow = findViewById(R.id.region_row);
        regionUsButton = findViewById(R.id.region_us);
        regionEuButton = findViewById(R.id.region_eu);
        regionUsButton.setOnClickListener(v -> {
            setActiveRegion("us");
            updateRomStatus();
            Toast.makeText(this, "Región activa: USA", Toast.LENGTH_SHORT).show();
        });
        regionEuButton.setOnClickListener(v -> {
            setActiveRegion("eu");
            updateRomStatus();
            Toast.makeText(this, "Región activa: Europa", Toast.LENGTH_SHORT).show();
        });
        play.setOnClickListener(v -> startGame());
        romButton.setOnClickListener(v -> pickRom());
        modsButton.setOnClickListener(v -> showMods());
        findViewById(R.id.settings).setOnClickListener(v ->
            startActivity(new Intent(this, SettingsActivity.class)));
        findViewById(R.id.report).setOnClickListener(v -> sendReport());
        // SSSV v0.1 is arm64-v8a only: there is no 32-bit build, so no 32-bit notice.
        // (The donor's 32-bit dialog — which also mentioned GPU drivers — was removed.)
        showMenu = getIntent() != null && getIntent().getBooleanExtra(EXTRA_SHOW_MENU, false);
        restoreIfAsked(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        showMenu = intent != null && intent.getBooleanExtra(EXTRA_SHOW_MENU, false);
        restoreIfAsked(intent);
    }

    /** Once the game's process has ended (it would write its own save), the copy, and play. */
    private void restoreIfAsked(Intent intent) {
        int slot = intent != null ? intent.getIntExtra(EXTRA_RESTORE_SLOT, 0) : 0;
        if (slot == 0) {
            return;
        }
        intent.removeExtra(EXTRA_RESTORE_SLOT);
        busy = true;
        setButtonsEnabled(false);
        romStatus.setText(slot > 0 ? "Cargando la copia " + slot + "…" : "Reiniciando el juego…");
        new Thread(() -> {
            android.app.ActivityManager manager = (android.app.ActivityManager) getSystemService(ACTIVITY_SERVICE);
            String gameProcess = getPackageName() + ":game";
            for (int i = 0; i < 50; i++) {
                boolean running = false;
                List<android.app.ActivityManager.RunningAppProcessInfo> processes = manager.getRunningAppProcesses();
                if (processes != null) {
                    for (android.app.ActivityManager.RunningAppProcessInfo process : processes) {
                        running |= gameProcess.equals(process.processName);
                    }
                }
                if (!running) {
                    break;
                }
                try {
                    Thread.sleep(100);
                } catch (InterruptedException e) {
                    break;
                }
            }
            String error = null;
            if (slot > 0) {
                try {
                    SaveSlots.restore(slot);
                } catch (IOException e) {
                    error = "No se pudo cargar la copia: " + e.getMessage();
                }
            }
            String message = error;
            runOnUiThread(() -> {
                busy = false;
                updateRomStatus();
                if (message != null) {
                    Toast.makeText(this, message, Toast.LENGTH_LONG).show();
                } else {
                    if (slot > 0) {
                        Toast.makeText(this, "Copia " + slot + " cargada: elige tu partida en el menú del juego.",
                            Toast.LENGTH_LONG).show();
                    }
                    startGame();
                }
            });
        }).start();
    }

    @Override
    protected void onResume() {
        super.onResume();
        hideSystemBars();
        if (!Environment.isExternalStorageManager()) {
            askForStorage();
            return;
        }
        prepareFailed = false;
        prepareError = null;
        try {
            prepareFolder(gameFolder());
        } catch (IOException e) {
            Log.e(TAG, "Couldn't prepare " + gameFolder(), e);
            prepareFailed = true;
            prepareError = "No se pudo preparar " + gameFolder() + ": " + e.getMessage();
            romStatus.setText(prepareError);
        }
        updateRomStatus();
        // 1.0.1: si se volvió de un arranque, anotar si falló (ver
        // noteLastStartOutcome) antes de decidir si se reintenta solo.
        noteLastStartOutcome();
        // 1.0 FINAL: con una ROM válida guardada, entrar directo al juego.
        maybeAutoStart();
    }

    // 1.0 FINAL: con una ROM válida guardada, entrar directo al juego sin
    // que el jugador toque nada. No se entra si hay que quedarse en el menú
    // (showMenu: el jugador salió del juego) o si algo está en marcha (busy:
    // restaurando una copia o copiando una ROM).
    // 1.0.1: el anti-bucle ya no es el campo lastAutoStartMs (se perdía al
    // recrearse MainActivity) sino el contador persistente de
    // noteLastStartOutcome: con 2 fallos seguidos no se reintenta solo y el
    // menú explica qué hacer; con 1 fallo se avisa y se espera a JUGAR.
    private void maybeAutoStart() {
        if (showMenu || busy || prepareFailed || !hasRom()) {
            return;
        }
        int failures = bootPrefs.getInt("auto_start_failures", 0);
        // 1.1 (F2/F12): si el nativo dejó el motivo exacto en
        // logs/last_boot_error.txt, mostrarlo en vez del texto genérico.
        String bootError = readBootError(bootPrefs.getLong("last_start_ms", 0));
        if (failures >= 2) {
            romStatus.setText(bootError != null
                ? "El juego no arrancó dos veces seguidas. No se reintentará solo.\n" + bootError
                : "El juego no arrancó dos veces seguidas. No se reintentará solo. "
                + "Revisa que la ROM sea la USA o la Europa de Space Station Silicon Valley "
                + "o toca «Elegir ROM» para cambiarla.");
            return;
        }
        if (failures == 1) {
            romStatus.setText(bootError != null
                ? "El juego no arrancó.\n" + bootError
                : "El juego no arrancó. Revisa que la ROM sea la USA o la Europa de Space Station "
                + "Silicon Valley y toca JUGAR para intentarlo de nuevo.");
            return;
        }
        startGame();
    }

    /** El motivo exacto del último fallo (logs/last_boot_error.txt, nativo), o null si no hay o es viejo. */
    private String readBootError(long sinceMs) {
        try {
            File error = new File(new File(gameFolder(), "logs"), "last_boot_error.txt");
            if (!error.isFile() || (sinceMs > 0 && error.lastModified() < sinceMs)) {
                return null;
            }
            String text = readText(error);
            return text != null && !text.trim().isEmpty() ? text.trim() : null;
        } catch (Exception e) {
            return null;
        }
    }

    // 1.0.1: al volver a este menú, decidir si el último arranque falló.
    // Señales: el juego llegó a presentar (GameActivity escribe
    // logs/boot_ok.txt al quitar la splash) -> no fue fallo y el contador
    // se pone a cero; si no presentó y se volvió sin pasar por el menú de
    // pausa (showMenu) -> fallo de arranque (cuelgue, SIGSEGV o
    // EXIT_FAILURE del nativo). Un intento viejo (>10 min) se descarta sin
    // contar. Sin esto, un fallo nativo reintentaba solo en bucle.
    private void noteLastStartOutcome() {
        long lastStart = bootPrefs.getLong("last_start_ms", 0);
        if (lastStart == 0 || bootPrefs.getBoolean("last_start_counted", true)) {
            return;
        }
        android.content.SharedPreferences.Editor edit = bootPrefs.edit();
        edit.putBoolean("last_start_counted", true);
        if (System.currentTimeMillis() - lastStart > 10 * 60 * 1000L) {
            edit.apply();
            return;
        }
        File ok = new File(new File(gameFolder(), "logs"), "boot_ok.txt");
        if (ok.isFile() && ok.lastModified() >= lastStart) {
            edit.putInt("auto_start_failures", 0);
            edit.apply();
            return;
        }
        if (showMenu) {
            // Salida normal por el menú de pausa: el juego funcionó.
            edit.putInt("auto_start_failures", 0);
            edit.apply();
            return;
        }
        if (bootPrefs.getBoolean("last_start_manual_retry", false)) {
            // 1.1.1 (B4): el último intento fue un reintento manual del
            // usuario (botón "Reintentar" de la splash): no suma un fallo
            // al contador de 2 (el usuario ya sabe que falló y está
            // reintentando a propósito). El contador queda como estaba.
            Log.i(TAG, "reintento manual: no cuenta como fallo");
            edit.apply();
            return;
        }
        int failures = bootPrefs.getInt("auto_start_failures", 0) + 1;
        edit.putInt("auto_start_failures", failures);
        edit.apply();
        Log.i(TAG, "auto-start fallido (" + failures + " seguidos)");
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            hideSystemBars();
        }
    }

    private void hideSystemBars() {
        getWindow().setDecorFitsSystemWindows(false);
        WindowInsetsController controller = getWindow().getInsetsController();
        if (controller != null) {
            controller.hide(WindowInsets.Type.systemBars());
            controller.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        }
    }

    static File gameFolder() {
        return new File(Environment.getExternalStorageDirectory(), "SSSVRecompiled");
    }

    // Storage permission.

    private void askForStorage() {
        romStatus.setText("Falta el permiso de archivos.");
        setButtonsEnabled(false);
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Permiso de archivos")
            .setMessage("El juego guarda la ROM, los mods y las partidas en la carpeta SSSVRecompiled "
                + "de tu memoria interna. Activa \"Permitir acceso a todos los archivos\" en la siguiente pantalla.")
            .setCancelable(false)
            .setPositiveButton("Continuar", (d, w) -> startActivity(new Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + getPackageName()))))
            .show();
    }

    // The game's folder.

    /**
     * The game's menus (RecompFrontend) load assets/ from the folder the game runs in, and
     * keep their data there when it holds portable.txt. The assets are copied again whenever
     * the app is installed or updated.
     */
    private void prepareFolder(File folder) throws IOException {
        // 1.0-beta: cuánto tarda preparar la carpeta (ver logs/boot.txt).
        long prepareStart = SystemClock.elapsedRealtime();
        bootAssetsCopied = 0;
        bootAssetsSkipped = 0;
        new File(folder, "mods").mkdirs();
        SettingsActivity.writeDefaults();
        File portable = new File(folder, "portable.txt");
        if (!portable.exists() && !portable.createNewFile()) {
            throw new IOException("can't create " + portable);
        }

        // The ROM picked here is kept by the game as STORED_ROM the first time it runs.
        // 1.1 (F13): las copias rom-us.z64 / rom-eu.z64 ya NO se borran
        // cuando el guardado existe: si el guardado resulta corrupto, la
        // copia es el único respaldo (el guardado se retira a .corrupta y
        // la copia permite revalidar sin volver a elegir la ROM).
        // El rom.z64 compartido de 1.0 se migra a su región por el byte
        // 0x3E ('E' USA / 'P' Europa) + nombre "Silicon Valley": el nombre
        // interno 0x20 es el mismo en ambas ROM, así que nunca distingue
        // regiones por sí solo (auditoría §4.3 / unificación §4.3).
        File romUs = new File(folder, ROM_FILE_US);
        File romEu = new File(folder, ROM_FILE_EU);
        File storedUs = new File(folder, STORED_ROM_US);
        File storedEu = new File(folder, STORED_ROM_EU);
        File legacy = new File(folder, "rom.z64");
        if (legacy.isFile()) {
            RomHeader header = romHeaderOf(legacy);
            if (header != null && SSSV_INTERNAL_NAME.equals(header.name)) {
                String code = header.code;
                File target = "NSVE".equals(code) ? romUs : ("NSVP".equals(code) ? romEu : null);
                if (target != null) {
                    File stored = target == romUs ? storedUs : storedEu;
                    if (stored.isFile()) {
                        legacy.delete();
                    } else if (!target.isFile()) {
                        if (legacy.renameTo(target)) {
                            setActiveRegion(target == romUs ? "us" : "eu");
                        }
                    } else {
                        legacy.delete();
                    }
                } else {
                    legacyOtherRegionRom = true;
                }
            } else {
                legacyOtherRegionRom = true;
            }
        }
        // Región activa: si no hay archivo, inferirla de lo que hay.
        if (readText(new File(folder, "active_region.txt")) == null) {
            setActiveRegion(activeRegion());
        }

        String version;
        try {
            PackageInfo info = getPackageManager().getPackageInfo(getPackageName(), 0);
            version = info.versionName + " " + info.lastUpdateTime;
        } catch (Exception e) {
            version = "";
        }
        File assets = new File(folder, "assets");
        File stamp = new File(assets, ".version");
        if (stamp.isFile() && version.equals(readText(stamp))) {
            writeBootReport(prepareStart, false);
            return;
        }
        copyAssets(getAssets(), "", assets);
        // The controller database lives next to the game, not under assets/
        // (the game reads it from the working directory, not assets/).
        File db = new File(assets, "recompcontrollerdb.txt");
        if (db.isFile()) {
            try (InputStream in = new FileInputStream(db);
                 OutputStream out = new FileOutputStream(new File(folder, "recompcontrollerdb.txt"))) {
                copy(in, out);
            }
        }
        try (OutputStream out = new FileOutputStream(stamp)) {
            out.write(version.getBytes(StandardCharsets.UTF_8));
        }
        writeBootReport(prepareStart, true);
    }

    /** 1.0-beta: tiempos de prepareFolder en logs/boot.txt; GameActivity los añade al game log. */
    private void writeBootReport(long prepareStart, boolean copied) {
        long ms = SystemClock.elapsedRealtime() - prepareStart;
        String line = "[BOOT] MainActivity prepareFolder " + ms + "ms"
            + (copied ? " (assets: " + bootAssetsCopied + " copied, " + bootAssetsSkipped + " skipped)"
                      : " (assets up to date, no copy)") + "\n";
        Log.i(TAG, line.trim());
        try {
            File logs = new File(gameFolder(), "logs");
            logs.mkdirs();
            try (OutputStream out = new FileOutputStream(new File(logs, "boot.txt"))) {
                out.write(line.getBytes(StandardCharsets.UTF_8));
            }
        } catch (IOException e) {
            Log.w(TAG, "Couldn't write boot.txt", e);
        }
    }

    /** Lines MainActivity timed (logs/boot.txt), for the game log. */
    static String bootReport() {
        try (InputStream in = new FileInputStream(new File(new File(gameFolder(), "logs"), "boot.txt"))) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    private static void copyAssets(AssetManager manager, String path, File target) throws IOException {
        String[] children = manager.list(path);
        if (children != null && children.length > 0) {
            target.mkdirs();
            for (String child : children) {
                // The APK's own asset folders, not the menus'.
                if (path.isEmpty() && (child.equals("images") || child.equals("webkit") || child.equals("geoid_map"))) {
                    continue;
                }
                copyAssets(manager, path.isEmpty() ? child : path + "/" + child, new File(target, child));
            }
            return;
        }
        // 1.0-beta: en cada actualización se copiaban TODOS los assets (~30 MB,
        // WAV de 21 MB incluido) aunque no hubieran cambiado. Si el destino ya
        // existe con el mismo tamaño, se salta (la marca .version ya garantiza
        // que solo se llega aquí al cambiar de versión).
        if (target.isFile()) {
            long expected = -1;
            try (android.content.res.AssetFileDescriptor fd = manager.openFd(path)) {
                expected = fd.getLength();
            } catch (Exception ignored) {
                // Sin descriptor (comprimido): copiar como antes.
            }
            if (expected >= 0 && target.length() == expected) {
                bootAssetsSkipped++;
                return;
            }
        }
        try (InputStream in = manager.open(path); OutputStream out = new FileOutputStream(target)) {
            copy(in, out);
            bootAssetsCopied++;
        }
    }

    // The ROM.

    private boolean hasRom() {
        File folder = gameFolder();
        return new File(folder, STORED_ROM_US).isFile() || new File(folder, ROM_FILE_US).isFile()
            || new File(folder, STORED_ROM_EU).isFile() || new File(folder, ROM_FILE_EU).isFile();
    }

    /** Cabecera N64 normalizada (nombre interno 0x20 + código 0x3B-0x3E), o null si no se lee. */
    private static final class RomHeader {
        String name;
        String code;
    }

    private static RomHeader romHeaderOf(File file) {
        try (InputStream in = new FileInputStream(file)) {
            byte[] header = new byte[0x40];
            if (in.read(header) != header.length) {
                return null;
            }
            return parseRomHeader(header);
        } catch (IOException e) {
            return null;
        }
    }

    /** 1.3 (Fix A/H1): SHA-1 del archivo completo, para validar el dump
     * 1.0 verificado al importar. null si no se pudo calcular. */
    private static String sha1Of(File file) {
        try (InputStream in = new FileInputStream(file)) {
            java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-1");
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) > 0) {
                digest.update(buffer, 0, read);
            }
            StringBuilder hex = new StringBuilder();
            for (byte b : digest.digest()) {
                hex.append(String.format(java.util.Locale.ROOT, "%02x", b));
            }
            return hex.toString();
        } catch (Exception e) {
            return null;
        }
    }

    /** Normaliza la cabecera según el orden de bytes del ROM (.z64/.v64/.n64) y lee nombre + código. */
    private static RomHeader parseRomHeader(byte[] header) {
        int word = ((header[0] & 0xFF) << 24) | ((header[1] & 0xFF) << 16)
            | ((header[2] & 0xFF) << 8) | (header[3] & 0xFF);
        byte[] h = header.clone();
        if (word == 0x37804012) {
            // .v64: intercambiar bytes de cada par.
            for (int i = 0; i + 1 < h.length; i += 2) {
                byte t = h[i];
                h[i] = h[i + 1];
                h[i + 1] = t;
            }
        } else if (word == 0x40123780) {
            // .n64: invertir cada grupo de 4 bytes.
            for (int i = 0; i + 3 < h.length; i += 4) {
                byte t0 = h[i], t1 = h[i + 1];
                h[i] = h[i + 3];
                h[i + 1] = h[i + 2];
                h[i + 2] = t1;
                h[i + 3] = t0;
            }
        } else if (word != 0x80371240) {
            return null;
        }
        RomHeader out = new RomHeader();
        out.name = new String(h, 0x20, 20, StandardCharsets.US_ASCII).trim();
        out.code = new String(h, 0x3B, 4, StandardCharsets.US_ASCII);
        return out;
    }

    private void updateRomStatus() {
        if (prepareFailed) {
            romStatus.setText(prepareError);
            setButtonsEnabled(false);
            return;
        }
        File folder = gameFolder();
        boolean us = new File(folder, STORED_ROM_US).isFile() || new File(folder, ROM_FILE_US).isFile();
        boolean eu = new File(folder, STORED_ROM_EU).isFile() || new File(folder, ROM_FILE_EU).isFile();
        boolean rom = us || eu;
        if (!rom && legacyOtherRegionRom) {
            // 1.0.1: la ROM guardada es de otro juego: decirlo, no fallar en silencio.
            romStatus.setText("La ROM guardada no es Space Station Silicon Valley. "
                + "Toca «Elegir ROM» y elige la ROM 1.0 USA o la 1.0 Europa.");
        } else if (rom) {
            String regions = us && eu ? "USA y Europa" : (eu ? "Europa" : "USA");
            // 1.3 (Fix E): con las dos ROM, el estado dice cuál está activa.
            romStatus.setText("ROM lista ✓ (" + regions + ")"
                + (us && eu ? " — activa: " + regionName(activeRegion()) : ""));
        } else {
            romStatus.setText("Elige tu ROM de Space Station Silicon Valley (USA o Europa) para empezar.");
        }
        // 1.3 (Fix E): el selector de región solo existe con las dos ROM.
        if (regionRow != null) {
            regionRow.setVisibility(us && eu ? android.view.View.VISIBLE : android.view.View.GONE);
            if (us && eu) {
                boolean euActive = activeIsEu();
                regionUsButton.setBackgroundResource(euActive
                    ? R.drawable.btn_secondary : R.drawable.btn_primary);
                regionEuButton.setBackgroundResource(euActive
                    ? R.drawable.btn_primary : R.drawable.btn_secondary);
            }
        }
        romButton.setText(rom ? "Cambiar ROM" : "Elegir ROM");
        setButtonsEnabled(true);
        play.setEnabled(rom);
    }

    private void setButtonsEnabled(boolean enabled) {
        play.setEnabled(enabled && !busy);
        romButton.setEnabled(enabled && !busy);
        modsButton.setEnabled(enabled && !busy);
    }

    private void pickRom() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        startActivityForResult(intent, PICK_ROM);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null) {
            return;
        }
        if (requestCode == PICK_ROM && data.getData() != null) {
            importRom(data.getData());
        }
        else if (requestCode == PICK_MODS) {
            List<Uri> uris = new ArrayList<>();
            if (data.getClipData() != null) {
                for (int i = 0; i < data.getClipData().getItemCount(); i++) {
                    uris.add(data.getClipData().getItemAt(i).getUri());
                }
            }
            else if (data.getData() != null) {
                uris.add(data.getData());
            }
            importMods(uris);
        }
    }

    /** Copies the picked ROM to the folder as rom-us.z64 / rom-eu.z64, after checking its header (F10). */
    private void importRom(Uri uri) {
        busy = true;
        setButtonsEnabled(false);
        romStatus.setText("Copiando la ROM…");
        new Thread(() -> {
            String error = null;
            String region = null;
            File partial = new File(gameFolder(), "rom-import.part");
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                if (in == null) {
                    throw new IOException("no se pudo abrir");
                }
                try (OutputStream out = new FileOutputStream(partial)) {
                    copy(in, out);
                }
                // 1.1 (F10): validar ANTES de aceptar: cabecera N64 + tamaño
                // exacto 8.388.608 + nombre "Silicon Valley" + código NSVE
                // (USA) o NSVP (Europa). Cualquier otro juego, otra versión
                // u otra región se rechaza aquí, en milisegundos, sin copiar
                // nada ni resetear el contador de fallos.
                if (partial.length() != SSSV_ROM_SIZE) {
                    error = "Esa ROM no mide 8.388.608 bytes: no es la ROM 1.0 de Space Station Silicon Valley.";
                } else {
                    RomHeader header = romHeaderOf(partial);
                    if (header == null) {
                        error = "Ese archivo no es una ROM de N64.";
                    } else if (!SSSV_INTERNAL_NAME.equals(header.name)) {
                        error = "Esa ROM no es Space Station Silicon Valley (es de otro juego).";
                    } else if ("NSVE".equals(header.code)) {
                        region = "us";
                    } else if ("NSVP".equals(header.code)) {
                        region = "eu";
                    } else {
                        error = "Esa ROM es de Space Station Silicon Valley pero de una versión desconocida (se necesita la 1.0 USA o la 1.0 Europa).";
                    }
                    // 1.3 (Fix A/H1): validar el SHA-1 del dump 1.0
                    // verificado: la cabecera no basta (otro dump 1.0 de
                    // otra región/versión la pasa y el nativo la rechaza
                    // al arrancar sin decir por qué).
                    if (error == null && region != null) {
                        String expected = region.equals("eu") ? SSSV_EU_SHA1 : SSSV_US_SHA1;
                        String sha1 = sha1Of(partial);
                        if (sha1 == null || !sha1.equalsIgnoreCase(expected)) {
                            error = "Esa ROM no es el dump 1.0 verificado ("
                                + regionName(region) + "): el hash no coincide. "
                                + "Se necesita la ROM 1.0 " + regionName(region)
                                + " de Space Station Silicon Valley.";
                            region = null;
                        }
                    }
                }
                if (error == null) {
                    File target = new File(gameFolder(), region.equals("eu") ? ROM_FILE_EU : ROM_FILE_US);
                    target.delete();
                    if (!partial.renameTo(target)) {
                        throw new IOException("no se pudo guardar");
                    }
                    // Solo se borra el guardado de ESA región: la otra
                    // región sigue guardada y se puede seguir jugando.
                    new File(gameFolder(), region.equals("eu") ? STORED_ROM_EU : STORED_ROM_US).delete();
                    // El marcador .rom_validated describía el ROM guardado
                    // anterior (ahora por región y versión); con otro ROM
                    // hay que validar de nuevo. También se borra el
                    // rom.z64 compartido de 1.0: ya no se usa.
                    deleteRomValidatedMarkers();
                    new File(gameFolder(), "rom.z64").delete();
                    setActiveRegion(region);
                }
            } catch (IOException e) {
                error = "No se pudo copiar la ROM: " + e.getMessage();
            }
            partial.delete();
            String message = error;
            runOnUiThread(() -> {
                busy = false;
                updateRomStatus();
                if (message != null) {
                    Toast.makeText(this, message, Toast.LENGTH_LONG).show();
                } else {
                    // 1.1: ROM nueva, contador de fallos a cero.
                    bootPrefs.edit().putInt("auto_start_failures", 0).apply();
                    // 1.0 FINAL: ROM elegida y copiada: entrar directo al
                    // juego, sin pasar por el launcher ni esperar a JUGAR.
                    startGame();
                }
            });
        }).start();
    }

    /** Borra el marcador de ROM validada (1.0: ".rom_validated"; 1.0.1: ".rom_validated_<región>_<versión>"). */
    private void deleteRomValidatedMarkers() {
        File[] files = gameFolder().listFiles();
        if (files == null) {
            return;
        }
        for (File file : files) {
            if (file.getName().startsWith(".rom_validated")) {
                file.delete();
            }
        }
    }

    // Mods.

    private static final class ModInfo {
        String id, name, description;
        File file;
    }

    private List<ModInfo> listMods() {
        List<ModInfo> mods = new ArrayList<>();
        // Code mods (.nrm) and texture packs (.rtz, RT64's).
        File[] files = new File(gameFolder(), "mods").listFiles((dir, name) -> isModFile(name));
        if (files == null) {
            return mods;
        }
        Arrays.sort(files);
        for (File file : files) {
            ModInfo mod = new ModInfo();
            mod.file = file;
            mod.id = file.getName().substring(0, file.getName().lastIndexOf('.'));
            mod.name = mod.id;
            mod.description = file.getName().endsWith(".rtz") ? "Pack de texturas" : "";
            try (ZipFile zip = new ZipFile(file)) {
                ZipEntry entry = zip.getEntry("mod.json");
                if (entry != null) {
                    try (InputStream in = zip.getInputStream(entry)) {
                        JSONObject json = new JSONObject(new String(in.readAllBytes(), StandardCharsets.UTF_8));
                        mod.id = json.optString("id", mod.id);
                        mod.name = json.optString("display_name", mod.name);
                        mod.description = json.optString("short_description", json.optString("description", ""));
                    }
                }
            } catch (Exception e) {
                Log.w(TAG, "Couldn't read " + file, e);
            }
            mods.add(mod);
        }
        return mods;
    }

    private static boolean isModFile(String name) {
        String lower = name.toLowerCase();
        return lower.endsWith(".nrm") || lower.endsWith(".rtz");
    }

    private File modsConfig() {
        return new File(gameFolder(), "mods.json");
    }

    private Set<String> readEnabledMods() {
        Set<String> enabled = new LinkedHashSet<>();
        try {
            String text = readText(modsConfig());
            if (text != null) {
                JSONArray list = new JSONObject(text).optJSONArray("enabled_mods");
                for (int i = 0; list != null && i < list.length(); i++) {
                    enabled.add(list.getString(i));
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Couldn't read mods.json", e);
        }
        return enabled;
    }

    /** Writes the enabled mods into mods.json, keeping the rest of what the game keeps there. */
    private void writeEnabledMods(Set<String> enabled) {
        try {
            String text = readText(modsConfig());
            JSONObject json = text != null ? new JSONObject(text) : new JSONObject();
            json.put("enabled_mods", new JSONArray(enabled));
            if (!json.has("mod_order")) {
                json.put("mod_order", new JSONArray());
            }
            try (OutputStream out = new FileOutputStream(modsConfig())) {
                out.write(json.toString(4).getBytes(StandardCharsets.UTF_8));
            }
        } catch (Exception e) {
            Toast.makeText(this, "No se pudo guardar mods.json: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void showMods() {
        float density = getResources().getDisplayMetrics().density;
        int pad = (int) (16 * density);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(pad, pad / 2, pad, pad / 2);

        List<ModInfo> mods = listMods();
        Set<String> enabled = readEnabledMods();
        if (mods.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("No hay mods todavía. Añade mods (.nrm) o packs de texturas (.rtz) con el botón "
                + "de abajo, o cópialos a SSSVRecompiled/mods.");
            empty.setTextColor(Color.LTGRAY);
            list.addView(empty);
        }
        for (ModInfo mod : mods) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(0, pad / 2, 0, pad / 2);
            Switch toggle = new Switch(this);
            toggle.setText(mod.name);
            toggle.setTextSize(17);
            toggle.setChecked(enabled.contains(mod.id));
            toggle.setOnCheckedChangeListener((button, checked) -> {
                if (checked) {
                    enabled.add(mod.id);
                } else {
                    enabled.remove(mod.id);
                }
                writeEnabledMods(enabled);
            });
            row.addView(toggle);
            if (!mod.description.isEmpty()) {
                TextView description = new TextView(this);
                description.setText(mod.description);
                description.setTextColor(Color.GRAY);
                description.setTextSize(13);
                row.addView(description);
            }
            list.addView(row);
        }
        ScrollView scroll = new ScrollView(this);
        scroll.addView(list);

        AlertDialog dialog = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Mods")
            .setView(scroll)
            .setPositiveButton("Listo", null)
            .setNeutralButton("Añadir", (d, w) -> pickMods())
            .create();
        dialog.show();
    }

    private void pickMods() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        startActivityForResult(intent, PICK_MODS);
    }

    /** Copies the picked mods (.nrm) and texture packs (.rtz) into mods/ and turns them on. */
    private void importMods(List<Uri> uris) {
        busy = true;
        setButtonsEnabled(false);
        new Thread(() -> {
            int added = 0;
            List<String> failed = new ArrayList<>();
            File modsFolder = new File(gameFolder(), "mods");
            for (Uri uri : uris) {
                String name = displayName(uri);
                if (name == null || !isModFile(name)) {
                    failed.add(name != null ? name : uri.toString());
                    continue;
                }
                try (InputStream in = getContentResolver().openInputStream(uri);
                     OutputStream out = new FileOutputStream(new File(modsFolder, name))) {
                    if (in == null) {
                        throw new IOException();
                    }
                    copy(in, out);
                    added++;
                } catch (IOException e) {
                    failed.add(name);
                }
            }
            int count = added;
            runOnUiThread(() -> {
                busy = false;
                updateRomStatus();
                // New mods start on.
                Set<String> enabled = readEnabledMods();
                for (ModInfo mod : listMods()) {
                    if (!enabled.contains(mod.id) && mod.file.lastModified() > System.currentTimeMillis() - 60000) {
                        enabled.add(mod.id);
                    }
                }
                writeEnabledMods(enabled);
                String message = count + (count == 1 ? " mod añadido" : " mods añadidos");
                if (!failed.isEmpty()) {
                    message += ". No son .nrm ni .rtz: " + String.join(", ", failed);
                }
                Toast.makeText(this, message, Toast.LENGTH_LONG).show();
                showMods();
            });
        }).start();
    }

    private String displayName(Uri uri) {
        try (android.database.Cursor cursor = getContentResolver().query(uri,
                new String[] { android.provider.OpenableColumns.DISPLAY_NAME }, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                return cursor.getString(0);
            }
        } catch (Exception e) {
            Log.w(TAG, "Couldn't name " + uri, e);
        }
        return null;
    }

    // Playing.

    private void startGame() {
        if (!hasRom()) {
            pickRom();
            return;
        }
        // 1.1: dejar escrita la región activa para GameActivity y el nativo.
        setActiveRegion(activeRegion());
        // 1.1.1 (B6): matar el proceso anterior ANTES de anotar el intento:
        // si no se puede lanzar, no queda un intento fantasma que contar.
        // Si el proceso anterior sigue vivo, no se lanza nada.
        if (!endGameProcess()) {
            Toast.makeText(this, "El juego anterior no se cerró. Vuelve a tocar JUGAR.",
                Toast.LENGTH_LONG).show();
            return;
        }
        // 1.0.1: anotar el intento para el contador de fallos (ver
        // noteLastStartOutcome): si se vuelve sin haber presentado, cuenta.
        // 1.1.1 (B4): un reintento manual (botón "Reintentar" de la
        // splash) queda marcado para que noteLastStartOutcome no lo cuente
        // como fallo.
        boolean manualRetry = bootPrefs.getBoolean("manual_retry_pending", false);
        android.content.SharedPreferences.Editor edit = bootPrefs.edit();
        if (manualRetry) {
            edit.putBoolean("manual_retry_pending", false);
        }
        edit.putBoolean("last_start_manual_retry", manualRetry);
        edit.putLong("last_start_ms", System.currentTimeMillis())
            .putBoolean("last_start_counted", false).apply();
        startActivity(new Intent(this, GameActivity.class));
    }

    // 1.1.1 (B6): mata el proceso :game anterior y devuelve true solo si
    // no había proceso o murió confirmado antes del plazo. Antes se
    // dormía 2 s y se lanzaba igual, y un proceso viejo aún vivo hacía que
    // la nueva GameActivity reutilizara un proceso donde SDL/main() ya
    // corrió (arranque colgado). Plazo total 3 s en el hilo UI (por debajo
    // del ANR de ~5 s), con un segundo kill a los 1,5 s; si sigue vivo, NO
    // se lanza y startGame() avisa al usuario para que reintente con
    // JUGAR. Límite residual: getRunningAppProcesses() puede no ver el
    // proceso :game en Android modernos; si no lo ve, no hay nada que
    // esperar y se lanza (sin otra vía de confirmación sin root).
    private boolean endGameProcess() {
        android.app.ActivityManager manager = (android.app.ActivityManager) getSystemService(ACTIVITY_SERVICE);
        List<android.app.ActivityManager.RunningAppProcessInfo> processes = manager.getRunningAppProcesses();
        if (processes == null) {
            return true;
        }
        String gameProcess = getPackageName() + ":game";
        for (android.app.ActivityManager.RunningAppProcessInfo process : processes) {
            if (gameProcess.equals(process.processName)) {
                android.os.Process.killProcess(process.pid);
                // 1.1 (F14): verificar que el proceso murió antes de lanzar
                // otro: antes solo se dormía 300 ms y un proceso viejo aún
                // vivo hacía que la nueva GameActivity reutilizara un
                // proceso donde SDL/main() ya corrió (arranque colgado).
                long deadline = SystemClock.elapsedRealtime() + 3000;
                boolean dead = false;
                boolean reKilled = false;
                while (SystemClock.elapsedRealtime() < deadline) {
                    boolean running = false;
                    List<android.app.ActivityManager.RunningAppProcessInfo> current =
                        manager.getRunningAppProcesses();
                    if (current != null) {
                        for (android.app.ActivityManager.RunningAppProcessInfo p : current) {
                            running |= gameProcess.equals(p.processName);
                        }
                    }
                    if (!running) {
                        dead = true;
                        break;
                    }
                    if (!reKilled && SystemClock.elapsedRealtime() > deadline - 1500) {
                        android.os.Process.killProcess(process.pid);
                        reKilled = true;
                    }
                    try {
                        Thread.sleep(100);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
                Log.i(TAG, "endGameProcess: proceso :game anterior "
                    + (dead ? "muerto" : "sigue vivo tras 3 s (NO se lanza)"));
                return dead;
            }
        }
        return true;
    }

    // Where reports go: v0.1 offers only "Otra app" (system share sheet). The donor's
    // email and its fork's GitHub issues URL were removed on
    // purpose: they belong to the Conker fork, not to this SSSV port. ReportText.java is
    // kept unused for now (it formats a log for a GitHub issue link, if one is ever added).

    /** Sends the last game's log (GameLog) with any app the player chooses. */
    private void sendReport() {
        String log = GameLog.read(60000);
        if (log == null) {
            Toast.makeText(this, "Todavía no hay informe: juega una vez y vuelve aquí.", Toast.LENGTH_LONG).show();
            return;
        }
        // A log from before an update says nothing about the version installed now.
        String logVersion = GameLog.versionOf(log);
        String installed = GameLog.version(this);
        if (logVersion != null && !logVersion.equals(installed)) {
            new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Informe de una versión anterior")
                .setMessage("El último informe es de la versión " + logVersion + ", y tienes instalada la "
                    + installed + ". Juega una vez con esta versión y envía ese informe: el antiguo ya no sirve.")
                .setPositiveButton("Jugar", (d, w) -> startGame())
                .setNegativeButton("Cancelar", null)
                .show();
            return;
        }
        String version = logVersion != null ? logVersion : installed;
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Enviar el informe")
            .setMessage("El informe dice qué teléfono tienes y qué pasó en el último juego. "
                + "No incluye tu ROM ni tus partidas.")
            .setPositiveButton("Otra app", (d, w) -> {
                Intent intent = new Intent(Intent.ACTION_SEND);
                intent.setType("text/plain");
                intent.putExtra(Intent.EXTRA_SUBJECT, reportTitle(version));
                intent.putExtra(Intent.EXTRA_TEXT, log);
                startActivity(Intent.createChooser(intent, "Enviar el informe"));
            })
            .setNegativeButton("Cancelar", null)
            .show();
    }

    /** The version first, so reports from old versions are told apart at a glance. */
    private String reportTitle(String version) {
        return "[v" + version + "] Informe SSSV Recompiled: " + android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL
            + " (" + android.os.Build.SOC_MODEL + ")";
    }

    // Helpers.

    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[1 << 16];
        int count;
        while ((count = in.read(buffer)) > 0) {
            out.write(buffer, 0, count);
        }
    }

    private static String readText(File file) {
        if (!file.isFile()) {
            return null;
        }
        try (InputStream in = new FileInputStream(file)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return null;
        }
    }
}
