package com.everythingrgbprofile.pattern.patterns;

import com.everythingrgbprofile.color.RGBColor;
import com.everythingrgbprofile.keymap.KeyGrid;
import com.everythingrgbprofile.pattern.LayerPixel;
import com.everythingrgbprofile.pattern.LightBudget;
import com.everythingrgbprofile.pattern.Pattern;
import com.everythingrgbprofile.pattern.PatternContext;

import java.util.Map;

/**
 * The Aether's Sun Spirit as a sunrise: the bottom of the board is the horizon,
 * and an enormous sun with a pair of dark eyes glowers over it, rays fanning
 * out to both ends.
 *
 * <h2>Why this is not its room</h2>
 * An earlier version drew the boss room from above with a small sun flying
 * round it, the way {@link SliderCubePattern} does. That suits the Slider,
 * whose whole fight is where it slides. Where the Sun Spirit is floating hardly
 * matters. What matters is a loop: wait for an ice crystal, knock it back, and
 * hit the thing while it is frozen. So the board shows the loop:
 *
 * <ul>
 *   <li><b>Asleep</b>: a glow under the horizon.</li>
 *   <li><b>Waking</b>: sunrise.</li>
 *   <li><b>Fire crystals</b>: a fireball flung out along the rays.</li>
 *   <li><b>Ice crystals</b>: a shard hanging in a top corner for as long as the
 *       real one flies. It flashes white when it is close enough to hit.</li>
 *   <li><b>Knocked back</b>: the shard streaks into the sun.</li>
 *   <li><b>Frozen</b>: the sun and the whole sky turn to ice, and the ice melts
 *       from both ends inward. When it reaches the sun, time is up. That is a
 *       countdown as long as the keyboard.</li>
 *   <li><b>Health</b>: how high the sun stands.</li>
 *   <li><b>Death</b>: sunset, and the night it leaves behind.</li>
 * </ul>
 */
public final class SunSpiritPattern implements Pattern {

    /** How many ice crystals can be shown at once: two in each top corner. */
    public static final int ICE_SLOTS = 4;

    // Sizes are in key widths, with x measured out from the middle of the
    // board and y down from the top row. Rows sit at 0, 1.5, 2.5, 3.5, 4.5 and
    // 5.5. Widths scale with the board; rows do not.

    private static final double FULL_WIDTH_KEYS = 21.5;
    private static final double FULL_HEIGHT_KEYS = 5.5;

    private static final double SUN_RADIUS = 4.3;
    private static final double MIN_SUN_SCALE = 0.8;
    /** Row of the sun's centre: high at full health, low at none, and below the board asleep. */
    private static final double HEIGHT_FULL = 4.4;
    private static final double HEIGHT_DYING = 6.4;
    private static final double HEIGHT_ASLEEP = 9.2;
    /** The eyes: how far apart, how far above the sun's centre, and their half-size. */
    private static final double EYE_X = 1.75, EYE_UP = 0.95;
    private static final double EYE_HALF_WIDTH = 0.8, EYE_HALF_HEIGHT = 0.65;

    private static final int RAYS = 10;
    private static final double RAY_SHARPNESS = 2.2;
    /** Radians per second the fan of rays turns while it burns. */
    private static final double SPIN_RATE = 0.7;
    /** Stretches angles vertically, or on a board this flat every ray would run along the rows. */
    private static final double RAY_STRETCH = 1.8;

    /** Where fireballs go, in turn, as a fraction of the half-board and a row. */
    private static final double[][] SHOTS = {{-1.1, 1.0}, {1.1, 0.2}, {-0.6, -1.5}, {1.1, 2.2}, {-1.1, 2.6}, {0.6, -1.5}};
    /** Where each ice shard hangs. */
    private static final double[] SLOT_X = {-9.3, 9.3, -6.6, 6.6};
    private static final double SLOT_Y = 1.0;

    private static final double AWAKEN_MILLIS = 1100;
    private static final double SHOT_MILLIS = 480;
    private static final double ICE_SHOT_MILLIS = 600;
    private static final double KNOCK_MILLIS = 260;
    private static final double FREEZE_MILLIS = 700;
    private static final double THAW_MILLIS = 700;
    private static final double HURT_MILLIS = 200;
    private static final double SUNSET_MILLIS = 2600;

    private static final long NEVER = Long.MIN_VALUE;

    // Written and read on the SDK worker thread, as everything the effect
    // passes down is.
    private double health = 1, ignition, frost, frostRemaining;
    private RGBColor iceColor = RGBColor.WHITE;
    private RGBColor duskColor = RGBColor.BLACK;

    private final boolean[] icePresent = new boolean[ICE_SLOTS];
    private final double[] iceNear = new double[ICE_SLOTS];
    private final long[] iceFiredAt = new long[ICE_SLOTS];
    private final long[] knockedAt = new long[ICE_SLOTS];

