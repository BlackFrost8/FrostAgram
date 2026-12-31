#!/usr/bin/env python3
"""Exercise the filter, the places, the layers and the movement of what is in the cellar on a plain JVM; no SDK needed."""
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[1]
SRC = ROOT / "extensions/extension/src/main/java/com/frostagram/extension"

HARNESS = r'''
package com.frostagram.extension;
import java.util.*;
public class Harness {
    static final int W = 120, H = 90;
    static void check(String what, boolean ok) { if (!ok) throw new AssertionError(what); }
    interface Paint { int at(int x, int y); }
    static int[] picture(Paint paint) {
        int[] out = new int[W * H];
        for (int i = 0; i < out.length; i++) out[i] = paint.at(i % W, i / W);
        return out;
    }
    static boolean disc(int x, int y) { return Math.hypot(x - 60, y - 45) < 35; }
    static int alpha(int[] p, int x, int y) { return p[y * W + x] >>> 24; }
    static int light(int[] p, int x, int y) { return p[y * W + x] & 255; }

    static void filter() {
        // A red and white disc with nothing around it.
        int[] cut = picture((x, y) -> !disc(x, y) ? 0 : x < 60 ? 0xFFC01020 : 0xFFFFFFFF);
        StickerFilter.frost(cut, W, H);
        for (int pixel : cut) check("still has a colour", (pixel >> 16 & 255) == (pixel & 255) && (pixel >> 8 & 255) == (pixel & 255));
        check("something around it", alpha(cut, 2, 2) == 0 && cut[0] == 0);
        check("something to be seen through", alpha(cut, 45, 45) == 255 && alpha(cut, 75, 45) == 255);
        check("light is lighter", light(cut, 45, 45) < 60 && light(cut, 75, 45) > 200);
        check("its edge shines by itself", Math.abs(light(cut, 27, 45) - light(cut, 45, 45)) < 12);

        // A black cloak on nothing, with folds that are hardly lighter: they are all there, and it stays dark.
        int[] cloak = picture((x, y) -> !disc(x, y) ? 0 : x % 8 < 2 ? 0xFF0A1214 : (x + y) % 60 == 0 ? 0xFF50A0B0 : 0xFF010202);
        StickerFilter.frost(cloak, W, H);
        int fold = light(cloak, 56, 45), between = light(cloak, 60, 45), all = 0, count = 0;
        for (int pixel : cloak) if (pixel >>> 24 > 0) { all += pixel & 255; count++; }
        check("the folds are gone: " + fold + " and " + between, fold > between + 45 && between < 70);
        check("it is not dark any more: " + all / count, all / count < 95);
        check("a silhouette", alpha(cloak, 60, 45) == 255);

        // The same with what a poor cut left of a black background, down to the picture's end.
        int[] foot = picture((x, y) -> disc(x, y) ? x % 8 < 2 ? 0xFF0A181C : 0xFF010202 : y > 70 ? 0xFF000000 : 0);
        StickerFilter.frost(foot, W, H);
        check("a black block at its foot", alpha(foot, 1, 88) < 20 && alpha(foot, 118, 80) < 20 && alpha(foot, 60, 89) < 20);
        check("it reaches into the picture", alpha(foot, 60, 45) == 255 && alpha(foot, 60, 68) > 240);
        // Black that belongs to a picture stays to its very end: a logo, a cat that sits there, shoes.
        int[] name = picture((x, y) -> x % 40 < 25 ? 0xFF000000 : 0);
        StickerFilter.frost(name, W, H);
        check("a black logo fades at its ends", alpha(name, 0, 0) == 255 && alpha(name, 10, 89) == 255 && alpha(name, 84, 45) == 255);
        int[] cat = picture((x, y) -> disc(x, y) || y > 45 ? (x == 50 || x == 70) && y == 30 ? 0xFFFFFFFF : 0xFF000000 : 0);
        StickerFilter.frost(cat, W, H);
        check("a black cat loses its feet", alpha(cat, 1, 88) == 255 && alpha(cat, 60, 89) == 255);
        int[] man = picture((x, y) -> y > 80 ? 0xFF000000 : x > 20 && x < 100 ? 0xFFB04030 + x : 0);
        StickerFilter.frost(man, W, H);
        check("somebody loses their shoes", alpha(man, 5, 88) == 255 && alpha(man, 60, 89) == 255);
        // Red is not black, not even next to white.
        int[] mug = picture((x, y) -> disc(x, y) ? 0xFFFAE6BE : x > 10 && x < 110 && y > 5 ? 0xFFBE3C28 : 0);
        StickerFilter.frost(mug, W, H);
        check("a red mug turns black", (mug[80 * W + 20] & 255) > 40 && (mug[80 * W + 20] & 255) < 110);
        // Light ones end where they end.
        int[] bust = picture((x, y) -> x > 30 && x < 90 && y > 10 ? 0xFFC0B0A0 + x : 0);
        StickerFilter.frost(bust, W, H);
        check("a light one is cut off as it was", alpha(bust, 60, 89) == 255);

        // The same on white, as a logo: the white around it goes, the white in it stays.
        int[] logo = picture((x, y) -> !disc(x, y) ? 0xFFFFFFFF : Math.hypot(x - 60, y - 45) < 12 ? 0xFFFFFFFF : 0xFFC01020);
        StickerFilter.frost(logo, W, H);
        check("the background is there", alpha(logo, 1, 1) == 0 && alpha(logo, W - 2, H - 2) == 0);
        check("a hole in it", alpha(logo, 60, 45) == 255 && alpha(logo, 40, 45) == 255 && light(logo, 60, 45) > light(logo, 40, 45) + 100);
        check("bounds", Arrays.equals(StickerFilter.bounds(logo, W, H), new int[]{26, 11, 95, 80}));

        // A photo to all its edges only loses the corners.
        int[] photo = picture((x, y) -> 0xFF000000 | x * 2 << 16 | y * 2 << 8 | (x * 7 + y * 13) % 200);
        StickerFilter.frost(photo, W, H);
        check("a photo has corners", alpha(photo, 0, 0) == 0 && alpha(photo, W - 1, H - 1) == 0 && alpha(photo, 60, 45) > 40);

        // One tone only, one point only, and nothing.
        int[] plain = picture((x, y) -> disc(x, y) ? 0xFF000000 : 0);
        StickerFilter.frost(plain, W, H);
        check("black is not lost", alpha(plain, 60, 45) > 100 && light(plain, 60, 45) > 120);
        int[] point = {0xFF336699};
        StickerFilter.frost(point, 1, 1);
        int[] none = new int[W * H];
        StickerFilter.frost(none, W, H);
        check("something out of nothing", StickerFilter.bounds(none, W, H) == null);
        int[] white = picture((x, y) -> 0xFFFFFFFF);
        StickerFilter.frost(white, W, H);
        check("a white page is gone", StickerFilter.bounds(white, W, H) != null);
    }

    static void places() {
        Sticker one = Sticker.of("a1.png", 0);
        check("on the ground", one.y == 1f && one.level(true) == 1f && one.level(false) == 1f);
        one.moveTo(0.2f, 0.474f);
        check("on the upper shelf", one.y == Sticker.UPPER && one.level(true) == Sticker.UPPER && one.level(false) == Sticker.ONLY);
        one.moveTo(0.2f, 0.73f);
        check("on the lower one", one.y == Sticker.LOWER && one.level(false) == Sticker.ONLY);
        one.moveTo(9f, 9f);
        check("not away", one.x == Sticker.WIDEST && one.y == Sticker.NEAREST && one.level(false) == 1f);
        float last = -1;
        for (int i = 0; i <= 100; i++) {
            one.y = i / 100f;
            check("in order", one.level(false) >= last && one.level(false) <= 1f);
            last = one.level(false);
        }
        one.resize(1000f);
        check("not too big", one.size == Sticker.HIGHEST);
        one.resize(0f);
        check("not too small", one.size == Sticker.LOWEST);
        one.turnTo(359f);
        check("upright", one.turn == 0f);
        one.turnTo(270f);
        check("the short way round", one.turn == -90f);
        one.mirrored = true;
        List<Sticker> all = new ArrayList<>(Arrays.asList(one, Sticker.of("b2.png", 1)));
        String text = Sticker.write(all);
        check("read back", Sticker.write(Sticker.read(text)).equals(text) && Sticker.read(text).get(0).mirrored);
        for (String broken : new String[]{null, "", ";", "a.png", "../a.png,0,0,20,0,0", "a.png,x,0,20,0,0", "a.png,1,1,20,0"})
            check("took " + broken, Sticker.read(broken).isEmpty());
        Sticker odd = Sticker.read("a.png,NaN,NaN,NaN,NaN,0").get(0);
        check("not a number", odd.x == -Sticker.WIDEST && odd.size == Sticker.LOWEST && odd.turn == 0f);
    }

    static boolean near(float[] is, float... wanted) {
        for (int i = 0; i < 4; i++) if (Math.abs(is[i] - wanted[i]) > 0.001f) return false;
        return is.length == 4;
    }

    static void cropping() {
        Sticker one = Sticker.of("a1.png", 0);
        check("nothing cropped", one.crop == null && Sticker.write(Arrays.asList(one)).split(",").length == 6);
        one.cropTo(0.1f, 0.2f, 0.7f, 0.9f);
        check("cropped", near(one.crop, 0.1f, 0.2f, 0.7f, 0.9f));
        List<Sticker> all = Arrays.asList(one, Sticker.of("b2.png", 1));
        List<Sticker> read = Sticker.read(Sticker.write(all));
        check("written down", read.size() == 2 && near(read.get(0).crop, 0.1f, 0.2f, 0.7f, 0.9f) && read.get(1).crop == null);
        one.cropTo(0.99f, -4f, 0.2f, Float.NaN);
        check("too little: " + Arrays.toString(one.crop), near(one.crop, 1f - Sticker.NARROWEST, 0f, 1f, Sticker.NARROWEST));
        one.cropTo(0f, 0f, 1f, 1f);
        check("all of it again", one.crop == null);
        check("took a part of it", Sticker.read("a.png,0,1,20,0,0,0.1,0.2").isEmpty());

        float[] sides = {0.2f, 0.2f, 0.8f, 0.8f};
        check("a corner", Frames.grabbed(sides, 0.18f, 0.22f, 0.08f, 0.08f) == 3 && Frames.grabbed(sides, 0.83f, 0.78f, 0.08f, 0.08f) == 12);
        check("one side", Frames.grabbed(sides, 0.2f, 0.5f, 0.08f, 0.08f) == 1 && Frames.grabbed(sides, 0.5f, 0.84f, 0.08f, 0.08f) == 8);
        check("the middle", Frames.grabbed(sides, 0.5f, 0.5f, 0.08f, 0.08f) == 15);
        check("nothing", Frames.grabbed(sides, 0.05f, 0.5f, 0.08f, 0.08f) == 0);
        check("a tiny one can be moved", Frames.grabbed(new float[]{0.4f, 0.4f, 0.46f, 0.46f}, 0.43f, 0.43f, 0.08f, 0.08f) == 15);
        Frames.move(sides, 1, -0.5f, 0.3f);
        check("not out of the picture", near(sides, 0f, 0.2f, 0.8f, 0.8f));
        Frames.move(sides, 3, 0.95f, 0.95f);
        check("not over the other side", near(sides, 0.8f - Sticker.NARROWEST, 0.8f - Sticker.NARROWEST, 0.8f, 0.8f));
        Frames.move(sides, 15, 0.9f, -0.1f);
        check("all of it moves", near(sides, 1f - Sticker.NARROWEST, 0.7f - Sticker.NARROWEST, 1f, 0.7f));
    }

    /** Nothing at the edge, all of it in the middle, and what is thin does not go missing. */
    static void soften(int[] is, int w, int h, float soft) {
        float[] stays = StickerFilter.edges(is, w, h, soft);
        for (int i = 0; i < is.length; i++) {
            check("beyond all of it: " + stays[i], stays[i] >= 0f && stays[i] <= 1.001f);
            is[i] = is[i] & 0xFFFFFF | Math.round((is[i] >>> 24) * Math.min(1f, stays[i])) << 24;
        }
    }
    /** Light catches on a sharp edge, and not on one that was made soft. */
    static void sharp() {
        int w = 200, h = 160;
        for (int soft : new int[]{0, 24}) {
            int[] is = new int[w * h];
            for (int i = 0; i < is.length; i++) {
                // To all sides of the frame but the right one.
                float in = 150.5f - i % w;
                is[i] = Math.round(255f * Math.max(0f, Math.min(1f, soft == 0 ? in : in / soft))) << 24 | 0x808080;
            }
            float[] sharp = StickerFilter.sharp(is, w, h);
            float at = sharp[40 * (w / 2) + (150 - soft / 2) / 2 - 1], middle = sharp[40 * (w / 2) + 40], frame = sharp[40 * (w / 2)];
            check("an edge " + soft + " wide: " + at, soft == 0 ? at > 0.9f : at < 0.05f);
            check("in the middle: " + middle, middle < 0.05f);
            check("at the frame: " + frame, frame > 0.4f);
        }
    }

    /** No line is left of the background a picture was cut out of, by us or before, and what is thin keeps its tone. */
    static void clean() {
        int w = 240, h = 200;
        for (boolean ours : new boolean[]{true, false}) for (int ground : new int[]{255, 0}) {
            int ink = ground == 255 ? 90 : 160;
            int[] is = new int[w * h];
            for (int i = 0; i < is.length; i++) {
                float x = i % w - 90f, y = i / w - 100f, in = Math.max(70.5f - (float) Math.hypot(x, y), Math.min(3.5f - Math.abs(y), Math.min(x, 110f - x)));
                float part = Math.max(0f, Math.min(1f, in / 2f));
                int inside = ink + (Math.hypot(x, y) < 30 ? 60 : 0), tone = Math.round(ground + (inside - ground) * part);
                is[i] = (ours ? 0xFF : Math.round(255f * Math.min(1f, part * 1.6f))) << 24 | tone * 0x010101;
            }
            StickerFilter.frost(is, w, h);
            int body = is[100 * w + 90 - 55] & 255, most = 0, least = 255, seen = 0;
            for (int i = 0; i < is.length; i++) {
                float far = (float) Math.hypot(i % w - 90f, i / w - 100f);
                if (is[i] >>> 24 < 40 || far < 62 || Math.abs(i / w - 100) < 14 && i % w > 90) continue;
                most = Math.max(most, is[i] & 255);
                least = Math.min(least, is[i] & 255);
                seen++;
            }
            check("nothing at the edge", seen > 1000);
            check("a line around it, on " + ground + (ours ? "" : " before") + ": " + least + " to " + most + ", it is " + body, most < body + 26 && least > body - 26);
            check("the thin part is gone", is[100 * w + 180] >>> 24 > 200);
        }
    }

    /** Held like this for so long, in seconds. A tilt to the right is a right side that is lower. */
    static long hold(Sway sway, long now, float tilt, float pushX, float seconds) {
        double turn = Math.toRadians(tilt);
        for (int i = 0; i < seconds * 50; i++) {
            sway.felt((float) (-9.81 * Math.sin(turn)) + pushX, (float) (9.81 * Math.cos(turn)), 0f, 0.02f);
            sway.go(now += 20);
        }
        return now;
    }

    static float hangs(float tilt, float strength) {
        Sway sway = new Sway();
        sway.strength = strength;
        hold(sway, 1000, tilt, 0f, 30f);
        check("never comes to rest at " + tilt, sway.isCalm());
        check("liquid and lantern disagree at " + tilt, Math.abs(sway.lantern() - sway.liquid(1)) < 1.5f);
        return sway.lantern();
    }

    /** How far the lantern swings to the left and to the right after a short push of the phone to the right. */
    static float[] pushed(float strength) {
        Sway sway = new Sway();
        sway.strength = strength;
        long now = hold(sway, 1000, 0f, 0f, 1f);
        float left = 0f, right = 0f, first = 0f;
        for (int i = 0; i < 400; i++) {
            now = hold(sway, now, 0f, i < 6 ? 6f : 0f, 0.02f);
            left = Math.min(left, sway.lantern());
            right = Math.max(right, sway.lantern());
            if (first == 0f && Math.abs(sway.lantern()) > 0.5f) first = sway.lantern();
        }
        return new float[]{left, right, first};
    }

    /** The lantern and what is in the jars, while the phone is moved. */
    static void moving() {
        check("it hangs straight", Math.abs(hangs(0f, 1f)) < 0.1f);
        check("it hangs towards the lower side", hangs(20f, 1f) > 15f && hangs(-20f, 1f) < -15f && hangs(20f, 1f) <= 20f);
        check("stronger than gravity", Math.abs(hangs(20f, 2f) - hangs(20f, 1f)) < 0.5f && hangs(20f, 0.2f) < 6f);
        check("somebody on their side", Math.abs(hangs(90f, 1f)) < 0.5f && Math.abs(hangs(-88f, 1f)) < 0.5f);
        Sway flat = new Sway();
        long now = 1000;
        for (int i = 0; i < 500; i++) {
            flat.felt(0f, 0f, 9.81f, 0.02f);
            flat.go(now += 20);
        }
        check("on a table", Math.abs(flat.lantern()) < 0.1f && flat.isCalm());

        float[] soft = pushed(0.3f), as = pushed(1f), hard = pushed(2f);
        check("it stays behind the phone: " + as[2], as[2] < 0f);
        check("it swings back", as[1] > 3f && as[0] < -3f);
        check("strength", soft[1] < as[1] * 0.5f && hard[1] > as[1] * 1.5f);

        // Turned like a page and like a wheel, without being tilted.
        for (int side = 0; side < 2; side++) {
            Sway turned = new Sway();
            now = hold(turned, 1000, 0f, 0f, 1f);
            turned.turned(0f, side == 0 ? 3f : 0f, side == 1 ? 3f : 0f);
            hold(turned, now, 0f, 0f, 0.5f);
            check("turning does nothing", side == 0 ? turned.lantern() > 4f : turned.lantern() < -4f);
            turned.still();
            hold(turned, now + 60_000, 0f, 0f, 30f);
            check("it goes on without anybody listening", turned.isCalm() && Math.abs(turned.lantern()) < 0.1f);
        }

        // Shaken as hard as anybody can, with gaps, it stays in the cellar.
        Sway wild = new Sway();
        wild.strength = 2f;
        Random chance = new Random(5);
        now = 1000;
        for (int i = 0; i < 4000; i++) {
            wild.felt(chance.nextFloat() * 80f - 40f, chance.nextFloat() * 80f - 40f, chance.nextFloat() * 80f - 40f, 0.02f);
            wild.turned(chance.nextFloat() * 30f - 15f, chance.nextFloat() * 30f - 15f, chance.nextFloat() * 30f - 15f);
            wild.go(now += i % 50 == 0 ? 5000 : 5 + chance.nextInt(30));
            for (int kind = 0; kind < 5; kind++) {
                check("out of the cellar", Math.abs(wild.lantern()) <= 42f && Math.abs(wild.liquid(kind)) <= 40f && Math.abs(wild.wave(kind)) <= 1f);
            }
        }
        wild.turned(0f, 0f, 0f);
        hold(wild, now, 0f, 0f, 40f);
        check("it never ends", wild.isCalm());

        // A hand that holds it is never quite still, and that is no reason to draw every frame.
        Sway hand = new Sway();
        now = hold(hand, 1000, 8f, 0f, 20f);
        int calm = 0;
        for (int i = 0; i < 500; i++) {
            now = hold(hand, now, 8f, (chance.nextFloat() - 0.5f) * 0.08f, 0.02f);
            if (hand.isCalm()) calm++;
        }
        check("a hand keeps it awake: " + calm, calm > 400);
        hand.drawn();
        check("moved by nothing", !hand.hasMoved());
        hand.nudge();
        hand.go(now + 40);
        check("a nudge", hand.hasMoved() && !hand.isCalm());
    }

    /** However a jar is turned, as much of it is under the surface as is full. */
    static void level() {
        for (float[] jar : new float[][]{{14f, 21f}, {17f, 16f}, {11f, 27f}}) for (float full : new float[]{0.1f, 0.3f, 0.55f, 0.9f}) {
            check("upright", Math.abs(Levels.level(jar[0], jar[1], full, 0f) - (jar[1] / 2f - jar[1] * full)) < 0.001f);
            for (int angle = -180; angle <= 180; angle += 15) {
                float level = Levels.level(jar[0], jar[1], full, angle);
                double turn = Math.toRadians(angle);
                int under = 0, all = 200 * 200;
                for (int i = 0; i < all; i++) {
                    double x = (i % 200 + 0.5) / 200 * jar[0] - jar[0] / 2, y = (i / 200 + 0.5) / 200 * jar[1] - jar[1] / 2;
                    if (x * Math.sin(turn) + y * Math.cos(turn) > level) under++;
                }
                float is = under / (float) all;
                check("some is spilled at " + angle + ": " + is + " of " + full, Math.abs(is - full) < 0.012f);
            }
        }
    }

    static void edges() {
        Paint shape = (x, y) -> disc(x, y) || y >= 44 && y <= 47 ? 0xFF808080 : 0;
        float before = 0;
        for (float soft : new float[]{0.1f, 0.5f, 1f}) {
            int[] is = picture(shape);
            soften(is, W, H, soft);
            int gone = 0;
            for (int pixel : is) { check("another tone", pixel >>> 24 == 0 || (pixel & 0xFFFFFF) == 0x808080); gone += 255 - (pixel >>> 24); }
            check("softer is less: " + gone, gone > before);
            before = gone;
            check("a hole in the middle " + soft + ": " + alpha(is, 60, 40), alpha(is, 60, 40) > 240);
            check("a hard edge " + soft + ": " + alpha(is, 60, 11), (soft < 0.5f || alpha(is, 60, 11) < 110) && alpha(is, 60, 9) == 0);
            check("something thin is gone " + soft + ": " + alpha(is, 8, 45), alpha(is, 8, 45) > 60);
            int last = 0;
            for (int y = 9; y < 40; y++) { check("not one way", alpha(is, 60, y) >= last - 3); last = alpha(is, 60, y); }
        }
        int[] all = picture((x, y) -> 0xFF101010), one = {0xFF336699}, none = new int[W * H];
        soften(all, W, H, 1f);
        check("the frame is an edge too", alpha(all, 0, 0) < 60 && alpha(all, 60, 0) < 60 && alpha(all, 119, 45) < 60 && alpha(all, 60, 45) == 255);
        soften(one, 1, 1, 1f);
        soften(none, W, H, 1f);
    }

    static String names(List<Item> all) {
        StringBuilder out = new StringBuilder();
        for (Item one : all) out.append(out.length() == 0 ? "" : " ").append(one instanceof Sticker ? ((Sticker) one).file.replace(".png", "") : ((Thing) one).kind + "#" + ((Thing) one).id);
        return out.toString();
    }
    static void is(String what, String wanted) { check(what + ": " + names(Cellar.order()), names(Cellar.order()).equals(wanted)); }
    /** As if the app had been started anew. */
    static void again() throws Exception {
        for (String field : new String[]{"sThings", "sDraft"}) { java.lang.reflect.Field f = Cellar.class.getDeclaredField(field); f.setAccessible(true); f.set(null, null); }
        java.lang.reflect.Field f = Cellar.class.getDeclaredField("sRead"); f.setAccessible(true); f.set(null, false);
        Stickers.ALL.clear();
        Stickers.ALL.addAll(Sticker.read(Config.getString("cellar_stickers", "")));
    }
    static Thing jar(int id, int kind, float x) { Thing one = Thing.of(id, kind); one.x = x; one.layer = -1; return one; }

    static void layers() throws Exception {
        // From before there were layers: in front of all jars and barrels, in the order they had.
        Config.putString("cellar_stickers", "a.png,0.1000,1.0000,44.00,0.0,0;b.png,0.2000,1.0000,44.00,0.0,1,0.1000,0.1000,0.9000,0.9000");
        again();
        is("at first", "3#2 3#1 4#3 a b");
        Sticker a = Stickers.ALL.get(0), b = Stickers.ALL.get(1);
        check("read with a crop", b.mirrored && near(b.crop, 0.1f, 0.1f, 0.9f, 0.9f) && b.in == 0);
        check("nothing beside it", Cellar.next(a, true, one -> false) == null && Cellar.next(b, true, one -> true) == null);
        check("the next", Cellar.next(a, true, one -> true) == b && Cellar.next(a, false, one -> !(one instanceof Thing) || ((Thing) one).isBarrel()) instanceof Thing);
        Cellar.put(b, Cellar.next(b, false, one -> ((Object) one) instanceof Thing && ((Thing) one).isBarrel()), false);
        is("behind the first barrel", "3#2 b 3#1 4#3 a");
        Cellar.save();
        check("made it the user's", !Cellar.isOwn() && !Cellar.isLoose());
        again();
        is("after a start", "3#2 b 3#1 4#3 a");
        a = Stickers.ALL.get(0);
        b = Stickers.ALL.get(1);
        // A slider for its edge was here for a day.
        check("with what it does not know", Sticker.read("a.png,0.1,1,44,0,0,soft=0.25,in=2,layer=7").get(0).in == 2);

        check("a lantern at first", Cellar.isLit());
        Cellar.light(false);
        again();
        check("taken away", !Cellar.isLit());
        Cellar.light(true);
        check("back again", Cellar.isLit());

        a = Stickers.ALL.get(0);
        b = Stickers.ALL.get(1);

        // Smaller in a barrel, and as big as before outside of it, unless it was resized in there.
        a.resize(30f);
        a.before = 60f;
        a.turnTo(4f);
        check("forgot how big it was", a.before == 60f && a.size == 30f);
        a.resize(28f);
        check("still thinks it was made to fit", a.before == 0f);
        a.resize(44f);

        // The page with jars and barrels: nothing is kept until one is changed.
        List<Thing> drawn = new ArrayList<>(Arrays.asList(jar(2, 3, -0.2f), jar(1, 3, -0.7f), jar(3, 0, 0f), jar(4, 2, 0.3f)));
        drawn.get(0).layer = 0; drawn.get(1).layer = 2; drawn.get(2).layer = drawn.get(3).layer = 3;
        Cellar.loosen(drawn);
        is("each by itself", "3#2 b 3#1 0#3 2#4 a");
        check("kept too early", Cellar.isLoose() && !Cellar.isOwn() && Cellar.same(jar(4, 2, 0f)) == drawn.get(3));
        Cellar.forget();
        is("the page is left", "3#2 b 3#1 4#3 a");
        Cellar.loosen(drawn);
        Thing made = Cellar.add(Thing.BARREL), bottle = Cellar.add(Thing.BOTTLE);
        check("new numbers", made.id == 5 && bottle.id == 6 && made.isBarrel() && Cellar.barrels().size() == 3);
        made.moveTo(0.5f, 1f);
        a.in = bottle.in = 5;
        a.moveIn(0.5f, 9f);
        bottle.moveIn(-3f, 0.3f);
        bottle.turnTo(-12f);
        check("in the barrel", a.x == 0.5f && a.y == Item.DEEP && bottle.x == -Item.SIDE);
        Cellar.changed();
        again();
        check("the user's own", Cellar.isOwn() && Cellar.things().size() == 6);
        is("with all of it", "3#2 b 3#1 0#3 2#4 a 3#5 2#6");
        a = Stickers.ALL.get(0);
        bottle = (Thing) Cellar.same(bottle);
        made = (Thing) Cellar.same(made);
        check("still in it", a.in == 5 && a.x == 0.5f && a.y == Item.DEEP && bottle.in == 5 && bottle.turn == -12f && bottle.y == 0.3f);
        check("only what is in there as well", Cellar.next(a, true, one -> true) == bottle && Cellar.next(bottle, true, one -> true) == null
                && Cellar.next(made, false, one -> true) != a);
        Cellar.put(a, bottle, true);
        is("in front of the bottle", "3#2 b 3#1 0#3 2#4 3#5 2#6 a");
        Cellar.put(a, a, true);
        is("before itself", "3#2 b 3#1 0#3 2#4 3#5 2#6 a");
        Cellar.remove(made);
        check("what was in it is gone", a.in == 0 && a.y == 1f && Math.abs(a.x - 0.55f) < 0.001f && bottle.in == 0 && bottle.y == 1f);
        while (Cellar.add(Thing.JAR) != null) { }
        check("room without end", Cellar.things().size() == Cellar.MOST);

        // Back to how it came: what was behind the jars or a barrel still is.
        b.in = 1;
        Cellar.reset();
        check("reset", !Cellar.isOwn() && !Cellar.isLoose() && b.in == 1);
        is("as it came", "3#2 b 3#1 4#3 a");
        again();
        is("and after a start", "3#2 b 3#1 4#3 a");
        // All taken away is not the same as never changed.
        Cellar.loosen(new ArrayList<>(Arrays.asList(jar(3, 0, 0f))));
        Cellar.remove(Cellar.things().get(0));
        Cellar.changed();
        again();
        check("the empty cellar is full again", Cellar.isOwn() && Cellar.things().isEmpty());
        for (String broken : new String[]{null, "", "own", "own;", "1,0,0,1", "0,0,0,1,21,0.6,0.3,0,0,1", "5,4,0,1,21,0.6,0.3,0,0,1", "x,0,0,1,21,0.6,0.3,0,0,1"})
            check("took " + broken, Thing.read(broken).isEmpty());
        Thing odd = Thing.read("7,3,NaN,NaN,NaN,NaN,NaN,NaN,4,1").get(0);
        check("a barrel in a barrel", odd.in == 0 && odd.x == -Item.WIDEST && odd.size == Thing.LOWEST);
    }

    public static void main(String[] args) throws Exception {
        // Commas for points, as in much of Europe.
        Locale.setDefault(Locale.GERMANY);
        filter();
        places();
        cropping();
        edges();
        sharp();
        clean();
        layers();
        moving();
        level();
        tutorial();
    }

    /** The chat of the tutorial: down into the jar, a message, and up again, without a jump anywhere. */
    static void tutorial() {
        check("it begins and ends with nothing", Chat.seen(0) == 0f && Chat.seen(Chat.ROUND - 1) < 0.01f && Chat.seen(-400) == 0f);
        check("it stands over the cellar first", Chat.seen(Chat.DOWN) == 1f && Chat.depth(Chat.DOWN) == 0f);
        check("then it is in the jar", Chat.seen(Chat.MESSAGE) < 0.001f && Chat.depth(Chat.MESSAGE) == 1f && Chat.isIn(Chat.MESSAGE));
        check("and is back up at the end", Chat.seen(Chat.LEAVES) == 1f && Chat.depth(Chat.LEAVES) == 0f && !Chat.isIn(Chat.LEAVES));
        for (long time = 1; time < Chat.ROUND; time++) {
            check("no jump at " + time, Math.abs(Chat.depth(time) - Chat.depth(time - 1)) < 0.01f && Math.abs(Chat.seen(time) - Chat.seen(time - 1)) < 0.02f);
            check("the jar is only there for a chat that is hardly to be seen", !Chat.isIn(time) || Chat.depth(time) > 0.6f);
            check("no light out of nowhere", Math.abs(Chat.flash(time) - Chat.flash(time - 1)) < 0.05f && Chat.flash(time) >= 0f);
            if (Chat.flash(time) > 0f) check("only while the jar is there or about to", time > Chat.DOWN + Chat.TAKES / 2 && time < Chat.UP + 400);
        }
    }
}
'''

