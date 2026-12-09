package com.kazet.civilization;

/**
 * Tata letak box tim. Box = persegi 150x150 (radius 75). Jarak tepi border tengah ke tepi box terdekat = 150,
 * jarak antar box (sisi ke sisi) minimal 100 ke segala arah. 4 box pertama di diagonal (tepat 150 dari border tengah),
 * sisanya makin jauh. Seluruhnya di dalam border utama 2000 (+-1000). Slot ditentukan urutan tim dibuat.
 */
public final class BoxLayout {

    /** Radius box (setengah sisi). */
    public static final int BOX_HALF = 75;
    public static final int BOX_SIZE = BOX_HALF * 2;
    /** Jarak antar box (sisi ke sisi). */
    public static final int GAP = 100;
    /** Jarak tepi border tengah ke tepi box terdekat. */
    public static final int CENTER_GAP = 150;

    private static final int CENTER_HALF = (int) (WorldAndBorderManager.CENTER_SIZE / 2);
    private static final int DIAG = CENTER_HALF + CENTER_GAP + BOX_HALF;
    private static final int FAR = DIAG + BOX_HALF + GAP + BOX_HALF;
    private static final int MID = BOX_HALF + GAP + BOX_HALF;

    private static final int[][] SLOTS = {
            {DIAG, DIAG}, {-DIAG, DIAG}, {-DIAG, -DIAG}, {DIAG, -DIAG},
            {FAR, 0}, {0, FAR}, {-FAR, 0}, {0, -FAR},
            {FAR, MID}, {FAR, -MID}, {-FAR, MID}, {-FAR, -MID},
            {FAR, 2 * MID}, {FAR, -2 * MID}, {-FAR, 2 * MID}, {-FAR, -2 * MID}
    };

    private BoxLayout() { }

    public static int capacity() {
        return SLOTS.length;
    }

    /** Pusat box (x, z) untuk slot ke-i. */
    public static int[] center(int slot) {
        return new int[] {SLOTS[slot][0], SLOTS[slot][1]};
    }

    /** Titik (x, z) berada di dalam margin tertentu dari titik tengah atau box mana pun (dipakai chest loot). */
    public static boolean near(double x, double z, double margin) {
        if (Math.abs(x) <= CENTER_HALF + margin && Math.abs(z) <= CENTER_HALF + margin) return true;
        for (int[] s : SLOTS) {
            if (Math.abs(x - s[0]) <= BOX_HALF + margin && Math.abs(z - s[1]) <= BOX_HALF + margin) return true;
        }
        return false;
    }
}
