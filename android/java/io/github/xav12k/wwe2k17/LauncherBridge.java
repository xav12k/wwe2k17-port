// WWE 2K17 Android: what the animated launcher page (assets/launcher/index.html) can ask the app to do, as window.Android.
// Each method hands its work to the main thread or a worker thread; the page gets answers through
// LauncherActivity.pushState() (setSettings / setValues / setInfo) and the callbacks onPicked / setVerifyProgress.
package io.github.xav12k.wwe2k17;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Environment;
import android.webkit.JavascriptInterface;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

public class LauncherBridge {
    private static final String G = LauncherActivity.PREFS_GAME;
    private static final String L = LauncherActivity.PREFS_LAUNCHER;
    private static final String SITE = "https://volvisionmods.com/collection/wwe";
    private static final String BACKUPS = "WWE2K17 Backups";

    private final LauncherActivity a;

    LauncherBridge(LauncherActivity a) {
        this.a = a;
    }

    private SharedPreferences gp() {
        return a.getSharedPreferences(G, Context.MODE_PRIVATE);
    }

    private SharedPreferences ls() {
        return a.getSharedPreferences(L, Context.MODE_PRIVATE);
    }

    private void toast(final String s) {
        a.runOnUiThread(() -> Toast.makeText(a, s, Toast.LENGTH_LONG).show());
    }

    private void progress(int p, String text) {
        a.js("setVerifyProgress(" + p + "," + JSONObject.quote(text) + ")");
    }

    // Opens the old screen (MainActivity) for one job: "play", "dlc", "driver", "layout".
    private void openMain(final String what) {
        a.runOnUiThread(() -> a.startActivity(new Intent(a, MainActivity.class).putExtra(MainActivity.EXTRA_LAUNCHER, what)));
    }

    // ---- The page's settings <-> the game's own preferences ("wwe2k17"): the same keys and numbers the old screen uses.
    // Resolution: 1x = 720p, 1.5x = 1080p, 2x = 1440p (res_h 3 / 4 / 5); lower heights picked on the old screen show as 1x.
    static JSONObject settingsJson(Context c) throws Exception {
        SharedPreferences gp = c.getSharedPreferences(G, Context.MODE_PRIVATE);
        SharedPreferences ls = c.getSharedPreferences(L, Context.MODE_PRIVATE);
        int resH = gp.getInt("res_h", gp.getInt("res_scale", 0) == 1 ? 5 : 3);
        int fps = gp.getInt("fps_limit", 0);
        int to = gp.getInt("touch_opacity", 70);
        int ts = gp.getInt("touch_size", 100);
        JSONObject o = new JSONObject();
        o.put("renderer", gp.getInt("true_native", 0) == 1 ? "True Native" : "Vulkan");
        o.put("resolution", resH >= 5 ? "2×" : resH == 4 ? "1.5×" : "1×");
        o.put("framecap", fps == 1 ? "30" : fps == 2 ? "60" : "Max");
        o.put("asyncShaders", gp.getInt("wait_shaders", 0) != 1);
        o.put("touchOpacity", to < 70 ? "60%" : to < 90 ? "80%" : "100%");
        o.put("buttonSize", ts <= 85 ? "S" : ts >= 115 ? "L" : "M");
        o.put("vibration", gp.getBoolean("touch_vibrate", true));
        o.put("fpsOverlay", (gp.getInt("fps_mask", 0) & FpsOverlay.SHOW_FPS) != 0);
        int mask = gp.getInt("fps_mask", 0);
        o.put("gpuProfile", gp.getInt("gpu_prof2", 0) >= 1 ? "Fast" : "Balanced");
        o.put("perfMode", gp.getInt("perf_mode", 0) == 1);
        o.put("dynRes", gp.getInt("dynres", 0) == 1);
        o.put("upscaler", gp.getInt("upscaler", 0) == 1);
        o.put("texQuality", new String[] {"High", "Medium", "Low"}[Math.max(0, Math.min(2, gp.getInt("tex_quality", 2)))]);
        o.put("aniso", new String[] {"Game", "2×", "4×", "8×", "16×"}[Math.max(0, Math.min(4, gp.getInt("aniso", 1)))]);
        o.put("msaa", gp.getInt("msaa", 0) == 1);
        o.put("vsync", gp.getInt("vsync", 0) == 1);
        o.put("frameGen", new String[] {"Off", "60", "120"}[Math.max(0, Math.min(2, gp.getInt("framegen", 0)))]);
        o.put("frameSkip", gp.getInt("frame_skip", 0) == 1);
        o.put("screenShape", new String[] {"16:9", "18:9", "19.5:9", "20:9", "21:9", "Fill"}[Math.max(0, Math.min(5, gp.getInt("screen_shape", 0)))]);
        o.put("crowdOff", gp.getInt("crowd", 0) == 1);
        o.put("bigCores", gp.getInt("big_cores", 1) == 1);
        o.put("dtPatch", gp.getInt("dt_patch", 1) == 1);
        o.put("entrance60", gp.getInt("entrance60", 0) == 1);
        o.put("tnPace", gp.getInt("tn_pace", 0) == 1);
        o.put("tnAdreno", gp.getInt("tn_adreno", 0) == 1);
        o.put("tnSkin", gp.getInt("tn_skin", 1) == 1);
        o.put("tnBlur", gp.getInt("tn_blur", 0) == 1);
        o.put("showFrameTime", (mask & FpsOverlay.SHOW_FRAME_TIME) != 0);
        o.put("showTemp", (mask & FpsOverlay.SHOW_TEMP) != 0);
        // kept by the launcher only (no game setting behind them yet)
        o.put("language", ls.getString("language", "EN"));
        o.put("fullscreen", ls.getBoolean("fullscreen", true));
        o.put("muteAudio", ls.getBoolean("muteAudio", false));
        // used by the launcher itself
        o.put("keepScreenOn", ls.getBoolean("keepScreenOn", true));
        o.put("autoBackup", ls.getBoolean("autoBackup", true));
        o.put("autoUpdate", ls.getBoolean("autoUpdate", true));
        return o;
    }

