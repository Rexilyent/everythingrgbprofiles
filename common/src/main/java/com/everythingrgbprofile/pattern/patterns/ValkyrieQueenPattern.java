package com.everythingrgbprofile.pattern.patterns;

import com.everythingrgbprofile.color.RGBColor;
import com.everythingrgbprofile.keymap.KeyGrid;
import com.everythingrgbprofile.pattern.LayerPixel;
import com.everythingrgbprofile.pattern.LightBudget;
import com.everythingrgbprofile.pattern.Pattern;
import com.everythingrgbprofile.pattern.PatternContext;

import java.util.Map;

/**
 * The Aether's Valkyrie Queen, facing you: a gold-armoured figure standing in
 * the middle of the board with silver wings out to both ends of it.
 *
 * <h2>Why this is her and not her room</h2>
 * An earlier version drew her throne room from above with her as a small
 * winged dot moving round it, the way {@link SliderCubePattern} does. That
 * suits the Slider because sliding round its room is the entire fight, so a map
 * of the room is a picture of the attack. The Queen's fight is a series of
 * things she does to you, and none of them is about where in the room she is
 * standing. So she stays put on the keys and does them there:
 *
 * <ul>
 *   <li><b>Waiting</b>: wings folded down at her sides, halo breathing.</li>
 *   <li><b>The fight starting</b>: the wings sweep open.</li>
 *   <li><b>Jumping</b>: hard, fast wingbeats.</li>
 *   <li><b>Lunging</b>: wings swept up and in, body blazing.</li>
 *   <li><b>Swinging her sword</b>: a white slash across the whole board.</li>
 *   <li><b>Teleporting</b>: she scatters into feathers and gathers again.</li>
 *   <li><b>Thunder crystals</b>: sparks in the bottom corners, under the
 *       wings, crackling faster as their fifteen seconds run out, and then
 *       lightning down that part of the board.</li>
 * </ul>
 *
 * <p>Her health is the span of the wings, which lose a third of it over the
 * fight. Nothing about her changes with health in game, so there is no tell to
 * copy; the wings are simply the largest thing here that is hers.
 */
public final class ValkyrieQueenPattern implements Pattern {

    /** {@code AbstractCrystal.getLifeSpan}: 300 ticks. */
    public static final long CRYSTAL_LIFE_MILLIS = 300 * 50L;
    /** How many crystals can be shown at once: two in each bottom corner. */
    public static final int CRYSTAL_SLOTS = 4;

    // Sizes are in key widths, with x measured out from her centre line and y
    // down from the top row. Rows sit at 0, 1.5, 2.5, 3.5, 4.5 and 5.5. Widths
    // scale with the board; rows do not, because every board has about six.

    private static final double FULL_WIDTH_KEYS = 21.5;
    private static final double FULL_HEIGHT_KEYS = 5.5;

    /** Where a wing leaves her body, and how far out it reaches: folded, open, and swept into a lunge. */
    private static final double WING_ROOT = 0.9;
    private static final double SPAN_FOLDED = 2.9;
    private static final double SPAN_OPEN = 10.2;
    private static final double SPAN_DIVE = 5.2;
    private static final double SPAN_AT_NO_HEALTH = 0.67;
    /**
     * Top and bottom edge of a wing at the shoulder, then at the tip for each
     * pose. Open wings climb toward the tips, which looks right and also keeps
     * them on the top rows out where the lower ones have holes in them.
     */
    private static final double SHOULDER_TOP = 1.7, SHOULDER_BOTTOM = 4.4;
    private static final double OPEN_TOP = 0.0, OPEN_BOTTOM = 1.8;
    private static final double FOLDED_TOP = 3.4, FOLDED_BOTTOM = 5.6;
    private static final double DIVE_TOP = -0.6, DIVE_BOTTOM = 1.0;
    /** Rows the tips travel each way, and beats per second, hovering and in the air. */
    private static final double BEAT_ROWS = 0.45, BEAT_ROWS_AIRBORNE = 1.2;
    private static final double BEAT_HZ = 0.45, BEAT_HZ_AIRBORNE = 2.0;
    /** Width of one feather, for the light and dark along the wing and the notches in its lower edge. */
    private static final double FEATHER_KEYS = 2.0;

    /** Half her width at the shoulders and at the hem of her skirt. */
    private static final double TORSO_HALF = 0.95, HEM_HALF = 1.7;

    /** Where each crystal slot sits: distance out from the centre line, signed. */
    private static final double[] SLOT_X = {-9.0, 9.0, -6.2, 6.2};
    private static final double SLOT_Y = 4.9;

