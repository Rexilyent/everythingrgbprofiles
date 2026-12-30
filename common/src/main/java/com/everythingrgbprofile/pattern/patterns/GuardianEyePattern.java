package com.everythingrgbprofile.pattern.patterns;

import com.everythingrgbprofile.color.RGBColor;
import com.everythingrgbprofile.keymap.KeyGrid;
import com.everythingrgbprofile.pattern.LayerPixel;
import com.everythingrgbprofile.pattern.LightBudget;
import com.everythingrgbprofile.pattern.Pattern;
import com.everythingrgbprofile.pattern.PatternContext;

import java.util.Map;

/**
 * The Elder Guardian, whole and side-on: a spiked block of a fish with one big
 * eye in its face, sweeping its tail and charging a laser out in front of it.
 *
 * <h2>Why it is the mob and not just the eye</h2>
 * An earlier version made the entire board the eye: a ring for the body, a
 * pupil in the middle, and unlit keys between them for the iris. Two problems.
 *
 * <p>It fell apart. The ring was about one key thick, so wherever it drifted
 * over a wide key or the hole beside Enter a piece of it went missing, and the
 * dark iris meant nothing joined what was left to the pupil.
 *
 * <p>And fixing that would have been worse, because a lone eyeball wandering
 * around a keyboard is Terraria's Moon Lord. So the eye here belongs to a
 * body. It never blinks and never looks around: it is fixed in the face, and
 * everything that moves is something an eyeball does not have.
 *
 * <h2>Solid, with soft edges</h2>
 * The body is filled, and the eye replaces the body's light instead of sitting
 * in a gap, so there are no unlit keys inside the silhouette. Every shape is
 * drawn as coverage that ramps over about a key rather than as an in-or-out
 * test, so drifting slides light from one key to the next instead of popping
 * keys on and off.
 *
 * <h2>Where it sits</h2>
 * Left of centre, facing right, always. That keeps the body on the unbroken
 * block of letter keys, puts the tail on the left edge, and leaves the laser
 * the rest of the board to cross. The laser is a line and not a ring closing
 * in, because a contracting ring is already the Warden's arrival. Its wind-up
 * is the real one: 60 ticks, synced to the client.
 */
public final class GuardianEyePattern implements Pattern {

    // Everything below is in key widths, measured from the body's centre with
    // x toward the face and y downward, unless it says otherwise.

    /** Where the body's centre sits, as a fraction of the board's width and height. */
    private static final double CENTER_X = 0.375;
    private static final double CENTER_Y = 0.545;

    /**
     * Board width the horizontal sizes were drawn for, and how far they may
     * shrink on a narrower one. Height never scales: every board has about the
     * same number of rows.
     */
    private static final double FULL_WIDTH_KEYS = 20.0;
    private static final double MIN_WIDTH_SCALE = 0.7;

    /** Half-size and corner radius. Four rows tall, blocky on purpose: it is a Minecraft mob. */
    private static final double BODY_HALF_WIDTH = 3.6;
    private static final double BODY_HALF_HEIGHT = 1.95;
    private static final double BODY_CORNER = 1.3;

    /** The eye, set toward the face. Two rows tall and three or four keys across. */
    private static final double EYE_X = 1.35;
    private static final double EYE_HALF_WIDTH = 1.75;
    private static final double EYE_HALF_HEIGHT = 1.0;

    /**
     * Spines: root x, root y, then the direction they point. Fixed to the body
     * rather than turning around it, because the board only has a row to spare
     * above and below, and a rotating crown keeps aiming its spines at rows
     * that do not exist.
     */
    private static final double[][] SPINES = {
            {-2.6, -1.4, -0.45, -1}, {0.0, -1.4, 0, -1}, {2.6, -1.4, 0.45, -1},
            {-2.6, 1.4, -0.45, 1}, {2.6, 1.4, 0.45, 1},
    };
    private static final double SPINE_LENGTH = 1.9;
    private static final double SPINE_HALF_THICKNESS = 0.42;

