package io.github.xav12k.wwe2k17;

import java.io.File;
import java.io.RandomAccessFile;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

// Finds the game on the phone so the player does not have to choose it: a folder whose default.xex is WWE 2K17 (title
// ID 545408BA in the XEX header), or an Xbox 360 disc image (.iso) whose default.xex is. Other games' folders and
// images are left out. Nothing is changed or copied; only folder lists and the first 64 KB of a default.xex are read.
final class GameFinder {
    static final int TITLE_ID = 0x545408BA;                 // WWE 2K17
    static final long MIN_ISO_BYTES = 1L << 30;             // a smaller .iso is not this game's disc
    private static final int MAX_DEPTH = 5, MAX_FOLDERS = 20000;

    static final class Found {
        final File path;          // the game folder, or the .iso file
        final boolean iso;
        final boolean original;   // an .iso or the original default.xex (the ORIGINAL build of the app); else the patched one
        final boolean matches;    // the kind this app was built for
        Found(File path, boolean iso, boolean original, boolean matches) {
            this.path = path; this.iso = iso; this.original = original; this.matches = matches;
        }
        String label() {
            String kind = iso ? "Disc image" : original ? "Game folder (original)" : "Game folder (patched)";
            return kind + (matches ? "" : " - needs the other build of this app") + "\n" + path.getPath();
        }
    }

    // The same rule as the launcher's wrong-app check: the patched default.xex is the big one.
    static boolean isOriginalXex(File xex) {
        return xex.length() < 10L * 1024 * 1024;
    }

    // The title ID in an XEX2 header (optional header 0x00040006, execution info: media, version, base version, title).
    static int xexTitleId(byte[] b, int n) {
        if (n < 24 || b[0] != 'X' || b[1] != 'E' || b[2] != 'X' || b[3] != '2') return 0;
        long count = be32(b, 20);
        for (long i = 0; i < count && 24 + i * 8 + 8 <= n; i++) {
            int at = (int) (24 + i * 8);
            long key = be32(b, at), value = be32(b, at + 4);
            if (key == 0x00040006L) return value + 16 <= n ? (int) be32(b, (int) value + 12) : 0;
        }
        return 0;
    }

    static int xexTitleId(File xex) {
        try (RandomAccessFile r = new RandomAccessFile(xex, "r")) {
            byte[] b = new byte[(int) Math.min(1 << 16, r.length())];
            r.readFully(b);
            return xexTitleId(b, b.length);
        } catch (Exception e) {
            return 0;
        }
    }

    // roots: the phone's storage and any SD card. appOriginal: this app is the ORIGINAL build. Games of the app's own
    // kind come first in the result.
    static List<Found> scan(List<File> roots, boolean appOriginal, long maxMillis) {
        List<Found> same = new ArrayList<>(), other = new ArrayList<>();
        long end = System.currentTimeMillis() + maxMillis;
        int folders = 0;
        ArrayDeque<Object[]> queue = new ArrayDeque<>();
        for (File r : roots) if (r != null) queue.add(new Object[] {r, 0});
        while (!queue.isEmpty() && folders < MAX_FOLDERS && System.currentTimeMillis() < end) {
            Object[] item = queue.poll();
            File dir = (File) item[0];
            int depth = (Integer) item[1];
            File[] kids = dir.listFiles();
            if (kids == null) continue;
            folders++;
            File xex = null;
            for (File k : kids) if (k.getName().equalsIgnoreCase("default.xex") && k.isFile()) { xex = k; break; }
            if (xex != null) {
                // a game's folder (this game or another): thousands of files below it, none of them a second game
                if (xexTitleId(xex) == TITLE_ID) {
                    boolean orig = isOriginalXex(xex);
                    (orig == appOriginal ? same : other).add(new Found(dir, false, orig, orig == appOriginal));
                }
                continue;
            }
            for (File k : kids) {
                String name = k.getName();
                if (name.startsWith(".")) continue;
                if (k.isDirectory()) {
                    if (depth == 0 && name.equals("Android")) continue;   // other apps' folders: not readable
                    if (depth < MAX_DEPTH) queue.add(new Object[] {k, depth + 1});
                } else if (name.toLowerCase(Locale.ROOT).endsWith(".iso") && k.length() >= MIN_ISO_BYTES
                        && IsoCheck.titleId(k) == TITLE_ID) {
                    (appOriginal ? same : other).add(new Found(k, true, true, appOriginal));
                }
            }
        }
        same.addAll(other);
        return same;
    }

    private static long be32(byte[] b, int o) {
        return (b[o] & 0xFFL) << 24 | (b[o + 1] & 0xFFL) << 16 | (b[o + 2] & 0xFFL) << 8 | (b[o + 3] & 0xFFL);
    }
}