    private long awakenedAt, firedAt, frozeAt, thawedAt, hurtAt, sunsetAt;
    private int shots = 0;

    /** Accumulated, so freezing can stop the rays where they are. */
    private double spin = 0;
    private long lastRenderMillis;

    public SunSpiritPattern() {
        reset();
    }

    /**
     * @param health         0 to 1
     * @param ignition       0 asleep to 1 awake
     * @param frost          0 burning to 1 frozen solid
     * @param frostRemaining share of the freeze still to run
     */
    public void setSun(double health, double ignition, double frost, double frostRemaining) {
        this.health = clamp(health);
        this.ignition = clamp(ignition);
        this.frost = clamp(frost);
        this.frostRemaining = clamp(frostRemaining);
    }

    public void setIceColor(RGBColor ice) {
        if (ice != null) this.iceColor = ice;
    }

    public void setDuskColor(RGBColor dusk) {
        if (dusk != null) this.duskColor = dusk;
    }

    /**
     * An ice crystal in the air.
     *
     * @param near 0 out of reach to 1 close enough to hit
     */
    public void setIce(int slot, double near) {
        icePresent[slot] = true;
        iceNear[slot] = clamp(near);
    }

    public void clearIce(int slot) {
        icePresent[slot] = false;
    }

    public void awaken(long nowMillis) {
        awakenedAt = nowMillis;
    }

    /** It threw a fire crystal. */
    public void fired(long nowMillis) {
        firedAt = nowMillis;
        shots++;
    }

    /** It threw an ice crystal, which flies out to its slot and stays there. */
    public void firedIce(int slot, long nowMillis) {
        iceFiredAt[slot] = nowMillis;
    }

    /** The ice crystal in this slot was hit. */
    public void knocked(int slot, long nowMillis) {
        knockedAt[slot] = nowMillis;
    }

    public void froze(long nowMillis) {
        frozeAt = nowMillis;
    }

    public void thawed(long nowMillis) {
        thawedAt = nowMillis;
    }

    public void hurt(long nowMillis) {
        hurtAt = nowMillis;
    }

    public void sunset(long nowMillis) {
        sunsetAt = nowMillis;
    }

    /** A living spirit again after a sunset. */
    public void restore() {
        sunsetAt = NEVER;
    }

    /** Forgets everything in flight, for a spirit seen for the first time. */
    public void reset() {
        awakenedAt = firedAt = frozeAt = thawedAt = hurtAt = sunsetAt = lastRenderMillis = NEVER;
        java.util.Arrays.fill(icePresent, false);
        java.util.Arrays.fill(iceFiredAt, NEVER);
        java.util.Arrays.fill(knockedAt, NEVER);
    }

