package com.everythingrgbprofile.pattern.patterns;

import com.everythingrgbprofile.color.ColorPalette;
import com.everythingrgbprofile.color.RGBColor;
import com.everythingrgbprofile.keymap.KeyGrid;
import com.everythingrgbprofile.pattern.LayerPixel;
import com.everythingrgbprofile.pattern.LightBudget;
import com.everythingrgbprofile.pattern.Pattern;
import com.everythingrgbprofile.pattern.PatternContext;

import java.util.Map;

/**
 * The Bumblezone: nine biomes inside one enormous beehive.
 *
 * <p>They are all made of the same few gold blocks, so colour alone can't tell
 * them apart on a keyboard. Each gets its own shapes and its own motion:
 *
 * <ul>
 *   <li><b>Hive wall</b>: honeycomb seen straight on, its cells filling with
 *       honey and being emptied.</li>
 *   <li><b>Hive pillar</b>: a round column of comb with honey running down it
 *       and bees flying round behind.</li>
 *   <li><b>Pollinated fields</b>: low drifts of pollen, with puffs of it
 *       floating up off them.</li>
 *   <li><b>Pollinated pillar</b>: pollen pouring down a column into a heap.</li>
 *   <li><b>Sugar water floor</b>: pale water with sugar sinking through it, and
 *       a waterfall.</li>
 *   <li><b>Floral meadow</b>: flowers in grass, and one bee working its way
 *       round all of them.</li>
 *   <li><b>Crystal canyon</b>: honey crystals off the floor and the ceiling,
 *       light running up each in turn.</li>
 *   <li><b>Howling constructs</b>: spikes, floating rubble, and wind.</li>
 *   <li><b>Bumbling beepartments</b>: rows of windows, lights going on and
 *       off.</li>
 * </ul>
 *
 * <p>The base colour is what a scene is built out of and the accent is what
 * moves through it. Everything is worked out from elapsed time, so there is
 * nothing to reset when the clock restarts.
 */
public final class HivePattern implements Pattern {

    private enum Scene {
        WALL, PILLAR, POLLEN_FIELDS, POLLEN_PILLAR, SUGAR_WATER, MEADOW, CANYON, CONSTRUCTS, APARTMENTS
    }

    // Key widths and rows, taken as equal, y down from the top row. The
    // function row is at 0 and the rest at 1.5, 2.5 and so on to 5.5.
    private static final double FULL_HEIGHT_KEYS = 5.5;
    private static final double TAU = 2 * Math.PI;

    private static final double MEADOW_VISIT_SECONDS = 3.4;
    /** How much of a visit is spent sitting on the flower. */
    private static final double MEADOW_REST = 0.45;
    private static final double WATER_Y = 1.9;

    private static final RGBColor[] FLOWERS = {
            RGBColor.fromHex("#FF2E7E"), RGBColor.fromHex("#FFC400"), RGBColor.fromHex("#9A3CFF"),
            RGBColor.fromHex("#FF3A1E"), RGBColor.fromHex("#4A7CFF"), RGBColor.fromHex("#FFE6F4")};
    /** Mostly candlelight. */
    private static final RGBColor[] WINDOWS = {
            RGBColor.fromHex("#FFA020"), RGBColor.fromHex("#FFC848"), RGBColor.fromHex("#FF7A18"),
            RGBColor.fromHex("#FFB030"), RGBColor.fromHex("#FF3060"), RGBColor.fromHex("#18C8E8")};

    private final Scene scene;

    private HivePattern(Scene scene) {
        this.scene = scene;
    }

    @Override
    public Map<KeyGrid.LedRef, LayerPixel> render(PatternContext ctx, long elapsedMillis) {
        KeyGrid grid = ctx.grid();
        double width = 1.0 / Math.max(1e-4, grid.keyWidthNormalised());
        double t = elapsedMillis / 1000.0;
        RGBColor base = ctx.baseColor();
        RGBColor accent = ctx.resolvedAccentColor();
        double[][] bees = bees(width, t);

        LightBudget budget = new LightBudget();
        for (KeyGrid.LedPosition key : grid.allKeys()) {
            KeyGrid.LedRef ref = key.ref();
            double x = key.x() * width, y = key.y() * FULL_HEIGHT_KEYS;
            double open = 1;
            for (double[] bee : bees) open *= 1 - paintBee(budget, ref, x, y, bee, t, open);
            if (open <= 0.01) continue;
            switch (scene) {
                case WALL -> wall(budget, ref, x, y, t, open, base, accent);
                case PILLAR -> pillar(budget, ref, x, y, width, t, open, base, accent);
                case POLLEN_FIELDS -> pollenFields(budget, ref, x, y, width, t, open, base, accent);
                case POLLEN_PILLAR -> pollenPillar(budget, ref, x, y, width, t, open, base, accent);
                case SUGAR_WATER -> sugarWater(budget, ref, x, y, width, t, open, base, accent);
                case MEADOW -> meadow(budget, ref, x, y, width, t, open, base, accent);
                case CANYON -> canyon(budget, ref, x, y, width, t, open, base, accent);
                case CONSTRUCTS -> constructs(budget, ref, x, y, width, t, open, base, accent);
                case APARTMENTS -> apartments(budget, ref, x, y, t, open, base, accent);
            }
        }
        return budget.resolve();
    }

