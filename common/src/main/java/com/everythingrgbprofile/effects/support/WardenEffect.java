package com.everythingrgbprofile.effects.support;

import com.everythingrgbprofile.color.RGBColor;
import com.everythingrgbprofile.keymap.KeyGrid;
import com.everythingrgbprofile.pattern.LayerPixel;
import com.everythingrgbprofile.pattern.LightBudget;
import com.everythingrgbprofile.pattern.Pattern;
import com.everythingrgbprofile.pattern.PatternContext;
import com.everythingrgbprofile.pattern.PatternParams;
import com.everythingrgbprofile.priority.EffectController;
import com.everythingrgbprofile.priority.EffectTier;

import java.util.Map;

/**
 * A Warden nearby: the Warden itself, not just the sculk around it.
 *
 * <p>Until this existed, the board only reacted to the Warden <i>arriving</i>,
 * through the shrieker rings and the emergence ring. Once it was out and
 * hunting you, the board showed a dim sculk wash and nothing else, which is
 * the least informative possible picture of the most dangerous mob in the
 * game. This puts four things on the board:
 *
 * <ol>
 *   <li><b>The sculk wash.</b> The presence layer that used to be all there
 *       was: a darker, slower Deep Dark. Everything else is drawn into it.</li>
 *   <li><b>The heart.</b> A glow in the middle of the board, thumping
 *       lub-dub on the Warden's real heartbeat. Vanilla beats the heart every
 *       40 ticks when calm and every 10 when furious
 *       ({@code Warden.getHeartBeatDelay}), so the beats speed up as the
 *       Warden gets angrier, the same way the sound does. The event layer
 *       watches {@code getHeartAnimation} and calls {@link #beat} on the exact
 *       tick the heartbeat sound plays. The keyboard thumps when you hear it,
 *       not on a clock of its own that drifts against it. Anger also widens
 *       the glow, brightens it, and pushes it toward the sonic boom colour.</li>
 *   <li><b>The tendrils.</b> Two flickers along the top of the board when the
 *       Warden hears a vibration (entity event 61, the tendril twitch). This
 *       is the one that matters most in play: it tells you <i>it heard
 *       that</i>.</li>
 *   <li><b>The sonic boom.</b> The edges of the board drain toward the middle
 *       while a hot core gathers there and flickers faster for 1.7 seconds,
 *       which is vanilla's {@code TICKS_BEFORE_PLAYING_SOUND} of 34 ticks.
 *       Then the board flashes and shock rings tear outward. The charge is
 *       the useful part. It is your warning to break line of sight.</li>
 * </ol>
 *
 * <h2>Why not the low-health heartbeat</h2>
 * {@link com.everythingrgbprofile.pattern.patterns.HeartbeatPattern} already
 * owns red rings pushing out from the middle. The Warden's heart deliberately
 * does not send rings anywhere. It swells and recedes in place, in teal. Low
 * health during a Warden fight is likely, and the two have to stay readable
 * as two things at once.
 *
 * <h2>Why Tier 1</h2>
 * It replaces the old {@code warden_active} base at the same priority, 11,
 * and owns the board for the same reason that one did. The emergence ring is
 * still a Tier 2 overlay and still closes in over the top of it.
 *
 * <p>Every method runs on the SDK worker thread, as {@link EffectController}
 * requires. The fields are volatile anyway, because the tuner drives the
 * effect from its own thread.
 */
public final class WardenEffect implements EffectController {

    // ---- Heart ----------------------------------------------------------
    /** How long after the lub the dub lands, and how strong it is next to it. */
    private static final long DUB_DELAY_MILLIS = 190;
    private static final double DUB_STRENGTH = 0.6;
    /** Each thump rises this fast, then decays on this time constant. */
    private static final double ATTACK_MILLIS = 55;
    private static final double DECAY_MILLIS = 190;
    /** Glow radius in board heights, calm and furious. */
    private static final double CALM_RADIUS = 0.26;
    private static final double ANGRY_RADIUS = 0.48;
    /**
     * The glow left between beats, so you can see where the heart is while
     * it's resting. Low, or a calm Warden reads as a lamp.
     */
    private static final double RESTING_GLOW = 0.10;
    /**
     * How much each beat lifts the whole wash, not just the middle: light
     * pulsing out through the sculk. Scaled by anger, so a calm Warden's beat
     * stays in its chest and a furious one shakes the board.
     */
    private static final double VEIN_LIFT = 0.16;
    /** How quickly the drawn anger follows the polled anger. The poll is once a second, so smooth it. */
    private static final double ANGER_TAU_MILLIS = 900;
    /** Beats remembered. At ten ticks a beat a lub-dub lasts under a second, so four is plenty. */
    private static final int MAX_BEATS = 4;