    @Override
    public Map<KeyGrid.LedRef, LayerPixel> render(PatternContext ctx, long now) {
        KeyGrid grid = ctx.grid();
        double widthKeys = 1.0 / Math.max(1e-4, grid.keyWidthNormalised());
        double half = widthKeys / 2;
        double sx = widthKeys / FULL_WIDTH_KEYS;
        double radius = SUN_RADIUS * Math.max(MIN_SUN_SCALE, Math.min(1, sx));
        double seconds = now / 1000.0;

        // Ice and dusk come in through setters; a context only carries two.
        RGBColor sun = ctx.baseColor();
        RGBColor flame = ctx.resolvedAccentColor();
        RGBColor ice = iceColor;

        if (lastRenderMillis != NEVER && now > lastRenderMillis) {
            double dt = Math.min(0.25, (now - lastRenderMillis) / 1000.0);
            spin = (spin + SPIN_RATE * (1 - frost) * dt) % (2 * Math.PI);
        }
        lastRenderMillis = now;

        double set = sunsetAt == NEVER ? 0 : progress(sunsetAt, now, SUNSET_MILLIS);
        double alive = 1 - set;
        double cy = mix(HEIGHT_ASLEEP, mix(HEIGHT_DYING, HEIGHT_FULL, health), ignition)
                + 0.2 * Math.sin(2 * Math.PI * 0.2 * seconds) * ignition * (1 - frost);
        // Slow at first, then gone, as sunsets are.
        cy = mix(cy, HEIGHT_ASLEEP + 2, clamp(set / 0.8) * clamp(set / 0.8));
        double hurt = decay(hurtAt, now, HURT_MILLIS);
        double awaken = decay(awakenedAt, now, AWAKEN_MILLIS);
        double breath = 0.5 + 0.5 * Math.sin(2 * Math.PI * 0.2 * seconds);

        // The ice reaches this far out from the middle. It stops at the sun's
        // edge rather than its centre, so no part of the count is hidden
        // behind the sun.
        double iceEdge = mix(radius, half + 1, frostRemaining);

        LightBudget budget = new LightBudget();
        for (KeyGrid.LedPosition key : grid.allKeys()) {
            double x = (key.x() - 0.5) * widthKeys;
            double y = key.y() * FULL_HEIGHT_KEYS;
            double noise = hash(key.ref());
            double d = Math.hypot(x, y - cy);

            double disc = coverage(d - radius);
            double eyes = eye(Math.abs(x) - EYE_X * radius / SUN_RADIUS, y - (cy - EYE_UP)) * clamp(ignition * 2 - 1);
            double iced = frost * coverage(Math.abs(x) - iceEdge);

            // --- the sky ---------------------------------------------------
            double beyond = Math.max(0, d - radius);
            double angle = Math.atan2(x, (cy - y) * RAY_STRETCH);
            double ray = Math.pow(0.5 + 0.5 * Math.cos(RAYS * angle - spin * RAYS / 4), RAY_SHARPNESS);
            double reach = Math.max(0, 1 - beyond / (half * 1.15));
            // An ice shard hides the sky behind it, or its flash comes out as
            // mud over the orange. It goes with the sun when the sun sets.
            double shards = 0;
            for (int i = 0; i < ICE_SLOTS; i++) shards = Math.max(shards, shard(i, x, y, sx, now));
            shards *= clamp(1 - 3 * set);
            double sky = (1 - disc) * (1 - shards);
            // Glow hugging the sun, then rays on out to the ends of the board.
            double corona = Math.max(0, 1 - beyond / 1.8);
            double burning = (0.05 + 0.4 * corona * corona + 0.6 * ray * reach) * ignition * (1 + 0.5 * awaken);
            RGBColor rayColor = flame.lerp(sun, 0.55 * reach * ray);
            budget.add(key.ref(), rayColor, burning * sky * (1 - iced) * (1 - 0.6 * frost) * alive);

            // Asleep: only a glow along the horizon, strongest in the middle.
            double dawn = Math.max(0, 1 - Math.hypot(x / (half * 0.8), (FULL_HEIGHT_KEYS - y) / 3.0));
            budget.add(key.ref(), flame, dawn * mix(0.35, 0.6, breath) * (1 - ignition) * alive);

            // Frozen: the rays stop dead as ice, and the sky between them
            // glitters. The melting edge is the brightest line in it.
            if (iced > 0) {
                double glitter = Math.pow(0.5 + 0.5 * Math.sin(2 * Math.PI * (0.35 * seconds + noise * 7)), 6);
                double edge = Math.max(0, 1 - Math.abs(Math.abs(x) - iceEdge + 0.5));
                budget.add(key.ref(), ice.lerp(RGBColor.WHITE, 0.45 * edge + 0.3 * glitter),
                        (0.26 + 0.24 * ray + 0.25 * glitter + 0.6 * edge) * iced * sky);
            }

            // --- fire along the ground -------------------------------------
            double lick = 0.55 + 0.45 * Math.sin(2 * Math.PI * (1.3 * seconds + noise * 3))
                    * Math.sin(2 * Math.PI * (0.7 * seconds - x * 0.13));
            double ground = clamp((y - 4.0) / 1.5) * lick;
            budget.add(key.ref(), flame, 0.6 * ground * sky * ignition * (1 - frost) * alive);

            // --- the sun ---------------------------------------------------
            double boil = 0.92 + 0.08 * Math.sin(2 * Math.PI * (0.6 * seconds + noise * 4));
            double core = clamp(1 - d / radius);
            RGBColor burn = flame.lerp(sun, clamp(0.45 + 1.6 * core)).lerp(flame, 0.8 * set);
            RGBColor body = burn.lerp(ice.lerp(RGBColor.WHITE, 0.35 * core), frost).lerp(RGBColor.WHITE, 0.85 * hurt);
            budget.add(key.ref(), body, disc * (1 - eyes) * boil);
            budget.add(key.ref(), frost > 0.5 ? ice : flame, disc * eyes * 0.1);

            // --- what it throws --------------------------------------------
            double shot = firedAt == NEVER ? 1 : progress(firedAt, now, SHOT_MILLIS);
            if (shot < 1) {
                double[] to = SHOTS[Math.floorMod(shots, SHOTS.length)];
                double ball = streak(x, y, 0, cy - 1, to[0] * half, to[1], shot, 0.3);
                budget.add(key.ref(), flame.lerp(RGBColor.WHITE, 0.35 * ball), 1.4 * ball);
            }
            for (int i = 0; i < ICE_SLOTS; i++) {
                double slotX = SLOT_X[i] * sx;
                double thrown = iceFiredAt[i] == NEVER ? 1 : progress(iceFiredAt[i], now, ICE_SHOT_MILLIS);
                if (thrown < 1) {
                    budget.add(key.ref(), ice.lerp(RGBColor.WHITE, 0.3),
                            1.4 * streak(x, y, 0, cy - 1, slotX, SLOT_Y, thrown, 0.35));
                } else if (icePresent[i] && shards > 0) {
                    // Pulses slowly out of reach, and flashes hard white in
                    // it. That flash is the cue to swing.
                    double near = iceNear[i];
                    double pulse = mix(0.8 + 0.2 * Math.sin(2 * Math.PI * 0.6 * seconds),
                            Math.sin(2 * Math.PI * 5 * seconds) > 0 ? 1 : 0.35, near > 0.5 ? 1 : 0);
                    budget.add(key.ref(), ice.lerp(RGBColor.WHITE, 0.15 + 0.7 * near), 1.5 * Math.min(shards, shard(i, x, y, sx, now)) * pulse);
                }
                double knock = knockedAt[i] == NEVER ? 1 : progress(knockedAt[i], now, KNOCK_MILLIS);
                if (knock < 1) {
                    budget.add(key.ref(), ice.lerp(RGBColor.WHITE, 0.6),
                            1.8 * streak(x, y, slotX, SLOT_Y, 0, cy - 1, knock, 0.5));
                }
            }

            // --- freezing and thawing --------------------------------------
            budget.add(key.ref(), ice.lerp(RGBColor.WHITE, 0.6), 1.3 * ring(d, frozeAt, now, FREEZE_MILLIS, half));
            budget.add(key.ref(), sun, 1.2 * ring(d, thawedAt, now, THAW_MILLIS, half));

            // --- night -----------------------------------------------------
            // Closes in from the ends as the sun goes, and is all that is left.
            if (set > 0) {
                double night = clamp(set * 2.2 - 0.8 + 0.6 * (Math.abs(x) / half - 0.5) - 0.12 * y);
                double star = noise > 0.88 ? 0.5 + 0.5 * Math.sin(2 * Math.PI * (0.5 * seconds + noise * 40)) : 0;
                budget.add(key.ref(), duskColor, 0.75 * night * sky);
                budget.add(key.ref(), RGBColor.WHITE, 0.6 * star * clamp(night * 2 - 1) * sky);
            }
        }
        return budget.resolve();
    }

