package io.github.xav12k.wwe2k17;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.view.Display;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;

/**
 * Frame generation (from the GALVAN port): one made picture goes between each two of the game's (the SDK's vulkan_framegen.cpp,
 * Bloodframe). 1: the game at an even 30, shown at 60. 2: at 60, shown at 120, for strong phones with a 120 Hz screen. What makes the pictures is not in this app: the MAKO-FG model by Eugenio Segala
 * (CC BY-NC 4.0, non-commercial use only) is fetched from its author's page when the player turns this on.
 */
final class FrameGen {
    static final String PREF = "framegen";
    private static final String FROM = "https://huggingface.co/eugeniosegala/MAKO-FG/resolve/18d7d690515a658c993f84029b245cb710cb83f2/";
    private static final String[][] FILES = {
        { "LICENSE", "e990112837dcd5af880065d292f22f394f87c69912f957eabc54dc0285c6a7fc" },
        { "model/mixture.spv", "f5395a370e03783273c68295c1b11215e8c0c7c978e07299b68d7e843d6c0e8e" },
        { "model/ops.spv", "431ec6d0224111435a62e9e1235d844cc9180083e9e5c79461b47d46a2b950ea" },
        { "model/transport.spv", "d2285a08b046fcb40ef63254589df3e1defa43e11e8f1026dd9a10c922db992d" },
        { "model/weights.bin", "08ed3acfefa71a6d29a208e9a64c73d6593bfc2e83eb0230fe4f8d62ff7ea781" },
    };

    private FrameGen() { }

    static File dir(Activity a) {
        File ext = a.getExternalFilesDir(null);
        return new File(ext != null ? ext : a.getFilesDir(), "mako-fg");
    }
    static File model(Activity a) { return new File(dir(a), "model"); }
    static boolean ready(Activity a) {
        for (String[] f : FILES) if (!new File(dir(a), f[0]).isFile()) return false;
        return true;
    }

    /** The fastest screen mode of the current size that both 30 and 60 fit into evenly (60, 120, 240 Hz; not 90 or 144), or null. */
    static Display.Mode screen(Activity a) {
        Display.Mode best = null;
        try {
            Display disp = a.getWindowManager().getDefaultDisplay();
            Display.Mode cur = disp.getMode();
            for (Display.Mode m : disp.getSupportedModes()) {
                int hz = Math.round(m.getRefreshRate());
                if (m.getPhysicalWidth() == cur.getPhysicalWidth() && m.getPhysicalHeight() == cur.getPhysicalHeight() && hz % 60 == 0
                        && (best == null || m.getRefreshRate() > best.getRefreshRate())) best = m;
            }
        } catch (Throwable ignored) { }
        return best;
    }
    static boolean screen120(Activity a) {
        Display.Mode m = screen(a);
        return m != null && m.getRefreshRate() > 110f;
    }

    /** Turned on without its model: asks, fetches it, then goes on; without a yes or a connection it is turned off. */
    static void need(Activity a, SharedPreferences p, Runnable then) {
        if (p.getInt(PREF, 0) == 2 && !screen120(a)) {
            p.edit().putInt(PREF, 1).apply();
            Toast.makeText(a, "This screen has no 120 Hz: frame generation is set to 60", Toast.LENGTH_LONG).show();
        }
        if (p.getInt(PREF, 0) < 1 || ready(a)) { then.run(); return; }
        Runnable without = () -> { p.edit().putInt(PREF, 0).apply(); then.run(); };
        new AlertDialog.Builder(a).setTitle("Frame generation")
            .setMessage("A made picture is shown between each two of the game's.\n\n60: the game runs at an even 30 and looks like 60, and the phone stays "
                + "cooler.\n120: the game runs at 60 and looks like 120, for strong phones; it takes more battery and gets warmer.\n\nYour touch is answered a little later, and fast movement can smear.\n\nIt needs a small model that is not in this app: MAKO FG by "
                + "Eugenio Segala, licence CC BY-NC 4.0 (non-commercial use only), from huggingface.co. Download it now?")
            .setPositiveButton("Download", (d, w) -> {
                AlertDialog wait = new AlertDialog.Builder(a).setTitle("Frame generation").setMessage("Downloading ...").setCancelable(false).show();
                new Thread(() -> {
                    String wrong = null;
                    try { fetch(a, wait); } catch (Exception e) { wrong = e.getMessage() != null ? e.getMessage() : e.toString(); }
                    final String why = wrong;
                    a.runOnUiThread(() -> {
                        try { wait.dismiss(); } catch (Exception ignored) { }
                        if (why == null) { then.run(); return; }
                        Toast.makeText(a, "Frame generation is off: the download failed (" + why + ")", Toast.LENGTH_LONG).show();
                        without.run();
                    });
                }, "fg-model").start();
            })
            .setNegativeButton("Leave it off", (d, w) -> without.run())
            .setOnCancelListener(d -> without.run()).show();
    }

    private static void fetch(Activity a, AlertDialog wait) throws Exception {
        for (int i = 0; i < FILES.length; i++) {
            final int n = i + 1;
            a.runOnUiThread(() -> wait.setMessage("Downloading file " + n + " of " + FILES.length + " ..."));
            File to = new File(dir(a), FILES[i][0]);
            if (to.isFile()) continue;
            to.getParentFile().mkdirs();
            File part = new File(to.getPath() + ".part");
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            HttpURLConnection c = (HttpURLConnection) new URL(FROM + FILES[i][0]).openConnection();
            c.setConnectTimeout(15000);
            c.setReadTimeout(30000);
            try {
                if (c.getResponseCode() != 200) throw new IOException("huggingface.co answered " + c.getResponseCode());
                try (InputStream in = c.getInputStream(); OutputStream o = new FileOutputStream(part)) {
                    byte[] b = new byte[1 << 15];
                    int all = 0;
                    for (int k; (k = in.read(b)) > 0 && all < 8 << 20; all += k) { o.write(b, 0, k); sha.update(b, 0, k); }
                }
            } finally { c.disconnect(); }
            StringBuilder h = new StringBuilder();
            for (byte x : sha.digest()) h.append(String.format("%02x", x));
            if (!h.toString().equals(FILES[i][1])) { part.delete(); throw new IOException("a file is not the one expected"); }
            if (!part.renameTo(to)) throw new IOException("no room to write");
        }
    }
}