    // ---- Tendrils -------------------------------------------------------
    /** Vanilla's tendril twitch is 10 ticks, so 500ms. */
    private static final double TENDRIL_MILLIS = 500;
    private static final double TENDRIL_FLICKER_MILLIS = 70;
    private static final double TENDRIL_RADIUS = 0.30;
    /** Where the two tendrils sit: near the top, a quarter in from each side. */
    private static final double TENDRIL_X_LEFT = 0.25;
    private static final double TENDRIL_X_RIGHT = 0.75;
    private static final double TENDRIL_Y = 0.0;

    // ---- Sonic boom -----------------------------------------------------
    /** 34 ticks from the start of the attack to the blast. */
    public static final long BOOM_CHARGE_MILLIS = 1700;
    /** From the blast to the board being back to normal. */
    public static final long BOOM_BLAST_MILLIS = 900;
    public static final long BOOM_TOTAL_MILLIS = BOOM_CHARGE_MILLIS + BOOM_BLAST_MILLIS;
    /** How much of the wash the charge drains away, at the edges, by the end of the charge. */
    private static final double BOOM_DRAIN = 0.85;
    /** The flash at the moment of the blast, and how fast it falls off. */
    private static final double BOOM_FLASH_MILLIS = 320;
    /** Shock rings: how many, how far apart they leave, how fast they go and how thick they are. */
    private static final int BOOM_RINGS = 3;
    private static final long BOOM_RING_GAP_MILLIS = 110;
    private static final double BOOM_RING_SPEED = 2.8;
    private static final double BOOM_RING_WIDTH = 0.14;
    private static final double BOOM_RING_REACH = 1.7;

    private final int priority;
    private final Pattern wash;

    private volatile boolean active = false;
    private volatile long activatedAtMillis = 0;
    private volatile RGBColor washColor;
    private volatile RGBColor glintColor;
    private volatile RGBColor heartColor;
    private volatile RGBColor boomColor;
    private volatile int suppressionFloor = 0;

    private volatile double targetAnger = 0;
    private double anger = 0;
    private long lastRenderMillis = Long.MIN_VALUE;

    private final long[] beatAt = new long[MAX_BEATS];
    private int nextBeat = 0;
    private volatile long tendrilAt = Long.MIN_VALUE;
    private volatile long boomAt = Long.MIN_VALUE;

    /**
     * @param wash the presence wash, normally
     *             {@code ShimmerTwinklePattern.wardenPresence}. Rendered in
     *             {@code washColor} with {@code glintColor} as its accent.
     */
    public WardenEffect(int priority, Pattern wash, RGBColor washColor, RGBColor glintColor,
                        RGBColor heartColor, RGBColor boomColor) {
        this.priority = priority;
        this.wash = wash;
        this.washColor = washColor;
        this.glintColor = glintColor;
        this.heartColor = heartColor;
        this.boomColor = boomColor;
        clearBeats();
    }

    // ---- Driven by the event layer -------------------------------------

    /** A Warden is in range, or none is. Leaving range also forgets everything in flight. */
    public void setActive(boolean nowActive, long nowMillis) {
        if (nowActive && !active) {
            activatedAtMillis = nowMillis;
            lastRenderMillis = Long.MIN_VALUE;
        }
        if (!nowActive) {
            clearBeats();
            tendrilAt = Long.MIN_VALUE;
            boomAt = Long.MIN_VALUE;
            targetAnger = 0;
        }
        active = nowActive;
    }

    /**
     * How angry the nearest Warden is, 0 calm to 1 furious. That's vanilla's
     * client anger level over {@code AngerLevel.ANGRY}'s threshold of 80,
     * which is the same scale vanilla uses to set the heartbeat rate.
     */
    public void setAnger(double anger) {
        this.targetAnger = Math.max(0, Math.min(1, anger));
    }

    /** The heart beat. Call on the tick the Warden's heartbeat sound plays. */
    public void beat(long nowMillis) {
        beatAt[nextBeat] = nowMillis;
        nextBeat = (nextBeat + 1) % MAX_BEATS;
    }

    /** The tendrils twitched: the Warden heard a vibration. */
    public void tendrils(long nowMillis) {
        tendrilAt = nowMillis;
    }

    /**
     * A sonic boom started charging.
     *
     * @param startedAtMillis when the charge began, which can be a little
     *                        before now when it's noticed a tick late, so the
     *                        blast still lands on the sound
     */
    public void sonicBoom(long startedAtMillis) {
        boomAt = startedAtMillis;
    }