STUBS = {
    "Config": "import java.util.*; class Config { static final Map<String, String> ALL = new HashMap<>();"
              " static String getString(String k, String d) { return ALL.getOrDefault(k, d); } static void putString(String k, String v) { ALL.put(k, v); } }",
    "Stickers": "import java.util.*; class Stickers { static final List<Sticker> ALL = new ArrayList<>(); static List<Sticker> all() { return ALL; }"
                " static void write() { Config.putString(\"cellar_stickers\", Sticker.write(ALL)); } }",
    "CellarScene": "class CellarScene { static void redraw() {} }",
    "MessagesPage": "class MessagesPage { static void updateSoon() {} }",
}


class StickerTests(unittest.TestCase):
    def test_filter_and_places(self):
        java_home = os.environ.get("JAVA_HOME")
        tool = lambda name: str(Path(java_home, "bin", name)) if java_home else shutil.which(name)
        with tempfile.TemporaryDirectory() as folder:
            folder = Path(folder)
            (folder / "Harness.java").write_text(HARNESS, encoding="utf-8")
            for name, text in STUBS.items():
                (folder / f"{name}.java").write_text("package com.frostagram.extension; " + text, encoding="utf-8")
            for name in ("StickerFilter.java", "Item.java", "Sticker.java", "Thing.java", "Cellar.java", "Sway.java"):
                (folder / name).write_text((SRC / name).read_text(encoding="utf-8"), encoding="utf-8")
            # Where a frame is touched and how it moves, without the page around it.
            crop = (SRC / "StickerCrop.java").read_text(encoding="utf-8")
            frames = [re.search(pattern, crop, re.S).group(0) for pattern in (
                r"private static final int LEFT = [^;]+;",
                r"static int grabbed\(.*?\n    \}",
                r"static void move\(.*?\n    \}")]
            (folder / "Frames.java").write_text(
                "package com.frostagram.extension; class Frames {\n" + "\n".join(frames) + "\n}", encoding="utf-8")
            liquid = (SRC / "Liquid.java").read_text(encoding="utf-8")
            (folder / "Levels.java").write_text("package com.frostagram.extension; class Levels {\n"
                + re.search(r"static float level\(.*?\n    \}", liquid, re.S).group(0) + "\n}", encoding="utf-8")
            stage = (SRC / "TutorialStage.java").read_text(encoding="utf-8")
            ease = re.search(r"static float ease\(.*?\n    \}", (SRC / "CellarFade.java").read_text(encoding="utf-8"), re.S).group(0)
            (folder / "Chat.java").write_text("package com.frostagram.extension; class Chat { static class CellarFade { " + ease + " }\n"
                + re.search(r"static final long WAITS = [^;]+;", stage).group(0) + "\n"
                + stage[stage.index("static float eased("):stage.index("// --- A frame")] + "\n}", encoding="utf-8")
            subprocess.run([tool("javac"), "-encoding", "UTF-8", "-d", str(folder), *map(str, folder.glob("*.java"))], check=True)
            subprocess.run([tool("java"), "-cp", str(folder), "com.frostagram.extension.Harness"], check=True)


if __name__ == "__main__":
    unittest.main()