    private static final double AWAKEN_MILLIS = 900;
    private static final double HURT_MILLIS = 200;
    private static final double SLASH_MILLIS = 340;
    private static final double SCATTER_MILLIS = 280;
    private static final double GATHER_MILLIS = 420;
    private static final double STRUCK_MILLIS = 250;
    private static final double BOLT_MILLIS = 650;
    private static final double DEFEAT_MILLIS = 2200;

    // Written and read on the SDK worker thread, as everything the effect
    // passes down is.
    private double lift, dive, ignition;
    private double health = 1;
    private RGBColor lightningColor = RGBColor.WHITE;

    /** Per slot: when its crystal was first seen, 0 for unknown; whether there is one; whether it has been hit. */
    private final long[] crystalBornAt = new long[CRYSTAL_SLOTS];
    private final boolean[] crystalPresent = new boolean[CRYSTAL_SLOTS];
    private final boolean[] crystalStruck = new boolean[CRYSTAL_SLOTS];
    private final long[] struckAt = new long[CRYSTAL_SLOTS];
    private final long[] boltAt = new long[CRYSTAL_SLOTS];

    private long awakenedAt, hurtAt, slashedAt, vanishedAt, arrivedAt, defeatedAt;
    private int slashes = 0;

    /** Accumulated, so a change of beat rate cannot make the wings jump. */
    private double beatPhase = 0;
    private long lastRenderMillis;

    private static final long NEVER = Long.MIN_VALUE;

    public ValkyrieQueenPattern() {
        reset();
    }

    /**
     * @param lift     0 on the ground to 1 in the air
     * @param dive     0 to 1 lunging
     * @param health   0 to 1
     * @param ignition 0 waiting to 1 fighting
     */
    public void setQueen(double lift, double dive, double health, double ignition) {
        this.lift = clamp(lift);
        this.dive = clamp(dive);
        this.health = clamp(health);
        this.ignition = clamp(ignition);
    }

    public void setLightningColor(RGBColor lightning) {
        if (lightning != null) this.lightningColor = lightning;
    }

    /**
     * A crystal in flight.
     *
     * @param bornAt when it was first seen, {@code Long.MIN_VALUE} if it was already flying
     * @param struck whether it has been hit, which burns off some of its time
     *               by an amount the client is never told. It is drawn at full
     *               urgency from then on, which can be early and is never late.
     */
    public void setCrystal(int slot, long bornAt, boolean struck) {
        crystalPresent[slot] = true;
        crystalBornAt[slot] = bornAt;
        crystalStruck[slot] = struck;
    }

    public void clearCrystal(int slot) {
        crystalPresent[slot] = false;
    }

    public void awaken(long nowMillis) {
        awakenedAt = nowMillis;
    }

    public void hurt(long nowMillis) {
        hurtAt = nowMillis;
    }

    /** She swung at someone. Each slash crosses the board the other way from the last. */
    public void slash(long nowMillis) {
        slashedAt = nowMillis;
        slashes++;
    }

    /** She teleported away, and stays gone until {@link #arrived}. */
    public void vanished(long nowMillis) {
        vanishedAt = nowMillis;
        arrivedAt = NEVER;
    }

    /**
     * She is back. A teleport is over in about three ticks, too quick to see,
     * so the gathering waits for the scattering to finish.
     */
    public void arrived(long nowMillis) {
        arrivedAt = vanishedAt == NEVER ? nowMillis : Math.max(nowMillis, vanishedAt + (long) SCATTER_MILLIS);
    }

    /** The crystal in this slot was knocked away. */
    public void struck(int slot, long nowMillis) {
        struckAt[slot] = nowMillis;
    }

    /** The crystal in this slot went off. */
    public void strike(int slot, long nowMillis) {
        boltAt[slot] = nowMillis;
    }

    public void defeated(long nowMillis) {
        defeatedAt = nowMillis;
    }

    /** A living Queen again after a defeat. */
    public void restore() {
        defeatedAt = NEVER;
    }

    /** Forgets everything in flight, for a Queen seen for the first time. */
    public void reset() {
        awakenedAt = hurtAt = slashedAt = vanishedAt = arrivedAt = defeatedAt = lastRenderMillis = NEVER;
        java.util.Arrays.fill(crystalPresent, false);
        java.util.Arrays.fill(struckAt, NEVER);
        java.util.Arrays.fill(boltAt, NEVER);
    }