    // --- the scenes ------------------------------------------------------------

    private static void wall(LightBudget out, KeyGrid.LedRef ref, double x, double y, double t, double open,
                             RGBColor comb, RGBColor honey) {
        double[] cell = comb(x, y);
        int id = (int) cell[0];
        out.add(ref, comb, open * mix(0.10, 0.24, cell[1]));
        // Slowly up, a while full, and then a bee has it.
        double p = fract(t / (22 + 16 * hash(id)) + hash(id + 7));
        double full = p < 0.6 ? p / 0.6 : p < 0.94 ? 1 : 1 - (p - 0.94) / 0.06;
        // The lower of its two rows fills first.
        double level = clamp(full * 2.2 - (cell[2] < 0 ? 1.1 : 0));
        double glow = 0.56 + 0.10 * Math.sin(t * 0.8 + id);
        out.add(ref, honey, open * cell[1] * level * glow);
    }

    private static void pillar(LightBudget out, KeyGrid.LedRef ref, double x, double y, double width, double t,
                               double open, RGBColor comb, RGBColor honey) {
        double half = Math.min(6.5, width * 0.32);
        double across = (x - width / 2) / half;
        if (Math.abs(across) >= 1) {
            out.add(ref, comb, open * 0.05);
            return;
        }
        double round = Math.sqrt(1 - across * across);
        // The cells get narrower as it curves away.
        double[] cell = comb(Math.asin(across) * half + 100, y);
        out.add(ref, comb, open * round * mix(0.16, 0.5, cell[1]) * (0.85 + 0.15 * hash((int) cell[0])));
        double run = 0;
        for (int i = 0; i < 4; i++) {
            double lane = Math.sin((i + 0.5) / 4 * Math.PI - Math.PI / 2) * 0.85;
            double head = fract(t / (7 + 3 * hash(i * 3)) + hash(i * 5 + 1)) * (FULL_HEIGHT_KEYS + 6) - 1;
            double behind = head - y;
            if (behind < -0.5 || behind > 4.5) continue;
            double strand = clamp(1.05 - Math.abs(x - width / 2 - lane * half));
            run = Math.max(run, strand * (behind < 0.6 ? 1 : 0.7 * (1 - (behind - 0.6) / 3.9)));
        }
        out.add(ref, honey, open * run * mix(0.6, 1, round));
    }

    private static void pollenFields(LightBudget out, KeyGrid.LedRef ref, double x, double y, double width, double t,
                                     double open, RGBColor pollen, RGBColor puff) {
        double ground = 3.7 + 0.6 * Math.sin(x * 0.42 + 0.6) + 0.35 * Math.sin(x * 0.95 + t * 0.10);
        double under = clamp(y - ground + 0.5);
        double drift = 0.75 + 0.25 * Math.sin(x * 0.7 - t * 0.35 + y * 1.3);
        double crest = clamp(1.2 - Math.abs(y - ground - 0.3));
        out.add(ref, pollen, open * (under * (0.46 * drift + 0.24 * crest) + (1 - under) * 0.03));
        double most = 0;
        for (int i = 0; i < 13; i++) {
            double p = fract(t / (6 + 5 * hash(i * 3)) + hash(i * 7 + 2));
            double px = fract((i + hash(i)) / 13 + p * 0.16) * width + 0.7 * Math.sin(t * 0.9 + i * 2);
            double py = 4.4 - 5.2 * p;
            double fade = Math.min(1, p * 6) * (1 - p * p);
            most = Math.max(most, fade * clamp(1.35 - Math.hypot(x - px, y - py) / mix(0.75, 1.3, p)));
        }
        out.add(ref, puff, open * clamp(most) * 0.95);
    }

