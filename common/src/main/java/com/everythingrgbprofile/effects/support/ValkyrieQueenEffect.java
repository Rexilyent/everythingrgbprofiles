package com.everythingrgbprofile.effects.support;

import com.everythingrgbprofile.color.ColorPalette;
import com.everythingrgbprofile.color.RGBColor;
import com.everythingrgbprofile.keymap.KeyGrid;
import com.everythingrgbprofile.pattern.LayerPixel;
import com.everythingrgbprofile.pattern.PatternContext;
import com.everythingrgbprofile.pattern.PatternParams;
import com.everythingrgbprofile.pattern.patterns.ValkyrieQueenPattern;
import com.everythingrgbprofile.priority.EffectController;
import com.everythingrgbprofile.priority.EffectTier;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The Aether's Valkyrie Queen, face to face across the whole board.
 *
 * <p>Unlike {@link SliderEffect} this is not a map of her room. Position is
 * still read, but only for what it says she is <i>doing</i>: a burst of speed is
 * a teleport, height is a jump, falling forward is a lunge. Health is vanilla
 * and synced, whether the fight is on comes from vanilla's boss overlay, and
 * nothing from the Aether is imported. See {@link ValkyrieQueenPattern} for the
 * drawing, and for why the map went.
 *
 * <h2>The fight, as the client sees it</h2>
 * <ul>
 *   <li><b>The fight starting</b> — a boss bar with music, as for the other
 *       two. Movement is no evidence here, unlike for them: she strolls about
 *       her room before anyone has challenged her. What does count is a
 *       teleport or a thunder crystal, because she only does either with a
 *       target, and she only takes a target once the fight is on. That covers
 *       watching someone else's fight, where the bar is never sent to you.</li>
 *   <li><b>Teleports</b> — every 450 ticks or so she vanishes and reappears
 *       seven blocks from her target. The client eases a mob's position toward
 *       where the server put it over a few ticks, so a teleport arrives as a
 *       short burst of speed no walk, jump or lunge of hers comes near. It
 *       starts when the speed goes past that and ends when it drops back.</li>
 *   <li><b>The lunge</b> — at the top of a jump she drops onto her target,
 *       falling while moving toward them. Nearly every jump she makes in a
 *       fight ends this way, because the lunge takes over whenever she passes
 *       the top of one within sixteen blocks of her target. Read as exactly
 *       that: off the floor, falling, and moving across it.</li>
 *   <li><b>Thunder crystals</b> — ordinary entities. A crystal turns into
 *       lightning 300 ticks after it was thrown, counted here from when it was
 *       first seen. Hitting one knocks it back faster than it can fly on its
 *       own, which is how a strike is recognised, and shortens its life by an
 *       amount the client cannot see; see the pattern for what is drawn
 *       then.</li>
 *   <li><b>Lightning</b> — vanilla lightning bolts. Only one landing where a
 *       crystal was just seen is hers; anything else is weather.</li>
 *   <li><b>Sword swings</b> — the vanilla arm swing, which the event layer
 *       reports through {@link #swung}.</li>
 * </ul>
 */
public final class ValkyrieQueenEffect implements EffectController {

    /** One thunder crystal in flight, in world coordinates. */
    public record Crystal(int id, double x, double z) {
    }

    /** One lightning bolt, in world coordinates. */
    public record Bolt(int id, double x, double z) {
    }

    /** How near a crystal's last position a bolt has to land to have come from it. */
    private static final double BOLT_MATCH_BLOCKS = 4.0;
    /** How long a crystal that has gone is remembered for its bolt to turn up. */
    private static final long CRYSTAL_MEMORY_MILLIS = 1000;
    /** Height the lift is measured against: about the top of one of her jumps. */
    private static final double LIFT_REACH_BLOCKS = 3.0;

    /**
     * Horizontal blocks per second above which she is teleporting. Her
     * quickest movement of her own is the lunge at 0.3 blocks a tick, six a
     * second; a seven-block teleport eased over three ticks is well over forty.
     */
    private static final double TELEPORT_SPEED = 20.0;
    /** Further than any teleport of hers can take her in one sample: a reset or a command. */
    private static final double JUMP_BLOCKS = 40.0;
    /** Falling faster than this, in blocks per second, while moving across the floor, is a lunge. */
    private static final double LUNGE_FALL_SPEED = 2.5;
    private static final double LUNGE_ACROSS_SPEED = 2.5;
    /** Vertical speed that counts as being in the air, even before the floor under her is known. */
    private static final double AIRBORNE_CLIMB_SPEED = 1.5;
    private static final double VERTICAL_SMOOTHING_SECONDS = 0.12;
    /**
     * Horizontal blocks per second above which a crystal has been hit. It
     * cannot fly faster than about four on its own — it gains 0.02 blocks a
     * tick toward its target and keeps nine tenths of its speed — and a hit
     * sends it off at 0.15 blocks a tick plus an eighth of the damage, so a
     * seven-damage sword swing knocks it away at twenty. A bare hand can land
     * under the line and go unseen, which costs nothing worse than the fuse
     * running on as if it had not been hit.
     */
    private static final double CRYSTAL_STRUCK_SPEED = 6.0;
    /**
     * How long a teleport or a crystal counts as the fight being on without a
     * boss bar. Each comes round every 21 or 22 seconds, on its own clock.
     */
    private static final long EVIDENCE_MEANS_AWAKE_MILLIS = 25000;
    /** As for the Slider: vanilla's hurt immunity already spaces real hits at least this far apart. */
    private static final long MIN_HIT_GAP_MILLIS = 500;
    /** How long the board holds after her defeat before the fade starts, so the ring reaches the ends of the board. */
    private static final long DEFEAT_HOLD_MILLIS = 2400;
    private static final double SMOOTHING = 0.10;

    private final int priority;
    private final ValkyrieQueenPattern queen = new ValkyrieQueenPattern();

    private volatile boolean present = false;
    private volatile long changedAtMillis = Long.MIN_VALUE;
    private volatile double presenceAtChange = 0;
    private volatile double fadeInSeconds = 0.5;
    private volatile double fadeOutSeconds = 1.5;

    private volatile RGBColor silverColor = ColorPalette.VALKYRIE_QUEEN_SILVER;
    private volatile RGBColor goldColor = ColorPalette.VALKYRIE_QUEEN_GOLD;
    private volatile RGBColor lightningColor = ColorPalette.VALKYRIE_QUEEN_LIGHTNING;

    // Everything below is only ever touched on the SDK worker thread, as in
    // SliderEffect.
    private boolean tracking = false;
    private double floorY;
    private double curX, curY, curZ;
    private long curAtMillis;
    private double health = 1.0;
    private boolean awake = false;
    private double acrossSpeed = 0;
    private double climbSpeed = 0;
    private boolean teleporting = false;
    private long lastEvidenceAtMillis = Long.MIN_VALUE;
    private long lastHitAtMillis = Long.MIN_VALUE;
    private long defeatedAtMillis = Long.MIN_VALUE;

    private double shownIgnition = 0;
    private double shownLift = 0;
    private double shownDive = 0;

    /** What is known about one crystal, kept a moment after it goes so its bolt can be matched to it. */
    private static final class Tracked {
        final int slot;
        /** When it was first seen, or {@code Long.MIN_VALUE} for one already flying when she was found. */
        final long bornAt;
        double x, z;
        long seenAt;
        boolean struck;
        boolean flying = true;

        Tracked(int slot, long bornAt) {
            this.slot = slot;
            this.bornAt = bornAt;
        }
    }

    private final Map<Integer, Tracked> crystals = new HashMap<>();
    private boolean crystalsSeeded = false;
    private final Set<Integer> knownBolts = new HashSet<>();

    public ValkyrieQueenEffect(int priority) {
        this.priority = priority;
    }

    public void setColors(RGBColor silver, RGBColor gold, RGBColor lightning) {
        this.silverColor = silver;
        this.goldColor = gold;
        this.lightningColor = lightning;
    }

    public void setFadeTimes(double fadeInSeconds, double fadeOutSeconds) {
        this.fadeInSeconds = Math.max(0.05, fadeInSeconds);
        this.fadeOutSeconds = Math.max(0.05, fadeOutSeconds);
    }

    /**
     * One sighting of a living Valkyrie Queen.
     *
     * @param y         her feet, which is what her height off the floor is measured from
     * @param bossMusic whether a boss bar that plays music is on screen
     */
    public void setQueen(double x, double y, double z,
                         double healthFraction, boolean bossMusic, long nowMillis) {
        double newHealth = Math.max(0, Math.min(1, healthFraction));
        if (!tracking) {
            tracking = true;
            floorY = y;
            curX = x;
            curY = y;
            curZ = z;
            curAtMillis = nowMillis;
            acrossSpeed = climbSpeed = 0;
            teleporting = false;
            lastEvidenceAtMillis = Long.MIN_VALUE;
            lastHitAtMillis = Long.MIN_VALUE;
            health = newHealth;
            awake = bossMusic;
            shownIgnition = awake ? 1 : 0;
            shownLift = shownDive = 0;
            crystals.clear();
            crystalsSeeded = false;
            knownBolts.clear();
            queen.reset();
        } else {
            track(x, y, z, nowMillis);
        }

        if (defeatedAtMillis != Long.MIN_VALUE) {
            defeatedAtMillis = Long.MIN_VALUE;
            queen.restore();
        }
        if (y < floorY) floorY = y;

        boolean nowAwake = bossMusic
                || (lastEvidenceAtMillis != Long.MIN_VALUE
                && nowMillis - lastEvidenceAtMillis < EVIDENCE_MEANS_AWAKE_MILLIS);
        if (nowAwake && !awake) queen.awaken(nowMillis);
        // The hit that starts the fight also restores her to full health, so
        // it never reads as damage here — health goes up, not down.
        if (nowAwake && newHealth < health - 1e-4
                && (lastHitAtMillis == Long.MIN_VALUE || nowMillis - lastHitAtMillis >= MIN_HIT_GAP_MILLIS)) {
            lastHitAtMillis = nowMillis;
            queen.hurt(nowMillis);
        }
        awake = nowAwake;
        health = newHealth;
        flip(true, nowMillis);
    }

    /** She swung her sword. She only swings at a target, so it also means the fight is on. */
    public void swung(long nowMillis) {
        if (!tracking || defeatedAtMillis != Long.MIN_VALUE) return;
        lastEvidenceAtMillis = nowMillis;
        queen.slash(nowMillis);
    }

    /**
     * The thunder crystals near her this tick. Each keeps the corner of the
     * board it was given for as long as it flies. More than there are corners
     * for and the extras go undrawn, though they are still tracked.
     */
    public void setCrystals(List<Crystal> flying, long nowMillis) {
        if (!tracking) return;
        for (Tracked t : crystals.values()) t.flying = false;
        for (Crystal c : flying) {
            Tracked t = crystals.get(c.id());
            if (t == null) {
                // The first batch after she is found only seeds the set, as
                // for the Sun Spirit's crystals: a crystal already in the air
                // has an age nobody saw start, and is drawn as unknown.
                t = new Tracked(freeSlot(), crystalsSeeded ? nowMillis : Long.MIN_VALUE);
                if (crystalsSeeded) lastEvidenceAtMillis = nowMillis;
                crystals.put(c.id(), t);
            } else if (!t.struck && nowMillis > t.seenAt) {
                double dt = (nowMillis - t.seenAt) / 1000.0;
                if (dt < 0.5 && Math.hypot(c.x() - t.x, c.z() - t.z) / dt > CRYSTAL_STRUCK_SPEED) {
                    t.struck = true;
                    if (t.slot >= 0) queen.struck(t.slot, nowMillis);
                }
            }
            t.x = c.x();
            t.z = c.z();
            t.seenAt = nowMillis;
            t.flying = true;
        }
        crystalsSeeded = true;
        crystals.values().removeIf(t -> !t.flying && nowMillis - t.seenAt > CRYSTAL_MEMORY_MILLIS);

        for (int i = 0; i < ValkyrieQueenPattern.CRYSTAL_SLOTS; i++) queen.clearCrystal(i);
        for (Tracked t : crystals.values()) {
            if (t.flying && t.slot >= 0) queen.setCrystal(t.slot, t.bornAt, t.struck);
        }
    }

    private int freeSlot() {
        for (int i = 0; i < ValkyrieQueenPattern.CRYSTAL_SLOTS; i++) {
            int slot = i;
            if (crystals.values().stream().noneMatch(t -> t.slot == slot)) return slot;
        }
        return -1;
    }

    /**
     * The lightning bolts near her this tick, after {@link #setCrystals} for
     * the same tick. A bolt id not seen before has just landed, and is hers if
     * it landed on one of her crystals. A storm over the dungeon is not, and
     * must neither draw nor count as the fight being on.
     */
    public void setBolts(List<Bolt> bolts, long nowMillis) {
        if (!tracking) return;
        Set<Integer> seen = new HashSet<>();
        for (Bolt b : bolts) {
            seen.add(b.id());
            if (knownBolts.contains(b.id())) continue;
            Tracked nearest = null;
            double best = BOLT_MATCH_BLOCKS;
            for (Tracked t : crystals.values()) {
                double d = Math.hypot(b.x() - t.x, b.z() - t.z);
                if (d <= best) {
                    best = d;
                    nearest = t;
                }
            }
            if (nearest == null) continue;
            lastEvidenceAtMillis = nowMillis;
            if (nearest.slot >= 0) queen.strike(nearest.slot, nowMillis);
        }
        knownBolts.clear();
        knownBolts.addAll(seen);
    }

    /** Her health reached zero. Gold opens out from her, and the board holds long enough for that to be seen. */
    public void setDefeated(long nowMillis) {
        if (defeatedAtMillis != Long.MIN_VALUE) return;
        defeatedAtMillis = nowMillis;
        queen.defeated(nowMillis);
        // Scheduled rather than started, exactly as SliderEffect#setDead.
        flip(false, nowMillis + DEFEAT_HOLD_MILLIS);
    }

    /** She is out of range. The board fades; the next Queen seen is found afresh. */
    public void setGone(long nowMillis) {
        flip(false, nowMillis);
        tracking = false;
    }

    /** Off immediately, for the world going away. */
    public void clear() {
        present = false;
        changedAtMillis = Long.MIN_VALUE;
        presenceAtChange = 0;
        tracking = false;
        defeatedAtMillis = Long.MIN_VALUE;
        queen.reset();
    }

    private void track(double x, double y, double z, long nowMillis) {
        double dt = (nowMillis - curAtMillis) / 1000.0;
        double across = Math.hypot(x - curX, z - curZ);
        double climbed = y - curY;
        curX = x;
        curY = y;
        curZ = z;
        if (dt <= 0) return;
        curAtMillis = nowMillis;

        // A gap in the samples, or a move no teleport of hers could make, is
        // not movement at all.
        boolean gap = dt > 0.5 || across > JUMP_BLOCKS;
        if (!gap && across / dt > TELEPORT_SPEED) {
            if (!teleporting) {
                teleporting = true;
                lastEvidenceAtMillis = nowMillis;
                queen.vanished(nowMillis);
            }
            acrossSpeed = climbSpeed = 0;
            return;
        }
        if (teleporting) {
            teleporting = false;
            queen.arrived(nowMillis);
            // She may have landed on a different level, and height is
            // measured from the floor she is on now.
            floorY = y;
            gap = true;
        }
        if (gap) {
            acrossSpeed = climbSpeed = 0;
            return;
        }
        double k = 1 - Math.exp(-dt / VERTICAL_SMOOTHING_SECONDS);
        acrossSpeed += (across / dt - acrossSpeed) * k;
        climbSpeed += (climbed / dt - climbSpeed) * k;
    }

    private double presence(long nowMillis) {
        if (changedAtMillis == Long.MIN_VALUE) return present ? 1 : 0;
        double elapsed = Math.max(0, (nowMillis - changedAtMillis) / 1000.0);
        return present
                ? Math.min(1.0, presenceAtChange + elapsed / fadeInSeconds)
                : Math.max(0.0, presenceAtChange - elapsed / fadeOutSeconds);
    }

    private void flip(boolean nowPresent, long nowMillis) {
        if (nowPresent == present && changedAtMillis != Long.MIN_VALUE) return;
        presenceAtChange = presence(nowMillis);
        changedAtMillis = nowMillis;
        present = nowPresent;
    }

    @Override
    public String id() {
        return "valkyrie_queen";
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
        return presence(nowMillis) > 0.004;
    }

    @Override
    public boolean suppressesAmbientOverlays(long nowMillis) {
        return presence(nowMillis) > 0.004;
    }

    @Override
    public double layerOpacity(long nowMillis) {
        return presence(nowMillis);
    }

    @Override
    public Map<KeyGrid.LedRef, LayerPixel> render(KeyGrid grid, long nowMillis) {
        if (presence(nowMillis) <= 0.004) return Map.of();

        double lift = Math.max(0, Math.min(1, (curY - floorY) / LIFT_REACH_BLOCKS));
        // Off the ground is not enough: she waits up on her throne, and steps
        // down off it, so before the fight height means nothing.
        boolean airborne = awake && !teleporting
                && (lift > 0.12 || Math.abs(climbSpeed) > AIRBORNE_CLIMB_SPEED);
        boolean lunging = airborne && climbSpeed < -LUNGE_FALL_SPEED && acrossSpeed > LUNGE_ACROSS_SPEED;
        shownIgnition += ((awake ? 1 : 0) - shownIgnition) * SMOOTHING;
        shownLift += ((airborne ? 1 : 0) - shownLift) * SMOOTHING * 2;
        shownDive += ((lunging ? 1 : 0) - shownDive) * SMOOTHING * 2.5;

        queen.setQueen(shownLift, shownDive, health, shownIgnition);
        queen.setLightningColor(lightningColor);

        PatternContext ctx = new PatternContext(grid, null, silverColor, goldColor, 0, PatternParams.EMPTY);
        return queen.render(ctx, nowMillis);
    }
}