    public void setColors(RGBColor wash, RGBColor glint, RGBColor heart, RGBColor boom) {
        this.washColor = wash;
        this.glintColor = glint;
        this.heartColor = heart;
        this.boomColor = boom;
    }

    /** Tier 3 flashes below this are held off while a sonic boom runs. */
    public void setSuppressionFloor(int floor) {
        this.suppressionFloor = floor;
    }

    private void clearBeats() {
        for (int i = 0; i < MAX_BEATS; i++) beatAt[i] = Long.MIN_VALUE;
    }

    private boolean booming(long nowMillis) {
        long t = nowMillis - boomAt;
        return boomAt != Long.MIN_VALUE && t >= 0 && t < BOOM_TOTAL_MILLIS;
    }

    // ---- EffectController -----------------------------------------------

    @Override
    public String id() {
        return "warden_active";
    }

    @Override
    public EffectTier tier() {
        return EffectTier.TIER1_OPAQUE_BASE;
    }

    @Override
    public int priority() {
        return priority;
    }

    @Override
    public boolean isActive(long nowMillis) {
        return active;
    }

    /** The Warden is a whole scene. The moon stands down; survival warnings still draw. */
    @Override
    public boolean suppressesAmbientOverlays(long nowMillis) {
        return active;
    }

    @Override
    public int tier3SuppressionFloor(long nowMillis) {
        return active && booming(nowMillis) ? suppressionFloor : 0;
    }

    @Override
    public Map<KeyGrid.LedRef, LayerPixel> render(KeyGrid grid, long nowMillis) {
        if (!active) return Map.of();

        // Anger eases toward the polled value. Snapped on the first frame, so
        // a Warden that is already furious when it walks into range doesn't
        // spend a second pretending to be calm.
        if (lastRenderMillis == Long.MIN_VALUE || nowMillis < lastRenderMillis) {
            anger = targetAnger;
        } else {
            double dt = nowMillis - lastRenderMillis;
            anger += (targetAnger - anger) * (1 - Math.exp(-dt / ANGER_TAU_MILLIS));
        }
        lastRenderMillis = nowMillis;

        PatternContext ctx = new PatternContext(grid, null, washColor, glintColor, 0, PatternParams.EMPTY);
        Map<KeyGrid.LedRef, LayerPixel> washPixels = wash.render(ctx, nowMillis - activatedAtMillis);

        // ---- Where the sonic boom is, if there is one ----
        long boomT = booming(nowMillis) ? nowMillis - boomAt : -1;
        double charge = boomT >= 0 ? Math.min(1.0, boomT / (double) BOOM_CHARGE_MILLIS) : 0;
        double blastT = boomT >= BOOM_CHARGE_MILLIS ? boomT - BOOM_CHARGE_MILLIS : -1;
        // The heart is drowned out while the boom builds, and comes back as it clears.
        double heartScale = boomT < 0 ? 1.0
                : blastT < 0 ? 1.0 - charge
                : Math.min(1.0, blastT / (double) BOOM_BLAST_MILLIS);

        double beatLevel = beatLevel(nowMillis) * heartScale;
        double radius = CALM_RADIUS + (ANGRY_RADIUS - CALM_RADIUS) * anger;
        // Starts high enough that even a calm beat outshines the glints in the
        // wash. Lower, and a calm heart read as one more glint.
        double heartPeak = 0.8 + 0.2 * anger;
        RGBColor heartNow = heartColor.lerp(boomColor, 0.35 * anger);
        double veinLift = VEIN_LIFT * (0.35 + 0.65 * anger) * beatLevel;

        double tendrilAge = tendrilAt == Long.MIN_VALUE ? -1 : nowMillis - tendrilAt;
        double tendrilLevel = 0;
        if (tendrilAge >= 0 && tendrilAge < TENDRIL_MILLIS) {
            double fade = Math.pow(1 - tendrilAge / TENDRIL_MILLIS, 1.5);
            double flicker = 0.7 + 0.3 * Math.cos(tendrilAge / TENDRIL_FLICKER_MILLIS * 2 * Math.PI);
            tendrilLevel = fade * flicker;
        }
        RGBColor tendrilColor = heartColor.lightened(0.3);

        RGBColor chargeColor = heartColor.lerp(boomColor, charge);
        // Tightens as it builds but never below about a key and a half across.
        // The middle of a board usually falls between keys, so a core much
        // smaller than that lights nothing at all, and the charge vanished in
        // the last moment before the blast, the one moment it most needs to be
        // seen.
        double chargeRadius = 0.30 + 0.35 * (1 - charge);
        // The flicker quickens from 4Hz to 14Hz as the charge peaks.
        double chargeFlicker = boomT >= 0 && blastT < 0
                ? 0.8 + 0.2 * Math.sin(boomT / 1000.0 * 2 * Math.PI * (4 + 10 * charge))
                : 0;
        double flash = blastT >= 0 ? Math.exp(-blastT / BOOM_FLASH_MILLIS) : 0;

        double aspect = grid.aspectRatio();
        if (aspect <= 0) aspect = 1.0;

        LightBudget budget = new LightBudget();
        for (KeyGrid.LedPosition key : grid.allKeys()) {
            KeyGrid.LedRef ref = key.ref();
            // Distance from the middle in board heights, x stretched back to
            // its real width, so the glow is round and not a flat ellipse.
            double dist = Math.hypot((key.x() - 0.5) / aspect, key.y() - 0.5);

            // The wash, drained from the edges inward while a boom charges,
            // and filling back in as the blast clears.
            double washScale = 1.0;
            if (boomT >= 0) {
                double reach = Math.min(1.0, dist / 0.35);
                washScale = blastT < 0
                        ? 1.0 - BOOM_DRAIN * charge * reach
                        : 1.0 - BOOM_DRAIN * reach * (1 - Math.min(1.0, blastT / (double) BOOM_BLAST_MILLIS));
            }
            LayerPixel w = washPixels.get(ref);
            if (w != null) budget.add(ref, w.color(), w.alpha() * washScale);

            // The heart.
            double falloff = Math.exp(-(dist / radius) * (dist / radius));
            budget.add(ref, heartNow, heartPeak * falloff * (RESTING_GLOW * heartScale + beatLevel));
            budget.add(ref, heartNow, veinLift * washScale);

            // The tendrils.
            if (tendrilLevel > 0) {
                double t = Math.max(spot(key, TENDRIL_X_LEFT, aspect), spot(key, TENDRIL_X_RIGHT, aspect));
                budget.add(ref, tendrilColor, tendrilLevel * t);
            }

            // The sonic boom.
            if (boomT >= 0 && blastT < 0) {
                double core = Math.exp(-(dist / chargeRadius) * (dist / chargeRadius));
                budget.add(ref, chargeColor, (0.15 + 0.85 * Math.pow(charge, 1.3)) * chargeFlicker * core * 1.3);
            } else if (blastT >= 0) {
                budget.add(ref, boomColor, flash * 0.9);
                budget.add(ref, boomColor, rings(dist, blastT));
            }
        }
        return budget.resolve();
    }