    private static void pollenPillar(LightBudget out, KeyGrid.LedRef ref, double x, double y, double width, double t,
                                     double open, RGBColor pollen, RGBColor grain) {
        double half = Math.min(4.6, width * 0.24);
        double off = Math.abs(x - width / 2);
        double heap = 5.9 - 2.6 * Math.exp(-off * off / (half * half * 2.6)) + 0.12 * Math.sin(t * 1.3 + x);
        double piled = clamp(y - heap + 0.5);
        double inside = clamp(half - off + 0.5);
        double round = Math.sqrt(Math.max(0, 1 - off * off / ((half + 0.5) * (half + 0.5))));
        out.add(ref, pollen, open * Math.max(piled * 0.62, Math.max(inside * round * 0.24, 0.025)));
        // It comes down in sheets, each column of keys at its own moment.
        int lane = (int) Math.floor(x);
        double fall = 0;
        for (int n = 0; n < 2; n++) {
            double p = fract(t / (2.6 + 1.6 * hash(lane * 5 + n)) + hash(lane * 11 + n * 3));
            double behind = p * p * 9 - 1 - y;
            if (behind > -0.5 && behind < 2.4) fall = Math.max(fall, 1 - Math.max(0, behind) / 2.4);
        }
        out.add(ref, grain, open * fall * inside * (1 - piled) * 0.95);
        // Dust where it lands.
        double dust = clamp(1 - Math.abs(y - heap) / 1.1) * clamp(1.3 - off / (half * 1.7));
        out.add(ref, grain, open * dust * (0.25 + 0.2 * Math.sin(t * 3.1 + x * 1.9)));
    }

    private static void sugarWater(LightBudget out, KeyGrid.LedRef ref, double x, double y, double width, double t,
                                   double open, RGBColor water, RGBColor comb) {
        double surface = WATER_Y + 0.28 * Math.sin(x * 0.6 + t * 0.9) + 0.18 * Math.sin(x * 1.1 - t * 0.6);
        double under = clamp(y - surface + 0.5);
        double fallX = width * 0.72;
        double fall = clamp(1.9 - Math.abs(x - fallX));
        out.add(ref, comb, open * (1 - under) * 0.09 * (1 - clamp(fall)));
        // The comb it floods, showing through.
        double[] cell = comb(x, y);
        double floor = under * clamp((y - 4.2) * 1.2) * cell[1];
        out.add(ref, comb, open * floor * (0.42 + 0.12 * Math.sin(t * 0.8 + x * 0.5)));
        open *= 1 - 0.9 * floor;
        double light = Math.sin(x * 0.8 + t * 0.7 + Math.sin(y + t * 0.5)) * Math.sin(y * 1.4 - t * 0.55 + x * 0.35);
        double depth = clamp((y - surface) / 3.6);
        out.add(ref, water, open * under * (mix(0.55, 0.34, depth) + 0.45 * Math.max(0, light) * (1 - 0.4 * depth)));
        out.add(ref, water, open * clamp(1 - Math.abs(y - surface)) * 0.25);
        // The waterfall, and the churn at the bottom of it.
        double streak = 0.55 + 0.45 * Math.sin(y * 2.4 - t * 9 + Math.floor(x) * 2.1);
        out.add(ref, water.lerp(RGBColor.WHITE, 0.3), open * (1 - under) * fall * streak * 0.8);
        double churn = clamp(1 - Math.hypot((x - fallX) / 3, (y - surface) / 1.2));
        out.add(ref, RGBColor.WHITE, open * churn * (0.3 + 0.2 * Math.sin(t * 7 + x * 2.7)));
        double sugar = 0;
        for (int i = 0; i < 9; i++) {
            double p = fract(t / (8 + 5 * hash(i * 3)) + hash(i * 7));
            double sx = (i + 0.2 + 0.6 * hash(i * 13)) / 9 * width + 0.5 * Math.sin(t * 0.7 + i);
            sugar = Math.max(sugar, Math.sin(Math.PI * p) * (0.6 + 0.4 * Math.sin(t * 4 + i * 2))
                    * clamp(1 - Math.hypot(x - sx, y - mix(WATER_Y, 6, p))));
        }
        out.add(ref, RGBColor.WHITE, open * under * sugar * 0.75);
    }