    @JavascriptInterface
    public void setSetting(final String key, final String value) {
        if (key == null || value == null) return;
        SharedPreferences.Editor g = gp().edit();
        boolean on = "true".equals(value);
        switch (key) {
            case "renderer": g.putInt("true_native", value.startsWith("True") ? 1 : 0); break;
            case "resolution": g.putInt("res_h", value.startsWith("2") ? 5 : value.startsWith("1.5") ? 4 : 3); break;
            case "framecap": g.putInt("fps_limit", value.equals("30") ? 1 : value.equals("60") ? 2 : 0); break;
            case "asyncShaders": g.putInt("wait_shaders", on ? 0 : 1); break;
            case "touchOpacity": g.putInt("touch_opacity", value.startsWith("60") ? 60 : value.startsWith("80") ? 80 : 100); break;
            case "buttonSize": g.putInt("touch_size", value.equals("S") ? 80 : value.equals("L") ? 120 : 100); break;
            case "vibration": g.putBoolean("touch_vibrate", on); break;
            case "fpsOverlay": {
                int m = gp().getInt("fps_mask", 0);
                g.putInt("fps_mask", on ? (m | FpsOverlay.SHOW_FPS) : (m & ~FpsOverlay.SHOW_FPS));
                break;
            }
            case "gpuProfile": g.putInt("gpu_prof2", value.equals("Fast") ? 1 : 0); break;
            case "perfMode": g.putInt("perf_mode", on ? 1 : 0); break;
            case "dynRes": g.putInt("dynres", on ? 1 : 0); break;
            case "upscaler": g.putInt("upscaler", on ? 1 : 0); break;
            case "texQuality": g.putInt("tex_quality", value.equals("High") ? 0 : value.equals("Medium") ? 1 : 2); break;
            case "aniso": g.putInt("aniso", Math.max(0, Arrays.asList("Game", "2×", "4×", "8×", "16×").indexOf(value))); break;
            case "msaa": g.putInt("msaa", on ? 1 : 0); break;
            case "vsync": g.putInt("vsync", on ? 1 : 0); break;
            case "frameSkip":  // (0.3.13) frame skip and frame generation exclude each other
                g.putInt("frame_skip", on ? 1 : 0);
                if (on) g.putInt("framegen", 0);
                break;
            case "frameGen":
                if (!value.equals("Off")) g.putInt("frame_skip", 0);
                g.putInt("framegen", value.equals("120") ? 2 : value.equals("60") ? 1 : 0).apply();
                if (!value.equals("Off")) a.runOnUiThread(() -> FrameGen.need(a, gp(), a::pushState));
                return;
            case "screenShape": g.putInt("screen_shape", Math.max(0, Arrays.asList("16:9", "18:9", "19.5:9", "20:9", "21:9", "Fill").indexOf(value))); break;
            case "crowdOff": g.putInt("crowd", on ? 1 : 0); break;
            case "bigCores": g.putInt("big_cores", on ? 1 : 0); break;
            case "dtPatch": g.putInt("dt_patch", on ? 1 : 0); break;
            case "entrance60": g.putInt("entrance60", on ? 1 : 0); break;
            case "tnPace": g.putInt("tn_pace", on ? 1 : 0); break;
            case "tnAdreno": g.putInt("tn_adreno", on ? 1 : 0); break;
            case "tnSkin": g.putInt("tn_skin", on ? 1 : 0); break;
            case "tnBlur": g.putInt("tn_blur", on ? 1 : 0); break;
            case "showFrameTime": case "showTemp": {
                int bit = key.equals("showTemp") ? FpsOverlay.SHOW_TEMP : FpsOverlay.SHOW_FRAME_TIME;
                int m2 = gp().getInt("fps_mask", 0);
                g.putInt("fps_mask", on ? (m2 | bit) : (m2 & ~bit));
                break;
            }
            case "keepScreenOn": case "autoBackup": case "autoUpdate": case "fullscreen": case "muteAudio":
                ls().edit().putBoolean(key, on).apply();
                if (key.equals("keepScreenOn")) a.runOnUiThread(a::applyKeepScreenOn);
                return;
            default:  // language and anything new: kept for the page, no game setting behind it
                ls().edit().putString(key, value).apply();
                return;
        }
        g.apply();
    }