    /** How much of a key the ice crystal in this slot covers, larger when it is close enough to hit. */
    private double shard(int slot, double x, double y, double sx, long now) {
        if (!icePresent[slot]) return 0;
        if (iceFiredAt[slot] != NEVER && now - iceFiredAt[slot] < ICE_SHOT_MILLIS) return 0;
        double d = Math.hypot((x - SLOT_X[slot] * sx) * 1.1, (y - SLOT_Y) * 0.9);
        return coverage(d - mix(0.9, 1.6, iceNear[slot]));
    }

    private static double eye(double x, double y) {
        // Slanted, inner corner low, which is all it takes to look angry.
        double slant = y + 0.35 * x;
        return coverage(Math.max(Math.abs(x) - EYE_HALF_WIDTH, Math.abs(slant) - EYE_HALF_HEIGHT));
    }

    /** A bright head travelling between two points with a tail behind it, as long as {@code tail} of the trip. */
    private static double streak(double x, double y, double fromX, double fromY, double toX, double toY,
                                 double t, double tail) {
        double dx = toX - fromX, dy = toY - fromY;
        double lengthSq = Math.max(1e-6, dx * dx + dy * dy);
        double along = ((x - fromX) * dx + (y - fromY) * dy) / lengthSq;
        double nearest = Math.max(Math.max(0, t - tail), Math.min(t, along));
        double off = Math.hypot(x - fromX - dx * nearest, y - fromY - dy * nearest);
        double strength = 1 - 0.8 * (t - nearest) / tail;
        return coverage(off - 0.7) * strength;
    }

    /** A ring leaving the sun and fading by the time it reaches the ends of the board. */
    private static double ring(double d, long at, long now, double millis, double half) {
        double left = decay(at, now, millis);
        if (left <= 0) return 0;
        return left * Math.max(0, 1 - Math.abs(d - (1 - left) * (half + 3)) / 2.2);
    }

    /** Signed distance to an edge, in keys, turned into how much of a key is covered. */
    private static double coverage(double distance) {
        return clamp(0.5 - distance);
    }

    /** 1 at the event, falling to 0 over its length. */
    private static double decay(long at, long now, double millis) {
        return at == NEVER || now < at ? 0 : 1 - progress(at, now, millis);
    }

    private static double progress(long at, long now, double millis) {
        return clamp((now - at) / millis);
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
