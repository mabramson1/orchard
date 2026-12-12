// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.mabramson1.orchard;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;

/**
 * What the panel shows while iOS is not there yet: Orchard's own mark, a small tree. The
 * trunk grows, three round leaves open on it one after another, and three fruits ripen in
 * them; after that the tree breathes a little while it waits (the app's icon is the same
 * picture, res/drawable/ic_launcher_foreground.xml).
 *
 * This fork carries its own picture (TRADEMARKS.md: a changed version gets a name and an
 * icon of its own). The picture is a function of the time alone and is drawn in its own
 * units: WIDTH wide, its middle at x = 0, y grows downwards.
 */
final class BootAnimation {
    /** Seconds after which the picture has been drawn; from then on it only idles. */
    static final float INTRO = 2.6f;
    /** The tree's width and how far it reaches above and below the origin. */
    static final float WIDTH = 232, TOP = -150, BOTTOM = 74;

    private static final int LEAF = 0xFF34C77B, LEAF_DARK = 0xFF1F9D5C, TRUNK = 0xFF8A5A3B, FRUIT = 0xFFFF5A4E;
    private static final float TAU = (float) (2 * Math.PI);

    // The leaves: three discs (x, y, radius), shown at these times.
    private static final float[][] LEAVES = {{-52, -58, 58}, {52, -58, 58}, {0, -98, 62}};
    private static final float[] LEAF_AT = {0.6f, 0.85f, 1.1f};
    // The fruits (x, y), shown at these times.
    private static final float[][] FRUITS = {{-58, -46}, {50, -70}, {6, -110}};
    private static final float[] FRUIT_AT = {1.6f, 1.85f, 2.1f};
    private static final float FRUIT_R = 13;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path trunk = new Path();

    BootAnimation() {
        fill.setStyle(Paint.Style.FILL);
        trunk.moveTo(-14, BOTTOM);
        trunk.lineTo(-9, -30);
        trunk.quadTo(-30, -52, -44, -62);
        trunk.lineTo(-36, -70);
        trunk.quadTo(-16, -56, 0, -40);
        trunk.quadTo(16, -56, 36, -70);
        trunk.lineTo(44, -62);
        trunk.quadTo(30, -52, 9, -30);
        trunk.lineTo(14, BOTTOM);
        trunk.close();
    }

    /** Draws the picture at `t` seconds, its origin at (cx, cy), `unit` pixels to a unit. */
    void draw(Canvas c, float cx, float cy, float unit, float t) {
        c.save();
        c.translate(cx, cy);
        c.scale(unit, unit);
        float breath = t < INTRO ? 0 : 0.5f - 0.5f * cos(TAU * (t - INTRO) / 3f);
        c.scale(1 + 0.015f * breath, 1 + 0.015f * breath, 0, BOTTOM);

        // The trunk grows up from the ground.
        float grow = cubicOut(seg(t, 0, 0.7f));
        if (grow > 0) {
            c.save();
            c.clipRect(-WIDTH, BOTTOM - (BOTTOM - TOP) * grow, WIDTH, BOTTOM);
            fill.setColor(TRUNK);
            c.drawPath(trunk, fill);
            c.restore();
        }
        // The leaves open, each with a slight overshoot.
        for (int i = 0; i < LEAVES.length; i++) {
            float s = backOut(seg(t, LEAF_AT[i], LEAF_AT[i] + 0.45f));
            if (s <= 0) continue;
            float[] l = LEAVES[i];
            fill.setColor(i == 2 ? LEAF : LEAF_DARK);
            c.drawCircle(l[0], l[1], l[2] * s, fill);
        }
        // The fruits ripen: they grow and turn from green to red.
        for (int i = 0; i < FRUITS.length; i++) {
            float s = backOut(seg(t, FRUIT_AT[i], FRUIT_AT[i] + 0.35f));
            if (s <= 0) continue;
            float[] f = FRUITS[i];
            fill.setColor(mix(LEAF, FRUIT, Math.min(1, s)));
            c.drawCircle(f[0], f[1], FRUIT_R * s, fill);
            fill.setColor(0x55FFFFFF);
            c.drawCircle(f[0] - 4 * s, f[1] - 4 * s, 3.5f * s, fill);
        }
        c.restore();
    }

    private static int mix(int a, int b, float k) {
        int r = (int) (((a >> 16) & 0xFF) + (((b >> 16) & 0xFF) - ((a >> 16) & 0xFF)) * k);
        int g = (int) (((a >> 8) & 0xFF) + (((b >> 8) & 0xFF) - ((a >> 8) & 0xFF)) * k);
        int bl = (int) ((a & 0xFF) + ((b & 0xFF) - (a & 0xFF)) * k);
        return 0xFF000000 | (r << 16) | (g << 8) | bl;
    }

    private static float seg(float t, float from, float to) {
        return Math.max(0, Math.min(1, (t - from) / (to - from)));
    }

    private static float cubicOut(float x) {
        float y = 1 - x;
        return 1 - y * y * y;
    }

    private static float backOut(float x) {
        if (x <= 0) return 0;
        float s = 1.70158f, y = x - 1;
        return 1 + y * y * ((s + 1) * y + s);
    }

    private static float cos(float x) {
        return (float) Math.cos(x);
    }
}