    // "args=<text>" or "driver=system|turnip".
    @JavascriptInterface
    public void setSettingStr(final String text) {
        if (text == null) return;
        int eq = text.indexOf('=');
        if (eq <= 0) return;
        String key = text.substring(0, eq), value = text.substring(eq + 1);
        if (key.equals("args")) {
            gp().edit().putString("args", value).apply();
        } else if (key.equals("driver")) {
            if (value.equals("system")) {
                gp().edit().putString("driver", "").apply();
            } else {
                String found = null;
                File[] list = new File(a.getFilesDir(), "drivers").listFiles();
                if (list != null) for (File f : list)
                    if (f.isDirectory() && f.getName().toLowerCase(Locale.ROOT).contains(value)) { found = f.getName(); break; }
                if (found == null && value.equals("built_in")) {  // (its package is in the APK: MainActivity.installBundledDrivers has not run yet)
                    try (java.io.InputStream in = a.getAssets().open("drivers/Turnip_built_in.zip")) {
                        DriverImport.Result r = DriverImport.run(in, "Turnip_built_in.zip", new File(a.getFilesDir(), "drivers"));
                        if (r.ok) {
                            found = r.folder;
                            gp().edit().putBoolean("bundled_driver_Turnip_built_in.zip", true).apply();
                        }
                    } catch (Exception ignored) {
                    }
                }
                if (found == null) {
                    toast("No " + value + " driver installed yet. Use Install custom driver first.");
                } else {
                    gp().edit().putString("driver", found).apply();
                }
            }
            a.runOnUiThread(a::pushState);
        }
    }

    // ---- PLAY: the existing start code in MainActivity (an automatic save backup first, if that is on).
    @JavascriptInterface
    public void launchGame() {
        if (!ls().getBoolean("autoBackup", true)) {
            openMain("play");
            return;
        }
        new Thread(() -> {
            try {
                if (LauncherActivity.hasAccess(a) && !saveFiles(a).isEmpty()) backupTo(true);
            } catch (Exception ignored) {  // a failed backup never stops the game
            }
            openMain("play");
        }, "auto-backup").start();
    }

