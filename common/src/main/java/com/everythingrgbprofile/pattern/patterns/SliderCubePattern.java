package com.everythingrgbprofile.pattern.patterns;

import com.everythingrgbprofile.color.RGBColor;
import com.everythingrgbprofile.keymap.KeyGrid;
import com.everythingrgbprofile.pattern.LayerPixel;
import com.everythingrgbprofile.pattern.LightBudget;
import com.everythingrgbprofile.pattern.Pattern;
import com.everythingrgbprofile.pattern.PatternContext;

import java.util.HashMap;
import java.util.Map;

/**
 * A block of stone with a burning rune in it, seen from above: dead still, then
 * grinding across its room in a straight line and slamming into the far side.
 *
 * <p>Built for the Aether's Slider. It has no face and no limbs worth drawing.
 * What it has is a way of moving that nothing else in the game shares, and that
 * motion is the thing that belongs on the keys.
 *
 * <h2>The board is the room</h2>
 * The keyboard is a map of the boss room with north at the top: the cube sits
 * where the real one is, and the board's edges are the room's walls. North-up
 * rather than turned to face wherever you are looking, because the real
 * Slider only ever moves along the world's axes. On a map fixed to the world
 * every slide is a straight line along a row or a column; on one that turns
 * with the camera, every glance you take mid-fight would swing the cube
 * diagonally across the board, which is the one way the Slider never moves.
 *
 * <p>You are not on the map. An earlier version marked you with a gold dot, and
 * all it did was pull the eye off the thing about to flatten you.
 *
 * <h2>Big enough to survive the board</h2>
 * That version's cube was also three keys square, and it fell apart: a row
 * short whenever it sat between two of them, and down to a single lit key where
 * a full-size board has a hole beside Enter. {@link #HALF_HEIGHT} is picked so
 * that it always covers four rows wherever it stands, and the width so that it
 * always overhangs that hole. The room is stretched to fit the board, so the
 * cube is wider than it is tall for the same reason.
 *
 * <h2>What it shows</h2>
 * <ul>
 *   <li><b>Sliding</b>: the leading face burns, the path ahead of it is faintly
 *       lit, and the floor behind stays scorched for a moment. The faster it
 *       goes, the longer the scorch, because it covers more floor before the
 *       floor cools.</li>
 *   <li><b>Slamming</b>: a square shockwave, and the wall it hit lights up.</li>
 *   <li><b>Damage</b>: cracks open round the stone and glow with the rune.</li>
 *   <li><b>Critical</b>: rune, cracks and room all turn red.</li>
 *   <li><b>Death</b>: the rune bursts and the block breaks into chunks.</li>
 * </ul>
 */
public final class SliderCubePattern implements Pattern {

    // Everything below is in key widths unless it says otherwise. Rows sit at
    // 0, 1.5, 2.5, 3.5, 4.5 and 5.5.

    private static final double FULL_WIDTH_KEYS = 21.5;
    private static final double FULL_HEIGHT_KEYS = 5.5;
    private static final double MIN_WIDTH_SCALE = 0.7;

    private static final double HALF_WIDTH = 2.75;
    private static final double HALF_HEIGHT = 1.75;
    /** How much larger it draws at the top of its room, as it would look from above. */
    private static final double LIFT_GROWTH = 0.3;

    /** The rune: two rows of it, whatever the cube is standing on. */
    private static final double RUNE_HALF_WIDTH = 1.35;
    private static final double RUNE_HALF_HEIGHT = 0.9;

    /**
     * Stone brightness in the middle, and what the raised border adds. Past 1
     * in total on purpose: the stone colour is a mid grey, and
     * {@code LightBudget} raises brightness without shifting the hue, so this
     * is what lifts the border to a pale cool rim.
     */
    private static final double STONE_LEVEL = 0.6;
    private static final double BORDER_LIFT = 0.65;
    private static final double BORDER_KEYS = 1.0;
    /** Lit from the top left and shaded to the bottom right, which is what makes it a block and not a patch. */
    private static final double BEVEL = 0.28;
    /** The dark gap round the cube that outlines it, and how far the floor takes to come back. */
    private static final double MOAT_KEYS = 0.3;
    private static final double MOAT_FADE_KEYS = 1.0;

    /** Where cracks open, as fractions of the cube's half-size, in the order they appear. */
    private static final double[][] CRACKS = {
            {0.75, -0.8}, {-0.8, 0.45}, {0.15, 0.95}, {-0.45, -0.9}, {0.95, 0.35}, {-0.95, -0.35}, {0.6, 0.9}};
    private static final double CRACK_RADIUS = 0.55;

    /** Chunks it breaks into: which way each flies, in keys over the whole burst. */
    private static final double[][] CHUNKS = {
            {-7.5, -1.6}, {6.8, -2.2}, {-4.5, 2.4}, {8.0, 1.8}, {-1.5, -3.0}, {2.0, 3.0}};