    /** The tail: how far it trails, its thickness root to tip, and how far the tip sweeps. */
    private static final double TAIL_LENGTH = 4.6;
    private static final double TAIL_ROOT_HALF = 0.85;
    private static final double TAIL_TIP_HALF = 0.4;
    private static final double TAIL_SWEEP = 1.35;
    /** Extra half-height of the fin on the last stretch of it. */
    private static final double TAIL_FIN = 0.55;
    /** Sweeps per second, swimming and hovering. It works for its speed. */
    private static final double TAIL_HZ_SWIMMING = 0.85;
    private static final double TAIL_HZ_HOVERING = 0.3;

    /** Beam half-thickness at the first flicker and at full charge. */
    private static final double BEAM_HALF_THICKNESS = 0.7;
    private static final double BEAM_HALF_THICKNESS_CHARGED = 1.5;

    /** The water it hovers in. Two unrelated sines, so it shimmers rather than breathes. */
    private static final double CAUSTIC_BASE = 0.07;
    private static final double CAUSTIC_DEPTH = 0.065;

    /**
     * How far it wanders while swimming. Small: it is alive in the water, not
     * a map of where the mob is. It settles to a bob while hovering and nearly
     * stops to aim, which is part of the tell.
     */
    private static final double DRIFT_X = 1.1;
    private static final double DRIFT_Y = 0.3;
    private static final double DRIFT_HOVERING_SHARE = 0.4;
    private static final double DRIFT_AT_FULL_CHARGE = 0.2;
    /**
     * Seconds for the drift to settle toward a new size. Without it the body
     * would jump when a beam fires, because the charge drops straight to zero.
     */
    private static final double DRIFT_EASE_SECONDS = 0.8;

    private volatile double spikes = 1.0;
    private volatile double charge = 0;
    private volatile double flash = 0;
    private volatile double curse = 0;
    private volatile double glow = 1.0;

    // Render-thread only.
    private double shownDrift = 0;
    /** Accumulated rather than derived from the clock, so a change of tail speed cannot make it jump. */
    private double tailPhase = 0;
    private long lastRenderMillis = Long.MIN_VALUE;

    /** @param spikes 0 retracted and swimming, 1 fully out and hovering */
    public void setBody(double spikes, double glow) {
        this.spikes = Math.max(0, Math.min(1, spikes));
        this.glow = Math.max(0, glow);
    }

    /**
     * @param charge 0 to 1 across the wind-up
     * @param flash  0 to 1, the moment the beam lands, decayed by the caller
     */
    public void setBeam(double charge, double flash) {
        this.charge = Math.max(0, Math.min(1, charge));
        this.flash = Math.max(0, Math.min(1, flash));
    }

    /**
     * How cursed you are, 0 to 1.
     *
     * <p>Mining Fatigue does not change the picture, it changes its rhythm:
     * the water stops shimmering and starts heaving. Slower and deeper is what
     * "heavy" looks like in one number, and it costs nothing to read from
     * across the room, which a colour shift alone does not.
     */
    public void setCurse(double curse) {
        this.curse = Math.max(0, Math.min(1, curse));
    }