    @JavascriptInterface
    public void quit() {
        a.runOnUiThread(a::finish);
    }

    // The page's tiles open its own sections; these ids open the app's own screens.
    @JavascriptInterface
    public void openSection(final String id) {
        if (id == null) return;
        switch (id) {
            case "touchEditor": case "controls": openMain("layout"); break;
            case "logViewer": case "logs": showLog(); break;
            case "files": openMain("files"); break;
            case "drivers": openMain("driver"); break;
            case "graphics": case "game": openMain("settings"); break;
            case "saves": openSaveFolder(""); break;
            case "updates": checkForUpdates(""); break;
            default:
                if (id.startsWith("remap-")) toast("Gamepad button remapping is not in this build yet.");
        }
    }

    @JavascriptInterface
    public void pick(final String kind) {
        if (kind == null) return;
        switch (kind) {
            case "folder": a.runOnUiThread(() -> a.openPicker(LauncherActivity.REQ_FOLDER)); break;
            case "iso": a.runOnUiThread(() -> a.openPicker(LauncherActivity.REQ_ISO)); break;
            case "xex": a.runOnUiThread(() -> a.openPicker(LauncherActivity.REQ_XEX)); break;
            case "saves": a.runOnUiThread(() -> a.openPicker(LauncherActivity.REQ_SAVES)); break;
            case "dlc": openMain("dlc"); break;
            case "driver": openMain("driver"); break;
        }
    }

    // The DLC list with its remove buttons is the old screen's; the launcher shows the real count on return.
    @JavascriptInterface
    public void removeDlc(final String id) {
        openMain("dlc");
    }

    // ---- Check game files: what can be checked quickly here (the full disc check is on the old screen).
    @JavascriptInterface
    public void verifyGameFiles(final String ignored) {
        new Thread(() -> {
            progress(5, "Looking at the game files…");
            if (!LauncherActivity.hasAccess(a)) {
                progress(100, "Allow file access first (old screen, Game files)");
                return;
            }
            File game = new File(gp().getString("folder", LauncherActivity.DEFAULT_FOLDER));
            if (game.isFile()) {
                long len = game.length();
                boolean iso = game.getName().toLowerCase(Locale.US).endsWith(".iso");
                progress(100, iso && len > 1_000_000_000L ? String.format(Locale.US, "Disc image found (%.1f GB)", len / 1e9)
                        : "This file does not look like a WWE 2K17 disc image");
                return;
            }
            File xex = new File(game, "default.xex");
            if (!xex.isFile()) {
                progress(100, "default.xex is missing in " + game.getPath());
                return;
            }
            long total = 0;
            int files = 0, unreadable = 0;
            ArrayDeque<File> todo = new ArrayDeque<>();
            todo.add(game);
            List<File> all = new ArrayList<>();
            while (!todo.isEmpty()) {
                File[] list = todo.poll().listFiles();
                if (list == null) continue;
                for (File f : list) {
                    if (f.isDirectory()) todo.add(f);
                    else all.add(f);
                }
            }
            for (int i = 0; i < all.size(); i++) {
                File f = all.get(i);
                files++;
                total += f.length();
                if (!f.canRead() || f.length() == 0) unreadable++;
                if (i % 50 == 0) progress(10 + (int) (85L * i / Math.max(1, all.size())), (10 + (int) (85L * i / Math.max(1, all.size()))) + "%");
            }
            progress(100, unreadable == 0 ? String.format(Locale.US, "All files OK · %d files · %.1f GB", files, total / 1e9)
                    : unreadable + " empty or unreadable file(s) of " + files);
        }, "verify").start();
    }

    @JavascriptInterface
    public void checkForUpdates(final String ignored) {
        if (VolvisionUpdateChannel.APP_ID.isEmpty()) {
            progress(100, "Update check is not set up in this build yet");
            return;
        }
        progress(50, "Checking…");
        a.runOnUiThread(() -> VolvisionUpdateChannel.checkForUpdates(a, LauncherActivity.versionName(a), false));
        a.js("setTimeout(function(){setVerifyProgress(100,'Done: the answer shows in a message')},1500)");
    }