    /** Seconds for scorched floor to cool to about a third. */
    private static final double SCORCH_SECONDS = 0.5;

    private static final double IMPACT_MILLIS = 620;
    private static final double IMPACT_REACH = 10.0;
    private static final double HURT_MILLIS = 220;
    /** How far a hit knocks it, at the instant it lands. */
    private static final double SHOVE_KEYS = 0.5;
    private static final double IGNITE_MILLIS = 1000;
    private static final double ENRAGE_MILLIS = 1000;
    private static final double SHATTER_MILLIS = 1500;

    private static final long NEVER = Long.MIN_VALUE;

    // Written and read on the SDK worker thread, as everything the effect
    // passes down is.
    private double roomU, roomV, lift, ignition, motion;
    private double health = 1;
    private int headingU, headingV;
    private boolean cubeVisible = true;

    private long impactAt, hurtAt, ignitedAt, enragedAt, shatteredAt;
    private double impactStrength;
    private int impactU, impactV, hurtU, hurtV;

    /** How scorched each key is, 0 to 1. */
    private final Map<KeyGrid.LedRef, Double> scorch = new HashMap<>();
    private long lastRenderMillis;

    public SliderCubePattern() {
        reset();
    }

    /**
     * @param u        -1 at the west wall to 1 at the east
     * @param v        -1 at the north wall to 1 at the south
     * @param lift     0 on the floor to 1 high in the room
     * @param health   0 to 1
     * @param ignition 0 asleep to 1 awake
     * @param motion   0 still to 1 at full speed
     * @param headingU -1, 0 or 1: which way it is sliding east-west
     * @param headingV the same north-south; both zero for straight up or down
     */
    public void setCube(double u, double v, double lift, double health, double ignition,
                        double motion, int headingU, int headingV) {
        this.roomU = Math.max(-1, Math.min(1, u));
        this.roomV = Math.max(-1, Math.min(1, v));
        this.lift = clamp(lift);
        this.health = clamp(health);
        this.ignition = clamp(ignition);
        this.motion = clamp(motion);
        this.headingU = headingU;
        this.headingV = headingV;
    }

    /**
     * The cube stopped dead.
     *
     * @param strength 0 to 1, from how fast it was going
     * @param dirU     -1, 0 or 1: which way it was travelling east-west
     * @param dirV     -1, 0 or 1: which way it was travelling north-south;
     *                 both zero for a slide straight up or down
     */
    public void impact(double strength, int dirU, int dirV, long nowMillis) {
        impactStrength = clamp(strength);
        impactU = Integer.signum(dirU);
        impactV = Integer.signum(dirV);
        impactAt = nowMillis;
    }

    /** A hit landed. The direction is away from whoever struck it. */
    public void hurt(int dirU, int dirV, long nowMillis) {
        hurtU = Integer.signum(dirU);
        hurtV = Integer.signum(dirV);
        hurtAt = nowMillis;
    }

    /** It just woke up. */
    public void ignite(long nowMillis) {
        ignitedAt = nowMillis;
    }

    /** It just dropped to critical health. */
    public void enrage(long nowMillis) {
        enragedAt = nowMillis;
    }

    /** It died, and breaks apart where it stood. */
    public void shatter(long nowMillis) {
        cubeVisible = false;
        shatteredAt = nowMillis;
    }

    /** A living Slider again after a death, so the cube draws. */
    public void restore() {
        cubeVisible = true;
        shatteredAt = NEVER;
    }

    /** Forgets everything in flight, for a Slider seen for the first time. */
    public void reset() {
        impactAt = hurtAt = ignitedAt = enragedAt = shatteredAt = lastRenderMillis = NEVER;
        cubeVisible = true;
        scorch.clear();
    }