    private static void meadow(LightBudget out, KeyGrid.LedRef ref, double x, double y, double width, double t,
                               double open, RGBColor grass, RGBColor sky) {
        double under = clamp(y - 0.4);
        double wind = 0.5 + 0.5 * Math.sin(x * 0.45 - t * 0.9 + y * 0.3);
        double petals = 0;
        int which = 0;
        int count = flowers(width);
        for (int i = 0; i < count; i++) {
            double lean = 0.25 * Math.sin(flowerX(i, count, width) * 0.45 - t * 0.9);
            double petal = clamp((1.3 - Math.hypot(x - flowerX(i, count, width) - lean, (y - flowerY(i)) * 1.2)) * 1.8);
            if (petal > petals) {
                petals = petal;
                which = i;
            }
        }
        out.add(ref, sky, open * (1 - under) * 0.12);
        out.add(ref, grass, open * under * (1 - petals) * mix(0.2, 0.52, wind));
        double p = t / MEADOW_VISIT_SECONDS;
        boolean visited = visit((long) Math.floor(p), count) == which && fract(p) > 1 - MEADOW_REST;
        out.add(ref, FLOWERS[which % FLOWERS.length], open * petals * (visited ? 1.1 : 0.8));
    }

    private static void canyon(LightBudget out, KeyGrid.LedRef ref, double x, double y, double width, double t,
                               double open, RGBColor crystal, RGBColor glint) {
        out.add(ref, crystal, open * 0.035);
        int count = Math.max(3, (int) Math.round(width / 2.4));
        for (int i = 0; i < count; i++) {
            boolean hanging = i % 2 == 1;
            double root = (i + 0.3 + 0.4 * hash(i * 3 + 1)) / count * width;
            double tall = hanging ? 2.2 + 1.4 * hash(i * 7) : 3.6 + 1.9 * hash(i * 7);
            double up = hanging ? y + 0.5 : 6 - y;
            double along = up / tall;
            if (along > 1.1) continue;
            double lean = (hash(i * 11 + 5) - 0.5) * 0.7;
            // Straight sides and then a point, as a crystal has.
            double half = 1.7 * Math.min(1, (1.1 - along) * 2.2);
            double side = x - root - lean * up;
            double body = clamp(half - Math.abs(side) + 0.35);
            if (body <= 0) continue;
            // One face catches the light and the other doesn't.
            out.add(ref, crystal, open * body * (side < 0 ? 0.72 : 0.3) * (0.9 + 0.1 * Math.sin(t * 0.7 + i)));
            double run = fract(t / (5.5 + 4 * hash(i * 17)) + hash(i * 19)) * 3.2 - 0.4;
            out.add(ref, glint, open * body * clamp(1 - Math.abs(along - run) * 3.2) * 0.85);
            double tip = clamp(1 - Math.abs(along - 0.85) * 3) * clamp(1 - Math.abs(run - 1.1) * 4);
            out.add(ref, RGBColor.WHITE, open * body * tip * 0.8);
        }
    }

    private static void constructs(LightBudget out, KeyGrid.LedRef ref, double x, double y, double width, double t,
                                   double open, RGBColor wax, RGBColor wind) {
        double gust = 0.45 + 0.55 * Math.pow(0.5 + 0.5 * Math.sin(t * 0.42) * Math.cos(t * 0.17), 1.5);
        out.add(ref, wax, open * 0.03);
        double solid = 0;
        int kind = 0;
        int count = Math.max(3, (int) Math.round(width / 3.4));
        for (int i = 0; i < count; i++) {
            double root = (i + 0.25 + 0.5 * hash(i * 5 + 2)) / count * width;
            double tall = 1.6 + 2.2 * hash(i * 3 + 4);
            double along = (6 - y) / tall;
            double spike = along > 1 ? 0 : clamp(1.7 * (1 - along) - Math.abs(x - root) + 0.4);
            if (spike <= solid) continue;
            solid = spike;
            kind = i;
        }
        // Honey, wax and stone, which is what the spikes really are.
        RGBColor made = kind % 3 == 0 ? ColorPalette.HIVE_STONE : kind % 3 == 1 ? wax : ColorPalette.HIVE_HONEY;
        out.add(ref, made, open * solid * 0.45);
        for (int i = 0; i < 3; i++) {
            double bx = fract((i + 0.4) / 3 + t * 0.008) * (width + 6) - 3;
            double by = 1.4 + 0.9 * hash(i * 9) + 0.5 * Math.sin(t * 0.6 + i * 2);
            double slab = clamp(1.9 - Math.abs(x - bx)) * clamp(1.05 - Math.abs(y - by));
            out.add(ref, ColorPalette.HIVE_STONE, open * slab * 0.55);
            solid = Math.max(solid, slab);
        }
        // Rows of wind, all one way and none in step.
        double most = 0;
        for (int i = 0; i < 9; i++) {
            double speed = 9 + 8 * hash(i * 3);
            double run = width + 26;
            double head = fract((t * speed + hash(i * 7) * run) / run) * run - 3;
            double row = i % 6 == 0 ? 0 : i % 6 + 0.5;
            double behind = head - x;
            double length = 4 + 4 * hash(i * 13);
            if (behind < 0 || behind > length) continue;
            double bend = 0.4 * Math.sin(x * 0.5 + i);
            most = Math.max(most, clamp(1.1 - Math.abs(y - row - bend)) * (1 - behind / length));
        }
        out.add(ref, wind, open * most * gust * (1 - 0.75 * solid) * 1.15);
    }