    @JavascriptInterface
    public void clearShaderCache(final String ignored) {
        new Thread(() -> {
            int n = 0;
            for (File root : roots(a)) n += deleteShaderFiles(root);
            File cache = a.getCacheDir();
            if (cache != null) n += deleteShaderFiles(cache);
            toast(n == 0 ? "No shader cache yet" : "Shader cache cleared (" + n + " file(s))");
        }, "clear-cache").start();
    }

    private static int deleteShaderFiles(File root) {
        int n = 0;
        for (File f : walk(root)) {
            String name = f.getName().toLowerCase(Locale.ROOT);
            if (name.endsWith(".vkpc") || name.endsWith(".spvopt") || name.endsWith(".xtc") || name.endsWith(".xvar")
                    || name.equals("vk_pipeline_cache.bin")) {
                if (f.delete()) n++;
            }
        }
        return n;
    }

    // ---- Saves: the game keeps them in its own app folder (.../0000000000000000/<title>/00000001/...).
    static List<File> roots(Context c) {
        List<File> r = new ArrayList<>();
        File ext = c.getExternalFilesDir(null);
        if (ext != null) r.add(ext);
        r.add(c.getFilesDir());
        return r;
    }

    private static List<File> walk(File root) {
        List<File> out = new ArrayList<>();
        ArrayDeque<File> todo = new ArrayDeque<>();
        todo.add(root);
        int budget = 50000;
        while (!todo.isEmpty() && budget > 0) {
            File[] list = todo.poll().listFiles();
            if (list == null) continue;
            for (File f : list) {
                if (--budget <= 0) break;
                if (f.isDirectory()) todo.add(f);
                else out.add(f);
            }
        }
        return out;
    }

    private static boolean isSave(String path) {
        return path.contains("/0000000000000000/") && path.contains("/00000001/");
    }

    // Each save file with its name in the backup: "<root number>/<path inside that root>".
    static List<String[]> saveFiles(Context c) {
        List<String[]> out = new ArrayList<>();
        List<File> rs = roots(c);
        for (int i = 0; i < rs.size(); i++) {
            String base = rs.get(i).getPath() + "/";
            for (File f : walk(rs.get(i))) {
                String p = f.getPath();
                if (isSave(p) && p.startsWith(base)) out.add(new String[] {p, i + "/" + p.substring(base.length())});
            }
        }
        return out;
    }

    static long newestSave(Context c) {
        long t = 0;
        for (String[] s : saveFiles(c)) t = Math.max(t, new File(s[0]).lastModified());
        return t;
    }