    @Override
    public Map<KeyGrid.LedRef, LayerPixel> render(PatternContext ctx, long elapsedMillis) {
        // One read each, so a setter landing mid-frame cannot tear the drawing.
        double spikes = this.spikes, charge = this.charge, flash = this.flash;
        double curse = this.curse, glow = this.glow;

        double seconds = elapsedMillis / 1000.0;
        KeyGrid grid = ctx.grid();
        double keyWidth = grid.keyWidthNormalised();
        double widthKeys = 1.0 / keyWidth;
        double heightKeys = Math.max(0.05, grid.aspectRatio()) / keyWidth;
        double sx = Math.max(MIN_WIDTH_SCALE, Math.min(1.0, widthKeys / FULL_WIDTH_KEYS));

        // --- motion --------------------------------------------------------
        double wantedDrift = (DRIFT_HOVERING_SHARE + (1 - DRIFT_HOVERING_SHARE) * (1 - spikes))
                * (1 - (1 - DRIFT_AT_FULL_CHARGE) * charge);
        if (lastRenderMillis == Long.MIN_VALUE || elapsedMillis < lastRenderMillis) {
            shownDrift = wantedDrift;
        } else {
            double dt = Math.min(0.25, (elapsedMillis - lastRenderMillis) / 1000.0);
            shownDrift += (wantedDrift - shownDrift) * (1 - Math.exp(-dt / DRIFT_EASE_SECONDS));
            double hz = TAIL_HZ_SWIMMING + (TAIL_HZ_HOVERING - TAIL_HZ_SWIMMING) * spikes;
            tailPhase = (tailPhase + 2 * Math.PI * hz * dt) % (2 * Math.PI);
        }
        lastRenderMillis = elapsedMillis;
        // Two sines per axis on unrelated periods, which wanders instead of
        // tracing the same figure-eight forever.
        double cx = CENTER_X * widthKeys + DRIFT_X * sx * shownDrift
                * (0.75 * Math.sin(2 * Math.PI * seconds / 14.0) + 0.25 * Math.sin(2 * Math.PI * seconds / 5.3 + 1.1));
        double cy = CENTER_Y * heightKeys + DRIFT_Y * shownDrift
                * (0.7 * Math.sin(2 * Math.PI * seconds / 6.1 + 0.4) + 0.3 * Math.sin(2 * Math.PI * seconds / 2.9));

        RGBColor water = ctx.baseColor();
        // Already run toward the beam colour by the effect as the charge
        // climbs; see ElderGuardianEffect.
        RGBColor eye = ctx.resolvedAccentColor();

        // Cursed water heaves: half the rate, twice the depth.
        double causticHz = 0.19 - 0.11 * curse;
        double causticDepth = CAUSTIC_DEPTH * (1 + 1.8 * curse);

        // The beam outlives the charge by the length of the flash, so the shot
        // leaves along the line it was aimed down. Squared so the first second
        // of the wind-up is a flicker at the eye and the last is a bar.
        double beam = Math.max(charge * charge, flash);
        double beamHalf = BEAM_HALF_THICKNESS + (BEAM_HALF_THICKNESS_CHARGED - BEAM_HALF_THICKNESS) * beam;
        double beamStart = (EYE_X + EYE_HALF_WIDTH * 0.5) * sx;
        double beamReach = beam * (widthKeys + 1 - cx - beamStart);

        LightBudget budget = new LightBudget();
        for (KeyGrid.LedPosition key : grid.allKeys()) {
            double x = key.x() * widthKeys - cx;
            double y = key.y() * heightKeys - cy;

            double body = coverage(roundedBox(x, y, BODY_HALF_WIDTH * sx, BODY_HALF_HEIGHT, BODY_CORNER));
            double tail = tail(x, y, sx);
            double spines = spikes > 0.01 ? spines(x, y, sx, spikes) : 0;
            double iris = coverage(roundedBox(x - EYE_X * sx, y,
                    EYE_HALF_WIDTH * sx, EYE_HALF_HEIGHT, EYE_HALF_HEIGHT * 0.8));
            double laser = beam > 0.01 ? laser(x - beamStart, y, beamReach, beamHalf) * beam : 0;

            // Each layer hides what is behind it by taking its share of the
            // key. LightBudget only adds, so without this the amber eye would
            // go green over the teal body and the beam would go blue.
            double solid = Math.max(body, Math.max(tail, spines));
            double front = 1 - Math.max(iris, laser);

            double caustic = CAUSTIC_BASE + causticDepth * (0.5 + 0.5 * Math.sin(
                    2 * Math.PI * causticHz * seconds + key.x() * 3.0 + key.y() * 1.4))
                    * (0.6 + 0.4 * Math.sin(2 * Math.PI * causticHz * 0.61 * seconds - key.x() * 1.7));
            budget.add(key.ref(), water, caustic * (1 - solid) * front * glow);

            // Lit from above like everything underwater. The body stays under
            // the spines and the eye, so both stand off it.
            double shade = 0.78 - 0.13 * Math.max(-1, Math.min(1, y / BODY_HALF_HEIGHT));
            double hide = Math.max(body * shade, Math.max(tail * 0.62, spines * 1.25));
            budget.add(key.ref(), water, hide * front * glow);

            // Hottest in the middle, and hotter all over as it locks on.
            double centre = Math.max(0, 1 - Math.hypot((x - EYE_X * sx) / (EYE_HALF_WIDTH * sx), y / 1.6));
            budget.add(key.ref(), eye, iris * (1 - laser) * (0.8 + 0.3 * centre) * (1 + 0.5 * charge) * glow);
            budget.add(key.ref(), eye, laser * 1.1 * glow);

            // The beam landing lights the water, not the Guardian. A wash over
            // everything would erase the shape at the loudest moment there is.
            if (flash > 0.001) {
                budget.add(key.ref(), eye, flash * 0.55 * (1 - solid) * front);
            }
        }
        return budget.resolve();
    }