    private static void apartments(LightBudget out, KeyGrid.LedRef ref, double x, double y, double t, double open,
                                   RGBColor wall, RGBColor lamp) {
        // Two rows to a storey, and a wall one key wide between the rooms.
        int storey = (int) Math.floor((y - 1) / 2);
        int room = (int) Math.floor(x / 4);
        double inRoom = clamp(1.9 - Math.abs(x - room * 4 - 1.5));
        int id = room * 31 + storey * 7 + 3;
        double p = fract(t / (18 + 22 * hash(id)) + hash(id + 5));
        // On quickly, and off quickly, as lights are.
        double on = Math.min(clamp(p * 90), clamp((0.62 - p) * 90));
        double candle = 0.86 + 0.09 * Math.sin(t * 5.3 + id) + 0.05 * Math.sin(t * 11.7 + id * 2);
        out.add(ref, wall, open * mix(0.17, 0.07, inRoom));
        int tint = (int) (hash(id + 9) * WINDOWS.length);
        RGBColor light = WINDOWS[Math.min(WINDOWS.length - 1, tint)].lerp(lamp, 0.1);
        // Somebody walks past the window now and then.
        double walker = fract(t / 9 + hash(id + 13)) * 14 - 2;
        double shadow = clamp(1 - Math.abs(x - room * 4 - walker));
        out.add(ref, light, open * inRoom * on * candle * 0.9 * (1 - 0.8 * shadow));
    }

    // --- bees --------------------------------------------------------------------

    /** x, y, which way it faces, and how much of it shows, for each. */
    private double[][] bees(double width, double t) {
        switch (scene) {
            case PILLAR: {
                double[][] all = new double[2][];
                double half = Math.min(6.5, width * 0.32);
                for (int i = 0; i < 2; i++) {
                    double angle = t * 0.55 + i * 2.6;
                    double x = width / 2 + (half + 2.6) * Math.cos(angle);
                    boolean behind = Math.sin(angle) < 0 && Math.abs(x - width / 2) < half + 0.5;
                    all[i] = new double[]{x, 2.2 + i * 1.6 + 0.5 * Math.sin(t * 1.4 + i), -Math.sin(angle), behind ? 0 : 1};
                }
                return all;
            }
            case MEADOW: {
                int count = flowers(width);
                double p = t / MEADOW_VISIT_SECONDS;
                long n = (long) Math.floor(p);
                int from = visit(n - 1, count), to = visit(n, count);
                double go = smooth(clamp(fract(p) / (1 - MEADOW_REST)));
                double fromX = flowerX(from, count, width), toX = flowerX(to, count, width);
                return new double[][]{{mix(fromX, toX, go),
                        mix(flowerY(from), flowerY(to), go) - 0.9 - 0.8 * Math.sin(Math.PI * go), toX - fromX, 1}};
            }
            case WALL, APARTMENTS, POLLEN_FIELDS: {
                int count = scene == Scene.POLLEN_FIELDS ? 1 : 2;
                double[][] all = new double[count][];
                for (int i = 0; i < count; i++) {
                    double way = i % 2 == 0 ? 1 : -1;
                    // Longer than the board, so there are times without one.
                    double run = width + 14;
                    double along = fract(t * (2.6 + i * 0.7) / run + 0.45 * i) * run - 4;
                    all[i] = new double[]{way > 0 ? along : width - along,
                            (scene == Scene.POLLEN_FIELDS ? 1.8 : 2.4 + i * 1.6)
                                    + 0.9 * Math.sin(t * 1.1 + i * 2) + 0.25 * Math.sin(t * 3.7), way, 1};
                }
                return all;
            }
            default:
                return new double[0][];
        }
    }