    private File backupTo(boolean auto) throws Exception {
        List<String[]> files = saveFiles(a);
        if (files.isEmpty()) throw new Exception("No saves yet");
        File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), BACKUPS);
        dir.mkdirs();
        String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
        File out = new File(dir, "WWE2K17_saves_" + stamp + (auto ? "_auto" : "") + ".zip");
        byte[] buf = new byte[65536];
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(out))) {
            for (String[] s : files) {
                z.putNextEntry(new ZipEntry(s[1]));
                try (InputStream in = new FileInputStream(s[0])) {
                    int n;
                    while ((n = in.read(buf)) > 0) z.write(buf, 0, n);
                }
                z.closeEntry();
            }
        }
        if (auto) {  // keep the last 5 automatic backups
            File[] old = dir.listFiles((d, name) -> name.endsWith("_auto.zip"));
            if (old != null && old.length > 5) {
                Arrays.sort(old, (x, y) -> Long.compare(x.lastModified(), y.lastModified()));
                for (int i = 0; i < old.length - 5; i++) old[i].delete();
            }
        }
        return out;
    }

    @JavascriptInterface
    public void backupSaves(final String ignored) {
        new Thread(() -> {
            if (!LauncherActivity.hasAccess(a)) {
                toast("Allow file access first.");
                return;
            }
            try {
                File f = backupTo(false);
                toast("Saves backed up to Download/" + BACKUPS + "/" + f.getName());
            } catch (Exception e) {
                toast("Backup failed: " + e.getMessage());
            }
        }, "backup").start();
    }

    // Puts the saves from a backup zip (made by Back up saves) back where the game keeps them.
    void restoreSaves(final Uri zip) {
        new Thread(() -> {
            List<File> rs = roots(a);
            int n = 0;
            byte[] buf = new byte[65536];
            try (ZipInputStream z = new ZipInputStream(a.getContentResolver().openInputStream(zip))) {
                ZipEntry e;
                while ((e = z.getNextEntry()) != null) {
                    String name = e.getName();
                    int slash = name.indexOf('/');
                    if (e.isDirectory() || slash <= 0 || name.contains("..")) continue;
                    int root;
                    try { root = Integer.parseInt(name.substring(0, slash)); } catch (NumberFormatException x) { continue; }
                    if (root < 0 || root >= rs.size() || !isSave("/" + name)) continue;
                    File out = new File(rs.get(root), name.substring(slash + 1));
                    out.getParentFile().mkdirs();
                    try (OutputStream o = new FileOutputStream(out)) {
                        int k;
                        while ((k = z.read(buf)) > 0) o.write(buf, 0, k);
                    }
                    n++;
                }
            } catch (Exception e) {
                toast("Could not read that backup: " + e.getMessage());
                return;
            }
            if (n == 0) {
                toast("No WWE 2K17 saves in that file.");
                return;
            }
            a.getSharedPreferences(G, Context.MODE_PRIVATE).edit().putString("picked", "saves\nrestored").apply();
            a.runOnUiThread(a::pushState);
        }, "restore").start();
    }

    // The saves live in the app's private folder, which file managers cannot open; this opens the backups folder.
    @JavascriptInterface
    public void openSaveFolder(final String ignored) {
        a.runOnUiThread(() -> {
            try {
                new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), BACKUPS).mkdirs();
                Uri u = Uri.parse("content://com.android.externalstorage.documents/document/primary%3A"
                        + Uri.encode("Download/" + BACKUPS));
                a.startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(u, "vnd.android.document/directory"));
            } catch (Exception e) {
                Toast.makeText(a, "Save backups are in Download/" + BACKUPS, Toast.LENGTH_LONG).show();
            }
        });
    }

    // ---- Logs: <app files>/logs (the same folder the old screen's Copy logs reads).
    static File dlcDir(Context c) {
        File files = c.getExternalFilesDir(null);
        if (files == null) files = c.getFilesDir();
        return new File(files, "dlc");
    }

    static File newestLog(Context c) {
        File best = null;
        for (File root : roots(c)) {
            File[] list = new File(root, "logs").listFiles();
            if (list != null) for (File f : list)
                if (f.isFile() && (best == null || f.lastModified() > best.lastModified())) best = f;
        }
        return best;
    }

    private static String tail(File f, int max) throws Exception {
        try (RandomAccessFile r = new RandomAccessFile(f, "r")) {
            int len = (int) Math.min(r.length(), max);
            byte[] b = new byte[len];
            r.seek(r.length() - len);
            r.readFully(b);
            return new String(b, "UTF-8");
        }
    }

    /** What matters in a log that is too long to send: what says why something does not work (frame generation, warnings, errors),
     *  then its start (phone, driver, settings), then its end. */
    private static String digest(File f, int max) throws Exception {
        StringBuilder key = new StringBuilder(), head = new StringBuilder();
        java.util.HashMap<String, Integer> seen = new java.util.HashMap<>();
        try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(new java.io.FileInputStream(f), "UTF-8"))) {
            for (String l; (l = r.readLine()) != null; ) {
                if (l.length() > 400) l = l.substring(0, 400) + " ...";
                // 0.3.14: the speed lines (what holds a match back) count too; the file and stub noise of every start does not.
                boolean speed = l.contains("[why]") || l.contains("[threads]") || l.contains("[perf_hint]") || l.contains("[dynres]")
                        || l.contains("[heat]") || l.contains("[DRAIN]") || l.contains("display timing: presents") || l.contains("[wwe2k17][cpu]");
                boolean noise = l.contains("VFS:") || l.contains("ResolvePath(") || l.contains("[NtCreateFile] FAILED") || l.contains("XFileXctd")
                        || l.contains("Stub XFile") || l.contains("IoDismountVolume") || l.contains("BaseHeap::Alloc") || l.contains("[content]")
                        || l.contains("[scan] candidate");
                boolean matters = !noise && (speed || l.contains("[fg]") || l.contains("[warning]") || l.contains("[error]") || l.contains("[critical]"));
                if (matters && key.length() < max / 3) {
                    String kind = l.replaceAll("[0-9]+", "").replaceAll("^\\[[^\\]]*\\]", "");
                    if (kind.length() > 60) kind = kind.substring(0, 60);
                    Integer n = seen.get(kind);
                    seen.put(kind, n == null ? 1 : n + 1);
                    if (n == null || n < (speed ? 40 : 6)) key.append(l).append('\n');
                }
                // (the start: without the long list of the graphics chip's properties and the scan's candidates)
                if (head.length() < max / 3 && !noise && !l.contains("] * ")) head.append(l).append('\n');
            }
        }
        String end = tail(f, max / 3);
        return "WWE 2K17 log " + f.getName() + ", " + (f.length() >> 10) + " KB\n==== what matters\n" + key + "\n==== start\n" + head
                + "\n==== end\n" + (f.length() > max / 3 ? end.substring(end.indexOf('\n') + 1) : end);
    }

    private void showLog() {
        new Thread(() -> {
            File log = newestLog(a);
            if (log == null) {
                toast("No logs yet");
                return;
            }
            final String text;
            try {
                text = digest(log, 60000);
            } catch (Exception e) {
                toast("Could not read the log: " + e.getMessage());
                return;
            }
            a.runOnUiThread(() -> {
                TextView t = new TextView(a);
                t.setText(text);
                t.setTextSize(11);
                t.setTextIsSelectable(true);
                t.setPadding(24, 16, 24, 16);
                ScrollView s = new ScrollView(a);
                s.addView(t);
                new android.app.AlertDialog.Builder(a).setTitle(log.getName()).setView(s)
                        .setPositiveButton("Close", null).show();
            });
        }, "log-view").start();
    }

    /** The whole log as a file that can be attached: Download/WWE2K17_log.txt (needs the file access the game folder needs too). */
    private static boolean save(File log) {
        File to = new File(android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS), "WWE2K17_log.txt");
        try (java.io.InputStream in = new java.io.FileInputStream(log); java.io.OutputStream o = new java.io.FileOutputStream(to)) {
            byte[] b = new byte[65536];
            for (int n; (n = in.read(b)) > 0; ) o.write(b, 0, n);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    @JavascriptInterface
    public void shareLogs(final String ignored) {
        new Thread(() -> {
            File log = newestLog(a);
            if (log == null) {
                toast("No logs yet");
                return;
            }
            final String text;
            final boolean copied;
            try {
                text = digest(log, 150000);
                copied = save(log);
            } catch (Exception e) {
                toast("Could not read the log: " + e.getMessage());
                return;
            }
            a.runOnUiThread(() -> {
                Intent s = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                        .putExtra(Intent.EXTRA_SUBJECT, "WWE 2K17 log");
                a.startActivity(Intent.createChooser(s, "Share log"));
                if (copied) Toast.makeText(a, "The whole log is also in Download/WWE2K17_log.txt", Toast.LENGTH_LONG).show();
            });
        }, "share-log").start();
    }

    @JavascriptInterface
    public void clearLogs(final String ignored) {
        new Thread(() -> {
            for (File root : roots(a)) {
                File[] list = new File(root, "logs").listFiles();
                if (list != null) for (File f : list) if (f.isFile()) f.delete();
            }
            a.runOnUiThread(a::pushState);
        }, "clear-logs").start();
    }

    // Only web pages; the page's own link is the Volvision WWE page.
    @JavascriptInterface
    public void openLink(final String url) {
        final String u = url != null && url.startsWith("https://") ? url : SITE;
        a.runOnUiThread(() -> {
            try {
                a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(u)));
            } catch (Exception e) {
                Toast.makeText(a, u, Toast.LENGTH_LONG).show();
            }
        });
    }
}