    @Override
    public Map<KeyGrid.LedRef, LayerPixel> render(PatternContext ctx, long now) {
        KeyGrid grid = ctx.grid();
        double widthKeys = 1.0 / Math.max(1e-4, grid.keyWidthNormalised());
        double sx = Math.max(MIN_WIDTH_SCALE, Math.min(1, widthKeys / FULL_WIDTH_KEYS));
        double seconds = now / 1000.0;

        RGBColor stone = ctx.baseColor();
        RGBColor rune = ctx.resolvedAccentColor();
        RGBColor dust = stone.lightened(0.45);

        double cooling = 1;
        if (lastRenderMillis != NEVER) {
            double dt = (now - lastRenderMillis) / 1000.0;
            // Backwards is a tool restarting its animation.
            cooling = dt < 0 ? 0 : Math.exp(-dt / SCORCH_SECONDS);
        }
        lastRenderMillis = now;

        double hx = (HALF_WIDTH + LIFT_GROWTH * lift) * sx;
        double hy = HALF_HEIGHT + LIFT_GROWTH * lift;
        double hurt = decay(hurtAt, now, HURT_MILLIS);
        // Squared so it springs back quickly rather than drifting home, which
        // is what a heavy thing being struck looks like.
        double shove = hurt * hurt * SHOVE_KEYS;
        // The walls are the board's edges, and a cube against one touches it
        // rather than hanging off it.
        double cx = widthKeys / 2 + roomU * Math.max(0, widthKeys / 2 - hx) + hurtU * shove;
        double cy = FULL_HEIGHT_KEYS / 2 + roomV * Math.max(0, FULL_HEIGHT_KEYS / 2 - hy) + hurtV * shove;

        double impact = decay(impactAt, now, IMPACT_MILLIS);
        double slam = impactStrength * impact * impact;
        // A wall only lights if it stopped against it while heading into it. A
        // Slider that stops in the middle of the room has reached the spot it
        // was aiming for, not hit anything.
        boolean wallU = impactU != 0 && Math.abs(roomU) > 0.97 && Math.signum(roomU) == impactU;
        boolean wallV = impactV != 0 && Math.abs(roomV) > 0.97 && Math.signum(roomV) == impactV;
        double ignite = decay(ignitedAt, now, IGNITE_MILLIS);
        double enrage = decay(enragedAt, now, ENRAGE_MILLIS);
        double shatter = decay(shatteredAt, now, SHATTER_MILLIS);

        // Asleep, the rune is a slow breath, so the stone reads as something
        // that might wake rather than as scenery. Critical, it races.
        double breath = 0.5 + 0.5 * Math.sin(2 * Math.PI * 0.25 * seconds);
        double beat = 0.92 + 0.08 * Math.sin(2 * Math.PI * (0.9 * seconds));
        double lit = mix(0.12 + 0.16 * breath, beat, ignition);
        double damage = (1 - health) * ignition;

        LightBudget budget = new LightBudget();
        for (KeyGrid.LedPosition key : grid.allKeys()) {
            double px = key.x() * widthKeys;
            double py = key.y() * FULL_HEIGHT_KEYS;
            double x = px - cx;
            double y = py - cy;
            double noise = hash(key.ref());
            // Distance to the cube's square edge: negative inside it.
            double edge = Math.max(Math.abs(x) - hx, Math.abs(y) - hy);
            double cube = cubeVisible ? coverage(edge) : 0;
            double open = 1 - cube;

            // --- the floor -------------------------------------------------
            // Uneven slabs, kept far below the cube, with a dark gap round it.
            double moat = cubeVisible ? clamp((edge - MOAT_KEYS) / MOAT_FADE_KEYS) : 1;
            double slab = 0.7 + 0.6 * noise;
            budget.add(key.ref(), stone.lerp(rune, 0.2 + 0.4 * ignition), (0.05 + 0.055 * ignition) * slab * moat);

            // --- where it is going, and where it has been ------------------
            double heat = scorch.getOrDefault(key.ref(), 0.0) * cooling;
            heat = Math.max(heat, cube * Math.sqrt(motion));
            scorch.put(key.ref(), heat);
            // Embers: each slab cools at its own pace.
            budget.add(key.ref(), rune, 0.85 * Math.pow(heat, 1.3) * (0.6 + 0.4 * noise) * open * ignition);
            if (cubeVisible && motion > 0.02 && (headingU != 0 || headingV != 0)) {
                double ahead = headingU != 0 ? x * headingU - hx : y * headingV - hy;
                double aside = headingU != 0 ? Math.abs(y) - hy : Math.abs(x) - hx;
                double lane = clamp(ahead + 0.5) * coverage(aside) * Math.max(0, 1 - ahead / 9.0);
                budget.add(key.ref(), rune, 0.22 * lane * motion * ignition * open);
            }

            // --- the slam --------------------------------------------------
            if (slam > 0) {
                double off = Math.abs(edge - (1 - impact) * IMPACT_REACH);
                budget.add(key.ref(), dust, 1.5 * Math.max(0, 1 - off / 1.4) * slam * open);
                double wall = 0;
                if (wallU) {
                    double from = impactU > 0 ? widthKeys - px : px;
                    wall = Math.max(0, 1 - from / 2.0);
                }
                if (wallV) {
                    double from = impactV > 0 ? FULL_HEIGHT_KEYS - py : py;
                    wall = Math.max(wall, Math.max(0, 1 - from / 1.2)
                            * Math.max(0, 1 - Math.max(0, Math.abs(x) - hx) / 7.0));
                }
                budget.add(key.ref(), dust.lerp(rune, 0.35), 1.8 * wall * slam * open);
            }

            // --- the cube --------------------------------------------------
            if (cube > 0) {
                double eye = coverage(Math.max(Math.abs(x) - RUNE_HALF_WIDTH * sx, Math.abs(y) - RUNE_HALF_HEIGHT));
                double crack = 0;
                double opened = damage * CRACKS.length;
                for (int i = 0; i < CRACKS.length && i < opened; i++) {
                    double at = coverage(Math.hypot(x - CRACKS[i][0] * hx, y - CRACKS[i][1] * hy) - CRACK_RADIUS);
                    double flicker = 0.75 + 0.25 * Math.sin(2 * Math.PI * (1.7 * seconds + i * 0.37));
                    crack = Math.max(crack, at * Math.min(1, opened - i) * flicker);
                }
                // The face it is leading with, hot from the grinding.
                double leading = 0;
                if (headingU != 0) leading = clamp(x * headingU - hx + 1.3) * motion;
                else if (headingV != 0) leading = clamp(y * headingV - hy + 1.3) * motion;

                // Rune light takes the stone's place instead of adding to it.
                // Grey is white light on an LED, and under the rune it would
                // wash the colour out.
                double glowing = Math.max(eye * lit, Math.max(crack * 0.9, leading * 0.75));
                double border = clamp((edge + BORDER_KEYS) / 0.5);
                double light = Math.max(-1, Math.min(1, -(x / hx + y / hy) / 2));
                double level = (STONE_LEVEL + BORDER_LIFT * border) * (1 + BEVEL * light) * mix(0.7, 1, ignition);
                budget.add(key.ref(), stone, cube * level * (1 - Math.min(1, glowing)) * (1 - 0.8 * eye));

                double core = Math.max(0, 1 - Math.hypot(x / (1.6 * sx), y / 1.3));
                budget.add(key.ref(), rune.lerp(RGBColor.WHITE, 0.3 * core * lit * eye),
                        cube * glowing * (1 + 0.3 * core));
                budget.add(key.ref(), dust, cube * (hurt * 0.9 + 0.5 * slam));
            }

            // --- waking, and going critical --------------------------------
            // A square of rune light thrown from the cube to the ends of the
            // board, so the change comes from it and not from nowhere.
            double wave = 0;
            if (ignite > 0) wave = ignite * Math.max(0, 1 - Math.abs(edge - (1 - ignite) * widthKeys) / 2.0);
            if (enrage > 0) {
                wave = Math.max(wave, enrage * (0.25 + Math.max(0, 1 - Math.abs(edge - (1 - enrage) * widthKeys) / 2.5)));
            }
            budget.add(key.ref(), rune, 1.1 * wave * open);

            // --- breaking apart --------------------------------------------
            if (shatter > 0) {
                double age = 1 - shatter;
                // Fast at first and then settling, as thrown stone does.
                double flown = 1 - shatter * shatter;
                double d = Math.hypot(x, y);
                double chunk = 0;
                for (int i = 0; i < CHUNKS.length; i++) {
                    double size = mix(1.0, 0.45, age) - 0.05 * i;
                    double off = Math.max(Math.abs(x - CHUNKS[i][0] * flown * sx) - size,
                            Math.abs(y - CHUNKS[i][1] * flown) - size * 0.8);
                    chunk = Math.max(chunk, coverage(off));
                }
                double burst = Math.max(0, 1 - Math.abs(d - age * 13) / 2.2);
                double flash = Math.pow(shatter, 6) * coverage(edge);
                budget.add(key.ref(), dust, chunk * Math.min(1, shatter * 2) * 0.9);
                budget.add(key.ref(), rune, 1.2 * burst * shatter * (1 - chunk));
                budget.add(key.ref(), RGBColor.WHITE, 1.2 * flash);
                if (noise < 0.3 && d < 2 + age * 9) {
                    double grit = 0.5 + 0.5 * Math.sin(2 * Math.PI * (noise * 37 + seconds * 2.5));
                    budget.add(key.ref(), stone, 0.6 * grit * shatter * (1 - chunk));
                }
            }
        }
        return budget.resolve();
    }

    /** Signed distance to an edge, in keys, turned into how much of a key is covered. */
    private static double coverage(double distance) {
        return clamp(0.5 - distance);
    }

    /** 1 at the event, falling to 0 over its length. */
    private static double decay(long at, long now, double millis) {
        return at == NEVER || now < at ? 0 : 1 - clamp((now - at) / millis);
    }

    private static double mix(double a, double b, double t) {
        return a + (b - a) * t;
    }

    private static double clamp(double v) {
        return Math.max(0, Math.min(1, v));
    }

    /** A fixed 0 to 1 per key. */
    private static double hash(KeyGrid.LedRef ref) {
        double h = Math.sin(ref.luid() * 127.1 + 11.7) * 43758.5453;
        return h - Math.floor(h);
    }
}