    /** Yellow, black, yellow, with wings: three keys is enough for a bee. Returns how much of the key it covers. */
    private static double paintBee(LightBudget out, KeyGrid.LedRef ref, double x, double y, double[] bee, double t,
                                   double open) {
        if (bee[3] <= 0) return 0;
        double dx = x - bee[0], dy = y - bee[1];
        if (Math.abs(dx) > 2.4 || Math.abs(dy) > 2) return 0;
        double body = clamp(1.9 - Math.abs(dx)) * clamp(1.05 - Math.abs(dy));
        double stripe = clamp(1.1 - Math.abs(dx) * 1.6);
        out.add(ref, ColorPalette.HIVE_BEE, open * body * (1 - stripe));
        double wings = clamp(1.2 - Math.abs(dx)) * clamp(1 - Math.abs(dy + 1));
        double beat = 0.5 + 0.5 * Math.sin(t * 38);
        out.add(ref, RGBColor.fromHex("#CFE4FF"), open * wings * (0.2 + 0.3 * beat));
        return clamp(body * 1.4);
    }

    private static int flowers(double width) {
        return Math.max(4, (int) Math.round(width / 1.75));
    }

    private static double flowerX(int i, int count, double width) {
        return (i + 0.25 + 0.5 * hash(i * 3 + 1)) / count * width;
    }

    /** One of three heights, so that neighbours don't touch. */
    private static double flowerY(int i) {
        return 2.3 + (i * 2 % 3) * 1.35 + 0.3 * hash(i * 7);
    }

    /** Which flower the bee is at: a few along each time, which gets round them all. */
    private static int visit(long n, int count) {
        int step = Math.max(1, (int) Math.round(count * 0.38));
        while (gcd(step, count) != 1) step++;
        return (int) Math.floorMod(n * step, (long) count);
    }

    private static int gcd(int a, int b) {
        return b == 0 ? a : gcd(b, a % b);
    }

    /**
     * The honeycomb. Cells are two rows high and four keys apart, every other
     * pair of rows shifted by half a cell.
     *
     * @return which cell, how much of the key is inside it rather than wax,
     *         and whether it is in the top (-1) or bottom (1) row of the cell
     */
    private static double[] comb(double x, double y) {
        int row = (int) Math.floor((y - 1) / 2);
        double shifted = x + (Math.floorMod(row, 2) == 0 ? 0 : 2);
        int column = (int) Math.floor(shifted / 4);
        double inside = clamp(2.0 - Math.abs(shifted - column * 4 - 2));
        return new double[]{column * 37 + row * 11 + 500, inside, y - 1 - row * 2 < 1 ? -1 : 1};
    }

    private static double smooth(double t) {
        return t * t * (3 - 2 * t);
    }

    private static double mix(double a, double b, double t) {
        return a + (b - a) * t;
    }

    private static double clamp(double v) {
        return Math.max(0, Math.min(1, v));
    }

    private static double fract(double v) {
        return v - Math.floor(v);
    }

    /** A fixed 0 to 1 for each number. */
    private static double hash(int n) {
        return fract(Math.sin(n * 12.9898 + 4.1) * 43758.5453);
    }

    // --- presets, by biome ---------------------------------------------------------

    public static HivePattern hiveWall() {
        return new HivePattern(Scene.WALL);
    }

    public static HivePattern hivePillar() {
        return new HivePattern(Scene.PILLAR);
    }

    public static HivePattern pollinatedFields() {
        return new HivePattern(Scene.POLLEN_FIELDS);
    }

    public static HivePattern pollinatedPillar() {
        return new HivePattern(Scene.POLLEN_PILLAR);
    }

    public static HivePattern sugarWaterFloor() {
        return new HivePattern(Scene.SUGAR_WATER);
    }

    public static HivePattern floralMeadow() {
        return new HivePattern(Scene.MEADOW);
    }

    public static HivePattern crystalCanyon() {
        return new HivePattern(Scene.CANYON);
    }

    public static HivePattern howlingConstructs() {
        return new HivePattern(Scene.CONSTRUCTS);
    }

    public static HivePattern bumblingBeepartments() {
        return new HivePattern(Scene.APARTMENTS);
    }
}