    @Override
    public Map<KeyGrid.LedRef, LayerPixel> render(PatternContext ctx, long now) {
        KeyGrid grid = ctx.grid();
        double widthKeys = 1.0 / Math.max(1e-4, grid.keyWidthNormalised());
        double sx = widthKeys / FULL_WIDTH_KEYS;
        double seconds = now / 1000.0;

        // Three colours and a context that carries two, so lightning comes in
        // through its own setter.
        RGBColor silver = ctx.baseColor();
        RGBColor gold = ctx.resolvedAccentColor();
        RGBColor lightning = lightningColor;
        RGBColor face = gold.lerp(RGBColor.WHITE, 0.55);

        // --- pose ----------------------------------------------------------
        if (lastRenderMillis != NEVER && now > lastRenderMillis) {
            double dt = Math.min(0.25, (now - lastRenderMillis) / 1000.0);
            double hz = BEAT_HZ + (BEAT_HZ_AIRBORNE - BEAT_HZ) * lift;
            beatPhase = (beatPhase + 2 * Math.PI * hz * dt) % (2 * Math.PI);
        }
        lastRenderMillis = now;
        double beat = Math.sin(beatPhase) * mix(BEAT_ROWS, BEAT_ROWS_AIRBORNE, lift) * ignition * (1 - dive);
        double span = mix(mix(SPAN_FOLDED, SPAN_OPEN, ignition), SPAN_DIVE, dive)
                * mix(SPAN_AT_NO_HEALTH, 1, health) * sx;
        double tipTop = mix(mix(FOLDED_TOP, OPEN_TOP, ignition), DIVE_TOP, dive) + beat;
        double tipBottom = mix(mix(FOLDED_BOTTOM, OPEN_BOTTOM, ignition), DIVE_BOTTOM, dive) + beat;

        double awaken = decay(awakenedAt, now, AWAKEN_MILLIS);
        double hurt = decay(hurtAt, now, HURT_MILLIS);
        double breath = 0.5 + 0.5 * Math.sin(2 * Math.PI * 0.25 * seconds);

        // How much of her is there. Each key has its own threshold, so she
        // comes apart and back together in pieces rather than fading.
        double whole = 1;
        if (vanishedAt != NEVER) {
            whole = arrivedAt == NEVER || now < arrivedAt
                    ? 1 - progress(vanishedAt, now, SCATTER_MILLIS)
                    : progress(arrivedAt, now, GATHER_MILLIS);
        }
        double defeat = defeatedAt == NEVER ? 0 : progress(defeatedAt, now, DEFEAT_MILLIS);
        // She holds for a moment in gold before she goes.
        whole = Math.min(whole, 1 - clamp((defeat - 0.25) / 0.5));

        double slash = slashedAt == NEVER ? 1 : progress(slashedAt, now, SLASH_MILLIS);
        boolean rightToLeft = (slashes & 1) == 1;

        LightBudget budget = new LightBudget();
        for (KeyGrid.LedPosition key : grid.allKeys()) {
            // Measured from the middle of the board, not the average key: the
            // wings have to reach both ends of it.
            double x = (key.x() - 0.5) * widthKeys;
            double y = key.y() * FULL_HEIGHT_KEYS;
            double noise = hash(key.ref());

            // --- her body --------------------------------------------------
            double head = coverage(Math.hypot(x, (y - 1.4) * 0.9) - 0.75);
            double fall = clamp((y - 3.4) / 2.1);
            double torso = y < 1.9 ? 0 : coverage(Math.abs(x) - mix(TORSO_HALF, HEM_HALF, fall));
            // The crown and halo, on the function row above her.
            double halo = coverage(Math.hypot(x / 1.7, y / 0.9) - 0.75);
            double body = Math.max(head, Math.max(torso, halo));

            // --- her wings -------------------------------------------------
            double out = (Math.abs(x) - WING_ROOT) / Math.max(1e-6, span);
            double wing = 0;
            double feather = 0;
            if (out > -0.1 && out < 1.1) {
                double s = clamp(out);
                // Rises quickly off the shoulder and flattens toward the tip.
                double top = mix(SHOULDER_TOP, tipTop, Math.sin(s * Math.PI / 2));
                feather = 0.5 + 0.5 * Math.cos(2 * Math.PI * out * span / FEATHER_KEYS);
                double bottom = mix(SHOULDER_BOTTOM, tipBottom, s) + 0.35 * (feather - 0.5) * ignition;
                wing = coverage(Math.max(top - y, y - bottom))
                        * coverage((Math.abs(x) - WING_ROOT) - span + 0.4);
            }

            double gone = whole >= 1 ? 1 : whole > noise ? 1 : 0;
            double bodyShown = body * gone;
            double wingShown = wing * (1 - body) * gone;
            double open = (1 - bodyShown) * (1 - wingShown);

            // --- behind her ------------------------------------------------
            double shimmer = 0.8 + 0.2 * Math.sin(2 * Math.PI * (0.25 * seconds + noise * 5.0));
            budget.add(key.ref(), silver.lerp(gold, 0.6), (0.035 + 0.03 * ignition) * shimmer * open * (1 - defeat));

            // --- drawn -----------------------------------------------------
            double wingLevel = (0.42 + 0.3 * feather) * mix(0.6, 1, ignition) * (1 + 0.5 * awaken);
            RGBColor wingColor = silver.lerp(gold, 0.8 * clamp(awaken + (defeat > 0 ? 1 : 0)))
                    .lerp(RGBColor.WHITE, 0.8 * hurt);
            budget.add(key.ref(), wingColor, wingShown * wingLevel);

            double bodyLevel = mix(mix(0.5, 0.65, breath), 0.9, ignition) + 0.6 * dive;
            RGBColor bodyColor = (head > 0.4 && defeat <= 0 ? face : gold).lerp(RGBColor.WHITE, 0.8 * hurt);
            budget.add(key.ref(), bodyColor, bodyShown * bodyLevel);

            // Loose feathers: keys that have just come off her, or are about
            // to land, glint on the way.
            if (whole > 0 && whole < 1) {
                double glint = Math.max(0, 1 - Math.abs(whole - noise) / 0.18);
                budget.add(key.ref(), defeat > 0 ? gold : silver.lerp(RGBColor.WHITE, 0.5),
                        glint * 0.9 * Math.max(body, Math.max(wing, 0.35)));
            }

            // --- the sword -------------------------------------------------
            // A leaning edge crossing the board, sharp in front and trailing
            // off behind.
            if (slash < 1) {
                double along = rightToLeft ? -x : x;
                double front = mix(-0.5 * widthKeys - 3, 0.5 * widthKeys + 6 * sx, slash);
                double behind = front - (along + (y - 2.75) * 0.9);
                if (behind > -0.5) {
                    double edge = behind < 0 ? 1 + behind * 2 : Math.max(0, 1 - behind / (5 * sx));
                    budget.add(key.ref(), silver.lerp(RGBColor.WHITE, 0.75), 1.6 * edge * edge);
                }
            }

            // --- crystals and lightning ------------------------------------
            for (int i = 0; i < CRYSTAL_SLOTS; i++) {
                double cx = SLOT_X[i] * sx;
                double d = Math.hypot(x - cx, y - SLOT_Y);
                if (crystalPresent[i]) {
                    double age = crystalStruck[i] ? 1
                            : crystalBornAt[i] == NEVER ? 0.5
                            : progress(crystalBornAt[i], now, CRYSTAL_LIFE_MILLIS);
                    double urgency = age * age;
                    // Phase is the integral of a rate that climbs with age, so
                    // the crackle speeds up without skipping.
                    double t = age * CRYSTAL_LIFE_MILLIS / 1000.0;
                    double phase = crystalStruck[i] || crystalBornAt[i] == NEVER
                            ? seconds * mix(1.2, 7, urgency)
                            : 1.2 * t + 5.8 * t * age * age / 3;
                    double crackle = 0.65 + 0.35 * Math.sin(2 * Math.PI * phase);
                    double glow = coverage(d - mix(0.7, 1.5, urgency));
                    RGBColor spark = lightning.lerp(RGBColor.WHITE, 0.5 * urgency * crackle);
                    budget.add(key.ref(), spark, glow * crackle * mix(0.75, 1.2, urgency));
                }
                double knocked = decay(struckAt[i], now, STRUCK_MILLIS);
                if (knocked > 0) budget.add(key.ref(), RGBColor.WHITE, knocked * coverage(d - 1.6));

                double bolt = decay(boltAt[i], now, BOLT_MILLIS);
                if (bolt > 0) {
                    // Jagged, top row to bottom, and re-struck a few times.
                    long flicker = (now - boltAt[i]) / 90;
                    double row = Math.rint(y);
                    double jag = 0.9 * (fract(Math.sin(row * 12.9898 + flicker * 78.233 + i) * 43758.5453) * 2 - 1);
                    double core = coverage(Math.abs(x - cx - jag) - 0.45);
                    double spill = Math.max(0, 1 - Math.abs(x - cx) / 4.0);
                    budget.add(key.ref(), lightning.lerp(RGBColor.WHITE, 0.7), 1.8 * core * bolt);
                    budget.add(key.ref(), lightning, (0.5 * spill + 0.15) * bolt * bolt);
                }
            }

            // --- beaten ----------------------------------------------------
            // Gold opening outward from her as her dungeon unlocks.
            if (defeat > 0 && defeat < 1) {
                double ring = defeat * (0.5 * widthKeys + 3);
                double near = Math.max(0, 1 - Math.abs(Math.hypot(x, (y - 2.75) * 1.4) - ring) / 2.5);
                budget.add(key.ref(), gold, 1.1 * near * (1 - 0.5 * defeat));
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

    private static double fract(double v) {
        return v - Math.floor(v);
    }

    /** A fixed 0 to 1 per key. */
    private static double hash(KeyGrid.LedRef ref) {
        return fract(Math.sin(ref.luid() * 127.1 + 11.7) * 43758.5453);
    }
}
