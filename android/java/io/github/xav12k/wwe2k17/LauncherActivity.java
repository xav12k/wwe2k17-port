// WWE 2K17 Android: the animated launcher by Shadow Xavier (a full-screen WebView showing assets/launcher/index.html).
// It is the app's start screen (after the intro video). It only starts things: PLAY and the old screens (DLC, driver,
// layout editor) hand over to MainActivity, which keeps all the game-start code; the settings the page changes are
// written into the same preferences ("wwe2k17") MainActivity reads. The mapping is in LauncherBridge.
package io.github.xav12k.wwe2k17;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.hardware.input.InputManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class LauncherActivity extends Activity {
    static final String PREFS_LAUNCHER = "launcher_settings";
    static final String PREFS_GAME = "wwe2k17";
    static final String DEFAULT_FOLDER = "/sdcard/Download/WWE 2K17";
    private static final int BG = 0xFFF2F2F0;
    static final int REQ_FOLDER = 8101, REQ_ISO = 8102, REQ_XEX = 8103, REQ_SAVES = 8104;
    private static boolean autoUpdateDone;


    // The longer lists scroll inside the page's own layout (the rows area ends above the controller hints).
    private static final String EXTRA_SCROLL = ""
            + "var st=document.createElement('style');st.textContent='.rows{overflow-y:auto;-webkit-overflow-scrolling:touch;scrollbar-width:none;padding-right:2px}.rows::-webkit-scrollbar{display:none}';document.head.appendChild(st);"
            + "function fitRows(){var r=document.querySelector('#section .rows');if(!r)return;var y=0,e=r;while(e&&e.id!=='s'){y+=e.offsetTop;e=e.offsetParent}r.style.maxHeight=Math.max(120,540-y-52)+'px'}"
            + "var _render=render;render=function(p,d){_render(p,d);fitRows();setTimeout(fitRows,60)};"
            + "var _hl=hl;hl=function(){_hl();var r=document.querySelector('.row.sel');if(r)r.scrollIntoView({block:'nearest'})};";

    // Every option the old settings screen had, added as rows in the page's own white Graphics and Game sections
    // (index.html on disk is not changed: its row lists are extended here, once, with its own seg() / tog() helpers).
    private static final String EXTRA_ROWS = "try{if(!window.__adv){window.__adv=1;"
            + "var g=PAGES.find(function(p){return p.id==='graphics'}).rows, m=PAGES.find(function(p){return p.id==='game'}).rows;"
            + "g.push(seg('GPU profile','gpuProfile',['Balanced','Fast'],'Fast: more shortcuts'),"
            + "tog('Performance mode','perfMode','540p at most + sharpening'),"
            + "tog('Dynamic resolution','dynRes','Lowers resolution when frames drop'),"
            + "tog('Sharpening upscaler','upscaler'),"
            + "seg('Texture quality','texQuality',['High','Medium','Low']),"
            + "seg('Texture filtering','aniso',['Game','2×','4×','8×','16×']),"
            + "tog('Anti-aliasing (MSAA)','msaa','Original 4x, slow'),"
            + "tog('V-Sync','vsync'),"
            + "seg('Frame generation','frameGen',['Off','60','120'],'60: cooler. 120: strong phones'),"
            + "seg('Screen shape','screenShape',['16:9','18:9','19.5:9','20:9','21:9','Fill']),"
            + "tog('Crowd off','crowdOff','Faster; not with True Native'));"
            + "m.push(tog('Fast CPU cores','bigCores'),tog('Game speed fix','dtPatch','Keeps 100% speed at low FPS'),"
            + "tog('Entrances at 60 FPS','entrance60','Test: may run fast'),"
            + "tog('TN smooth pacing','tnPace','Test'),tog('TN Snapdragon fix','tnAdreno','Test: for Adreno phones'),"
            + "tog('TN model fix','tnSkin','Test: black spikes'),tog('TN blur fix','tnBlur','Test: blurry picture'),"
            + "tog('Frame time monitor','showFrameTime'),tog('Battery temperature','showTemp'));"
            + EXTRA_SCROLL
            + "}}catch(e){}";

    private WebView web;
    private boolean pageReady;
    private int stickX, stickY, hatX, hatY;
    private final InputManager.InputDeviceListener padListener = new InputManager.InputDeviceListener() {
        @Override public void onInputDeviceAdded(int id) { padChanged(); }
        @Override public void onInputDeviceRemoved(int id) { padChanged(); }
        @Override public void onInputDeviceChanged(int id) { padChanged(); }
    };

    private void padChanged() {
        js("setValues({gamepad:" + JSONObject.quote(gamepadConnected() ? "Connected" : "Not connected") + "})");
    }

    static boolean gamepadConnected() {
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice d = InputDevice.getDevice(id);
            if (d == null || d.isVirtual()) continue;
            int s = d.getSources();
            if ((s & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
                    || (s & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK) return true;
        }
        return false;
    }

    // The page scales its 1088 x 540 stage with its own fit(), from innerWidth / innerHeight; on some phones that came out
    // far too big. This sets the scale from the WebView's real size instead (in CSS px = dp), now and on every size change.
    void applyFit() {
        if (web == null || !pageReady || web.getWidth() == 0 || web.getHeight() == 0) return;
        float d = getResources().getDisplayMetrics().density;
        float w = (web.getWidth() - web.getPaddingLeft() - web.getPaddingRight()) / d;
        float h = (web.getHeight() - web.getPaddingTop() - web.getPaddingBottom()) / d;
        web.evaluateJavascript("(function(){var W=" + w + ",H=" + h + ";window.__W=W;window.__H=H;"
                + "document.documentElement.style.width=W+'px';document.documentElement.style.height=H+'px';"
                + "document.body.style.width=W+'px';document.body.style.height=H+'px';"
                + "if(!window.__fit2){window.__fit2=function(){var e=document.getElementById('s');if(!e)return;"
                + "var s=Math.min(window.__W/1088,window.__H/540);"
                + "e.style.transform='translate(-50%,-50%) scale('+s+')';};"
                + "addEventListener('resize',window.__fit2);}"
                + "window.__fit2();})()", null);
    }

    // Runs a piece of script in the page (from any thread).
    void js(final String code) {
        runOnUiThread(() -> {
            if (web != null && pageReady) web.evaluateJavascript("try{" + code + "}catch(e){}", null);
        });
    }

    static String versionName(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "";
        }
    }

    @Override
    @SuppressWarnings("SetJavaScriptEnabled")
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        SharedPreferences gp = getSharedPreferences(PREFS_GAME, MODE_PRIVATE);
        // Back from the game in a recycled process: no intro again (the same rule MainActivity had).
        if (!IntroActivity.done && gp.getBoolean("from_game", false)) IntroActivity.done = true;
        if (!IntroActivity.done) {  // the intro video (with the credits) still comes first; it opens this screen after
            startActivity(new Intent(this, IntroActivity.class));
            finish();
            return;
        }
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        getWindow().setAttributes(lp);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);

        web = new WebView(this);
        web.setBackgroundColor(BG);  // never flashes another colour while loading
        web.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        web.setVerticalScrollBarEnabled(false);
        web.setHorizontalScrollBarEnabled(false);
        web.setLongClickable(false);
        web.setOnLongClickListener(v -> true);
        web.setHapticFeedbackEnabled(false);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);    // the page remembers which superstar it showed last (localStorage)
        s.setAllowFileAccess(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setSupportZoom(false);
        s.setBuiltInZoomControls(false);
        s.setDisplayZoomControls(false);
        s.setTextZoom(100);
        s.setUseWideViewPort(false);  // the layout width is the WebView's own width (no zoomed-out layout)
        s.setLoadWithOverviewMode(false);
        if ((getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0) WebView.setWebContentsDebuggingEnabled(true);
        web.setWebChromeClient(new WebChromeClient());
        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView v, String url) {
                pageReady = true;
                applyFit();
                web.postDelayed(() -> applyFit(), 300);
                web.postDelayed(() -> applyFit(), 1200);
                pushState();
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView v, android.webkit.WebResourceRequest r) {
                return true;  // the page never navigates away; links go through Android.openLink
            }
        });
        web.addJavascriptInterface(new LauncherBridge(this), "Android");
        web.addOnLayoutChangeListener((v, lx, ty, rx, by, olx, oty, orx, oby) -> {
            if (rx - lx != orx - olx || by - ty != oby - oty) applyFit();
        });
        // keep the page clear of the camera cut-out and any system bar: pad the WebView by the safe insets
        getWindow().getDecorView().setOnApplyWindowInsetsListener((dv, insets) -> {
            View v = web;
            int l = 0, t = 0, r = 0, bt = 0;
            if (Build.VERSION.SDK_INT >= 28 && insets.getDisplayCutout() != null) {
                android.view.DisplayCutout dc = insets.getDisplayCutout();
                l = dc.getSafeInsetLeft(); t = dc.getSafeInsetTop(); r = dc.getSafeInsetRight(); bt = dc.getSafeInsetBottom();
            }
            v.setPadding(l, t, r, bt);
            return dv.onApplyWindowInsets(insets);
        });
        android.widget.FrameLayout root = new android.widget.FrameLayout(this);
        root.setBackgroundColor(BG);
        root.addView(web, new android.widget.FrameLayout.LayoutParams(-1, -1));
        setContentView(root);
        hideSystemBars();
        applyKeepScreenOn();
        web.loadUrl("file:///android_asset/launcher/index.html");

        // The Volvision update check, once per app start (MainActivity is no longer the first screen).
        if (!autoUpdateDone && getSharedPreferences(PREFS_LAUNCHER, MODE_PRIVATE).getBoolean("autoUpdate", true)) {
            autoUpdateDone = true;
            MainActivity.updateChecked = true;  // the old screen does not ask again
            web.postDelayed(() -> VolvisionUpdateChannel.checkForUpdates(this, versionName(this), true), 800);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        hideSystemBars();
        applyKeepScreenOn();
        InputManager im = (InputManager) getSystemService(Context.INPUT_SERVICE);
        if (im != null) im.registerInputDeviceListener(padListener, null);
        if (pageReady) pushState();
        tellStopped();
    }

    /** What the game wrote when the graphics driver stopped: "system", or the driver's folder, "|" and its way of drawing; or "". */
    static String stopped(Context c) {
        File f = new File(c.getFilesDir(), "gpu_stopped.txt");
        if (!f.isFile()) return "";
        try { return new String(java.nio.file.Files.readAllBytes(f.toPath()), "UTF-8").trim(); } catch (Exception e) { return ""; }
    }
    private void tellStopped() {
        File f = new File(getFilesDir(), "gpu_stopped.txt");
        SharedPreferences p = getSharedPreferences(PREFS_LAUNCHER, MODE_PRIVATE);
        if (!f.isFile() || p.getLong("stopped_told", 0) == f.lastModified()) return;
        p.edit().putLong("stopped_told", f.lastModified()).apply();
        String note = stopped(this);
        String text = note.equals("system")
                ? "The game had to close, because your phone's graphics driver stopped. Please start it again. If it happens often, turn Frame generation off or lower the resolution."
                : note.endsWith("|-")
                ? "The game had to close, because the chosen graphics driver stopped. Please go back to the System driver: Graphics, Vulkan driver."
                : note.endsWith("|3")
                ? "The game had to close, because the chosen graphics driver stopped, also in its safest mode. Please choose another driver: Graphics, Vulkan driver."
                : "The game had to close, because the chosen graphics driver stopped. The next start uses it in a safer mode. If it happens again, choose another driver: Graphics, Vulkan driver.";
        android.app.AlertDialog.Builder box = new android.app.AlertDialog.Builder(this).setTitle("The graphics driver stopped")
                .setMessage(text).setPositiveButton("OK", null);
        final SharedPreferences game = getSharedPreferences(PREFS_GAME, MODE_PRIVATE);
        if (game.getInt(FrameGen.PREF, 0) != 0) box.setNeutralButton("Turn frame generation off", (d, w) -> {
            game.edit().putInt(FrameGen.PREF, 0).apply();
            if (pageReady) pushState();
        });
        box.show();
    }

    @Override
    protected void onPause() {
        super.onPause();
        InputManager im = (InputManager) getSystemService(Context.INPUT_SERVICE);
        if (im != null) im.unregisterInputDeviceListener(padListener);
    }

    @Override
    protected void onDestroy() {
        if (web != null) {
            web.removeJavascriptInterface("Android");
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            hideSystemBars();
            if (web != null) web.postDelayed(() -> applyFit(), 200);
        }
    }

    @SuppressWarnings("deprecation")
    private void hideSystemBars() {
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            android.view.WindowInsetsController c = getWindow().getInsetsController();
            if (c != null) {
                c.hide(android.view.WindowInsets.Type.statusBars() | android.view.WindowInsets.Type.navigationBars());
                c.setSystemBarsBehavior(android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        }
    }

    void applyKeepScreenOn() {
        boolean on = getSharedPreferences(PREFS_LAUNCHER, MODE_PRIVATE).getBoolean("keepScreenOn", true);
        if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    static boolean hasAccess(Context c) {
        if (Build.VERSION.SDK_INT >= 30) return Environment.isExternalStorageManager();
        return c.checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE)
                == android.content.pm.PackageManager.PERMISSION_GRANTED;
    }

    // The real state, worked out off the main thread (it looks at the game folder), then sent to the page:
    // setSettings({...}), setValues({...}) and setInfo({ready, version}), plus a waiting pick result (onPicked).
    void pushState() {
        final String settings;
        try {
            settings = LauncherBridge.settingsJson(this).toString();
        } catch (Exception e) {
            return;
        }
        final Context app = getApplicationContext();
        new Thread(() -> {
            SharedPreferences gp = app.getSharedPreferences(PREFS_GAME, MODE_PRIVATE);
            boolean access = hasAccess(app);
            File game = new File(gp.getString("folder", DEFAULT_FOLDER));
            String status, source, dlc = "None installed", lastSession = "No sessions yet", lastSave = "None yet";
            try {
                boolean iso = game.isFile() && game.getName().toLowerCase(Locale.US).endsWith(".iso");
                boolean xex = game.isDirectory() && new File(game, "default.xex").isFile();
                source = iso ? "Disc image (.iso)" : "Extracted folder";
                if (!access) status = "No file access";
                else if (iso || xex) status = "Ready";
                else status = "Missing";
                int n = 0;
                File[] dl = LauncherBridge.dlcDir(app).listFiles();
                if (dl != null) for (File f : dl) if (f.isFile()) n++;
                if (n > 0) dlc = n + " installed";
                File log = LauncherBridge.newestLog(app);
                SimpleDateFormat day = new SimpleDateFormat("d MMM yyyy, HH:mm", Locale.getDefault());
                if (log != null) lastSession = day.format(new Date(log.lastModified()));
                long save = LauncherBridge.newestSave(app);
                if (save > 0) lastSave = day.format(new Date(save));
            } catch (Exception e) {
                status = "Unknown";
                source = "Extracted folder";
            }
            final String values, info;
            try {
                String drv = gp.getString("driver", "");
                String low = drv.toLowerCase(Locale.ROOT);
                String drvName = drv.isEmpty() ? "System" : low.contains("built_in") ? "Turnip (built in)" : low.contains("turnip") ? "Turnip"
                        : low.contains("malisx2") ? "MaliSX2" : "Custom";
                String version = versionName(app);
                values = new JSONObject().put("status", status).put("folder", game.getPath()).put("source", source)
                        .put("dlc", dlc).put("access", access ? "Allowed" : "Not allowed").put("driver", drvName)
                        .put("gamepad", gamepadConnected() ? "Connected" : "Not connected").put("lastSave", lastSave)
                        .put("lastSession", lastSession).put("build", "v" + version).put("args", gp.getString("args", ""))
                        .toString();
                boolean tn = gp.getInt("true_native", 0) == 1;
                info = new JSONObject().put("ready", "READY TO PLAY · " + (tn ? "TRUE NATIVE" : "VULKAN"))
                        .put("version", "v" + version).toString();
            } catch (Exception e) {
                return;
            }
            final String js = "(function(){"
                    + EXTRA_ROWS
                    + "try{setSettings(" + settings + ");}catch(e){}"
                    + "try{setValues(" + values + ");}catch(e){}"
                    + "try{setInfo(" + info + ");}catch(e){}"
                    + "})()";
            final String picked = gp.getString("picked", "");
            if (!picked.isEmpty()) gp.edit().remove("picked").apply();
            runOnUiThread(() -> {
                if (web == null) return;
                web.evaluateJavascript(js, null);
                int nl = picked.indexOf('\n');
                if (nl > 0) web.evaluateJavascript("try{onPicked(" + JSONObject.quote(picked.substring(0, nl)) + ","
                        + JSONObject.quote(picked.substring(nl + 1)) + ");}catch(e){}", null);
            });
        }, "launcher-state").start();
    }

    // ---- File pickers (Storage Access Framework). The game reads files in place, so a pick becomes a real path.
    void openPicker(int req) {
        Intent i;
        if (req == REQ_FOLDER) {
            i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        } else {
            i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
        }
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            i.putExtra(android.provider.DocumentsContract.EXTRA_INITIAL_URI,
                    android.provider.DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Download"));
        } catch (Throwable ignored) {
        }
        try {
            startActivityForResult(i, req);
        } catch (Exception e) {
            Toast.makeText(this, "No file picker on this phone.", Toast.LENGTH_LONG).show();
        }
    }

    // A document id "primary:Download/x" or "1234-ABCD:x" (or "raw:/storage/...") -> a path; null when it has none.
    static String pathOfDocId(String id) {
        if (id == null) return null;
        if (id.startsWith("raw:")) return id.substring(4);
        int c = id.indexOf(':');
        if (c <= 0) return null;
        String vol = id.substring(0, c), rel = id.substring(c + 1);
        String root = vol.equalsIgnoreCase("primary") ? Environment.getExternalStorageDirectory().getPath() : "/storage/" + vol;
        return rel.isEmpty() ? root : root + "/" + rel;
    }

    private String pathOf(Uri u, boolean tree) {
        try {
            String id = tree ? android.provider.DocumentsContract.getTreeDocumentId(u)
                    : android.provider.DocumentsContract.getDocumentId(u);
            String p = pathOfDocId(id);
            if (p != null && new File(p).exists()) return p;
        } catch (Exception ignored) {
        }
        try (android.database.Cursor c = getContentResolver().query(u, new String[] {"_data"}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                String p = c.getString(0);
                if (p != null && new File(p).exists()) return p;
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private void picked(String kind, String value) {
        getSharedPreferences(PREFS_GAME, MODE_PRIVATE).edit().putString("picked", kind + "\n" + value).apply();
        pushState();
    }

    @Override
    protected void onActivityResult(int req, int result, Intent data) {
        super.onActivityResult(req, result, data);
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        Uri u = data.getData();
        try {
            getContentResolver().takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (Exception ignored) {  // not every provider offers it; the path is what the game uses
        }
        SharedPreferences gp = getSharedPreferences(PREFS_GAME, MODE_PRIVATE);
        if (req == REQ_SAVES) {
            new LauncherBridge(this).restoreSaves(u);
            return;
        }
        String path = pathOf(u, req == REQ_FOLDER);
        if (path == null) {
            Toast.makeText(this, "Could not find that file's path. In the picker, open the phone's Internal storage "
                    + "(or SD card) and pick it there.", Toast.LENGTH_LONG).show();
            return;
        }
        File f = new File(path);
        String kind = req == REQ_FOLDER ? "folder" : req == REQ_ISO ? "iso" : "xex";
        if (req == REQ_FOLDER && !new File(f, "default.xex").isFile()) {  // picked one level too high
            File[] kids = f.listFiles();
            if (kids != null) for (File k : kids) if (k.isDirectory() && new File(k, "default.xex").isFile()) { f = k; break; }
        }
        if (req == REQ_XEX) f = f.getParentFile();
        if (f == null) return;
        if (req == REQ_ISO && !f.getName().toLowerCase(Locale.US).endsWith(".iso")) {
            Toast.makeText(this, "That is not a .iso file.", Toast.LENGTH_LONG).show();
            return;
        }
        if (req != REQ_ISO && !new File(f, "default.xex").isFile()) {
            Toast.makeText(this, "default.xex was not found there. Pick the folder that contains it.", Toast.LENGTH_LONG).show();
            return;
        }
        gp.edit().putString("folder", f.getPath()).apply();
        picked(kind, f.getPath());
    }

    // ---- Controller: the page understands the arrow keys, Enter, Escape and PageUp / PageDown.
    private void sendKey(int action, int code) {
        if (web != null) web.dispatchKeyEvent(new KeyEvent(action, code));
    }

    private void tap(int code) {
        sendKey(KeyEvent.ACTION_DOWN, code);
        sendKey(KeyEvent.ACTION_UP, code);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int code = e.getKeyCode();
        int mapped = 0;
        if (code == KeyEvent.KEYCODE_BUTTON_A || code == KeyEvent.KEYCODE_BUTTON_START) mapped = KeyEvent.KEYCODE_ENTER;
        else if (code == KeyEvent.KEYCODE_BUTTON_B) mapped = KeyEvent.KEYCODE_ESCAPE;
        else if (code == KeyEvent.KEYCODE_BUTTON_L1) mapped = KeyEvent.KEYCODE_PAGE_UP;
        else if (code == KeyEvent.KEYCODE_BUTTON_R1) mapped = KeyEvent.KEYCODE_PAGE_DOWN;
        if (mapped != 0) {
            if (e.getRepeatCount() == 0) sendKey(e.getAction(), mapped);
            return true;
        }
        return super.dispatchKeyEvent(e);  // the D-pad keys (KEYCODE_DPAD_*) reach the page as arrow keys
    }

    // Left stick, and pads that send the D-pad as hat axes: one arrow key per push.
    @Override
    public boolean onGenericMotionEvent(MotionEvent e) {
        if ((e.getSource() & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK && e.getAction() == MotionEvent.ACTION_MOVE) {
            stickX = axisStep(e.getAxisValue(MotionEvent.AXIS_X), stickX, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT);
            stickY = axisStep(e.getAxisValue(MotionEvent.AXIS_Y), stickY, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN);
            hatX = axisStep(e.getAxisValue(MotionEvent.AXIS_HAT_X), hatX, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT);
            hatY = axisStep(e.getAxisValue(MotionEvent.AXIS_HAT_Y), hatY, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN);
            return true;
        }
        return super.onGenericMotionEvent(e);
    }

    private int axisStep(float v, int was, int minusKey, int plusKey) {
        int dir = v < -0.6f ? -1 : v > 0.6f ? 1 : (Math.abs(v) < 0.3f ? 0 : was);
        if (dir != was && dir != 0) tap(dir < 0 ? minusKey : plusKey);
        return dir;
    }

    // ---- Back: the page closes its sheet or section first (handleBack); on the home screen, leave.
    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (!pageReady || web == null) {
            finish();
            return;
        }
        web.evaluateJavascript("(function(){try{return !!handleBack();}catch(e){return false;}})()", result -> {
            if (!"true".equals(result)) finish();
        });
    }
}