    /** Signed distance to edge, in keys, turned into how much of a key is covered. */
    private static double coverage(double distance) {
        return Math.max(0, Math.min(1, 0.5 - distance));
    }

    private static double roundedBox(double x, double y, double halfWidth, double halfHeight, double corner) {
        double qx = Math.abs(x) - halfWidth + corner;
        double qy = Math.abs(y) - halfHeight + corner;
        return Math.hypot(Math.max(qx, 0), Math.max(qy, 0)) + Math.min(Math.max(qx, qy), 0) - corner;
    }

    /** A wave travelling down the tail, wider toward the tip, with a fin on the end. */
    private double tail(double x, double y, double sx) {
        // Starts inside the body so there is never a seam between the two.
        double root = -(BODY_HALF_WIDTH - 0.8) * sx;
        double along = (root - x) / ((TAIL_LENGTH + 0.8) * sx);
        if (along < 0 || along > 1.15) return 0;
        double t = Math.min(1, along);
        double middle = TAIL_SWEEP * t * Math.sin(tailPhase - 2.2 * t);
        double half = TAIL_ROOT_HALF + (TAIL_TIP_HALF - TAIL_ROOT_HALF) * t
                + TAIL_FIN * Math.max(0, (t - 0.7) / 0.3);
        double tip = Math.max(0, Math.min(1, (1.15 - along) / 0.15));
        return coverage(Math.abs(y - middle) - half) * tip;
    }

    private static double spines(double x, double y, double sx, double out) {
        double best = 0;
        for (double[] s : SPINES) {
            double norm = Math.hypot(s[2], s[3]);
            double ux = s[2] / norm, uy = s[3] / norm;
            double px = x - s[0] * sx, py = y - s[1];
            double along = px * ux + py * uy;
            double length = SPINE_LENGTH * out;
            double nearest = Math.max(0, Math.min(length, along));
            double d = Math.hypot(px - ux * nearest, py - uy * nearest);
            best = Math.max(best, coverage(d - SPINE_HALF_THICKNESS));
        }
        return best * out;
    }

    /** Forward of the eye only. Dims a little with distance, so it reads as leaving the eye. */
    private static double laser(double x, double y, double reach, double half) {
        if (x < 0 || x > reach) return 0;
        double tip = Math.min(1, reach - x);
        double across = Math.max(0, 1 - Math.abs(y) / half);
        return Math.min(1, across * 1.5) * tip * (1 - 0.35 * x / Math.max(1e-6, reach));
    }
}
