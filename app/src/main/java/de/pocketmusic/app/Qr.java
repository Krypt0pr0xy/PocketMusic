package de.pocketmusic.app;

import android.graphics.Bitmap;

/** QR-Code für kurze Adressen: Version 3, Fehlerkorrektur L, höchstens 53 Byte, Maske 0. */
final class Qr {
    static final int SIZE = 29, MAX = 53;
    private static final int DATA = 55, ECC = 15;
    private static final String FORMAT = "111011111000100"; // L, Maske 0

    private Qr() {}

    static boolean[][] encode(String text) {
        byte[] in = text.getBytes(Library.UTF8);
        if (in.length > MAX) throw new IllegalArgumentException("Zu lang für den QR-Code");
        int[] cw = new int[DATA + ECC];
        // 4 Bit Modus (Byte), 8 Bit Länge, Inhalt, 4 Bit Ende: alles um ein halbes Byte versetzt
        cw[0] = 0x40 | in.length >> 4;
        cw[1] = (in.length & 15) << 4;
        for (int i = 0; i < in.length; i++) {
            cw[i + 1] |= (in[i] & 255) >> 4;
            cw[i + 2] = (in[i] & 15) << 4;
        }
        for (int i = in.length + 2, k = 0; i < DATA; i++, k++) cw[i] = k % 2 == 0 ? 0xEC : 0x11;
        ecc(cw);

        boolean[][] m = new boolean[SIZE][SIZE], used = new boolean[SIZE][SIZE];
        finder(m, used, 0, 0);
        finder(m, used, 0, SIZE - 7);
        finder(m, used, SIZE - 7, 0);
        for (int y = -2; y <= 2; y++)
            for (int x = -2; x <= 2; x++) set(m, used, 22 + y, 22 + x, Math.max(Math.abs(x), Math.abs(y)) != 1);
        for (int i = 8; i < SIZE - 8; i++) {
            set(m, used, 6, i, i % 2 == 0);
            set(m, used, i, 6, i % 2 == 0);
        }
        set(m, used, SIZE - 8, 8, true);
        for (int i = 0; i < 15; i++) {
            boolean b = FORMAT.charAt(i) == '1';
            if (i < 8) set(m, used, 8, i < 6 ? i : i + 1, b);
            else set(m, used, i == 8 ? 7 : 14 - i, 8, b);
            if (i < 7) set(m, used, SIZE - 1 - i, 8, b);
            else set(m, used, 8, SIZE - 15 + i, b);
        }
        int bit = 0;
        for (int right = SIZE - 1; right > 0; right -= 2) {
            if (right == 6) right = 5;
            for (int n = 0; n < SIZE; n++) {
                int y = ((right + 1) & 2) == 0 ? SIZE - 1 - n : n;
                for (int x = right; x > right - 2; x--) {
                    if (used[y][x]) continue;
                    boolean b = bit < cw.length * 8 && (cw[bit >> 3] >> (7 - (bit & 7)) & 1) == 1;
                    bit++;
                    m[y][x] = b != ((x + y) % 2 == 0);
                }
            }
        }
        return m;
    }

    private static void set(boolean[][] m, boolean[][] used, int y, int x, boolean b) {
        m[y][x] = b;
        used[y][x] = true;
    }

    private static void finder(boolean[][] m, boolean[][] used, int top, int left) {
        for (int y = -1; y < 8; y++) {
            for (int x = -1; x < 8; x++) {
                if (top + y < 0 || left + x < 0 || top + y >= SIZE || left + x >= SIZE) continue;
                int d = Math.max(Math.abs(x - 3), Math.abs(y - 3));
                set(m, used, top + y, left + x, d != 2 && d != 4);
            }
        }
    }

    private static int mul(int a, int b) {
        int r = 0;
        for (; b > 0; b >>= 1) {
            if ((b & 1) == 1) r ^= a;
            a = a << 1 ^ (a > 127 ? 0x11D : 0);
        }
        return r;
    }

    /** Reed-Solomon */
    private static void ecc(int[] cw) {
        int[] gen = new int[ECC + 1], rest = new int[DATA + ECC];
        gen[0] = 1;
        for (int i = 0, root = 1; i < ECC; i++, root = mul(root, 2))
            for (int k = i + 1; k > 0; k--) gen[k] ^= mul(gen[k - 1], root);
        System.arraycopy(cw, 0, rest, 0, DATA);
        for (int i = 0; i < DATA; i++) {
            int f = rest[i];
            for (int k = 0; k <= ECC; k++) rest[i + k] ^= mul(gen[k], f);
        }
        System.arraycopy(rest, DATA, cw, DATA, ECC);
    }

    /** Schwarz auf Weiß mit Rand, unabhängig vom Design, damit jede Kamera ihn liest */
    static Bitmap bitmap(String text, int scale) {
        boolean[][] m = encode(text);
        int n = (SIZE + 8) * scale;
        int[] px = new int[n * n];
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                int a = y / scale - 4, b = x / scale - 4;
                px[y * n + x] = a >= 0 && b >= 0 && a < SIZE && b < SIZE && m[a][b] ? 0xFF000000 : 0xFFFFFFFF;
            }
        }
        return Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888);
    }
}