    /** Strength of the heartbeat right now: every remembered lub, each with its dub. */
    private double beatLevel(long nowMillis) {
        double level = 0;
        for (int i = 0; i < MAX_BEATS; i++) {
            if (beatAt[i] == Long.MIN_VALUE) continue;
            double age = nowMillis - beatAt[i];
            if (age < 0) continue;
            level = Math.max(level, thump(age) + DUB_STRENGTH * thump(age - DUB_DELAY_MILLIS));
        }
        return Math.min(1.0, level);
    }

    /** One thump: a fast rise, then an exponential fall. */
    private static double thump(double age) {
        if (age < 0) return 0;
        if (age < ATTACK_MILLIS) return age / ATTACK_MILLIS;
        return Math.exp(-(age - ATTACK_MILLIS) / DECAY_MILLIS);
    }

    /** A soft round spot at the top of the board. */
    private static double spot(KeyGrid.LedPosition key, double x, double aspect) {
        double d = Math.hypot((key.x() - x) / aspect, key.y() - TENDRIL_Y);
        return Math.exp(-(d / TENDRIL_RADIUS) * (d / TENDRIL_RADIUS));
    }

    /** The shock rings, each leaving the middle a moment after the last and thinning as it goes. */
    private static double rings(double dist, double blastT) {
        double strength = 0;
        for (int i = 0; i < BOOM_RINGS; i++) {
            double age = blastT - i * BOOM_RING_GAP_MILLIS;
            if (age < 0) continue;
            double r = age / 1000.0 * BOOM_RING_SPEED;
            if (r > BOOM_RING_REACH + BOOM_RING_WIDTH) continue;
            double life = 1 - r / BOOM_RING_REACH;
            if (life <= 0) continue;
            double offset = (dist - r) / BOOM_RING_WIDTH;
            strength = Math.max(strength, Math.exp(-offset * offset) * life * (1 - 0.2 * i));
        }
        return strength;
    }
}
