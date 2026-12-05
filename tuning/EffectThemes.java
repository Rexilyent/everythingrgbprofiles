import com.everythingrgbprofile.color.ColorPalette;
import com.everythingrgbprofile.effects.support.BurningEffect;
import com.everythingrgbprofile.effects.support.DrowningEffect;
import com.everythingrgbprofile.effects.support.HeartbeatEffect;
import com.everythingrgbprofile.effects.support.HungerGrowlEffect;
import com.everythingrgbprofile.effects.support.MomentaryFlashEffect;
import com.everythingrgbprofile.effects.support.NightIndicatorEffect;
import com.everythingrgbprofile.effects.support.RaidEffect;
import com.everythingrgbprofile.pattern.patterns.RaidHordePattern;
import com.everythingrgbprofile.effects.support.SustainedOverlayEffect;
import com.everythingrgbprofile.effects.support.TemperatureEdgeEffect;
import com.everythingrgbprofile.effects.support.ThirstDropsEffect;
import com.everythingrgbprofile.effects.support.WardenEffect;
import com.everythingrgbprofile.priority.EffectController;
import com.everythingrgbprofile.pattern.patterns.BloodDripPattern;
import com.everythingrgbprofile.pattern.patterns.DriftParticlePattern;
import com.everythingrgbprofile.pattern.patterns.LevelUpPattern;
import com.everythingrgbprofile.pattern.patterns.RainStreakPattern;
import com.everythingrgbprofile.pattern.patterns.ShimmerTwinklePattern;
import com.everythingrgbprofile.pattern.patterns.VanillaMenuPattern;
import com.everythingrgbprofile.priority.EffectTier;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/**
 * The non-boss effects, as things {@code ColorTuner} can select, colour and
 * export: the gameplay effects in {@link #all}, and the title-screen themes
 * in {@link #menus}, which the tuner lists under their own category.
 *
 * <p>Built on exactly the same machinery as {@link BossThemes}, because they
 * are the same kind of thing: an {@code EffectController} that has to be told
 * what state the game is in before it draws, plus colours that live in the
 * TOML config. Each theme here is the mod's real effect class, a script from
 * the progress slider to the calls the event layer makes, and its colour
 * slots with their config keys. Everything {@code BossThemes} says about
 * colours being read live rather than baked in applies unchanged.
 *
 * <p>What progress means differs per effect, and each status line says so:
 * how much air is gone for the water, how bad the burning is for the fire,
 * how far through the night for the moon. The ones with no state to be in —
 * rain, the blood, the sculk, every menu theme — ignore it.
 *
 * <h2>Overlays are drawn over a biome</h2>
 * Burning, drowning, rain and the moon are Tier 2 overlays: in game they are
 * always laid over whatever the base layer shows, and much of what makes each
 * one work is what it lets through. Over black, rain is a few dots and the
 * water's line is just where the colour stops. So {@link #isOverlay} marks
 * them, and the tuner draws them over a biome animated by its real pattern —
 * the last one selected, or black on request. See
 * {@code ColorTuner.backdropBiome}.
 *
 * <h2>Only the colours are live</h2>
 * Counts, intervals and thresholds — the number of raindrops, how often blood
 * drips, where the water starts to panic — are built from the shipped config
 * defaults, not read from the live config. The tuner tunes colour; those are
 * the values the effect looks like out of the box.
 *
 * <p>The mineshaft menu theme is not in {@link #menus}. It takes its ember and amethyst
 * colours once, when it is built, so the only way to recolour it would be to
 * rebuild it on every slider movement, which restarts its drill and sparks
 * each time — the thing {@code BossThemes} explains these adapters exist to
 * avoid.
 */
final class EffectThemes {

    private EffectThemes() {
    }

    /** Shipped config defaults the scripts build with. See the class notes. */
    private static final double DROWNING_PANIC_THRESHOLD = 0.85;
    /** healthFlash.thresholdPercent's shipped default: no heartbeat at or above this much health. */
    private static final double HEALTH_THRESHOLD_PERCENT = 25;
    /** ClientEventHandlers.HEARTBEAT_FLOOR: how strong the beat is the moment you drop under the threshold. */
    private static final double HEARTBEAT_FLOOR = 0.15;
    /** hungerWarning.thresholdPercent and toughAsNails.thirstThresholdPercent's shipped defaults. */
    private static final double HUNGER_THRESHOLD_PERCENT = 30;
    private static final double THIRST_THRESHOLD_PERCENT = 30;
    /** ClientEventHandlers.HUNGER_GROWL_FLOOR and THIRST_DROPS_FLOOR. */
    private static final double HUNGER_GROWL_FLOOR = 0.15;
    private static final double THIRST_DROPS_FLOOR = 0.15;
    /** ClientEventHandlers.TEMPERATURE_EDGE_FLOOR: how far in the edge sits the moment you go ICY or HOT. */
    private static final double TEMPERATURE_EDGE_FLOOR = 0.12;
    /**
     * Where the temperature sliders cross into the danger zone. Before it you
     * are merely cold or warm and nothing shows; after it the edge jumps to
     * the floor and the rest of the slider is the damage meter filling.
     */
    private static final double TEMPERATURE_DANGER_AT = 0.1;
    private static final double BURNING_PANIC_THRESHOLD = 0.9;
    private static final int RAIN_PARTICLES = 12;
    private static final int RAIN_FALL_MILLIS = 550;
    private static final double RAIN_OPACITY = 0.78;
    private static final int BLOOD_DRIPS = 7;
    private static final double BLOOD_DRIP_INTERVAL_MILLIS = 900;
    private static final int WARDEN_TWINKLES = 7;
    private static final double WARDEN_TWINKLE_INTERVAL_MILLIS = 1100;

    /** The Warden, as shares of the slider: calm, agitated, then sonic booms at full anger. */
    private static final double WARDEN_AGITATED_FROM = 0.4;
    private static final double WARDEN_BOOM_FROM = 0.8;
    /** How often the tendrils twitch in the script, standing in for the Warden hearing you. */
    private static final long WARDEN_TENDRIL_MILLIS = 3100;
    /** A boom, then a breather, on repeat: 1.7s charge, 0.9s blast, 1.4s of nothing. */
    private static final long WARDEN_BOOM_REPLAY_MILLIS = 4000;

    /** Anger climbs across the slider and is full by the time the booms start. */
    private static double wardenAnger(double progress) {
        return Math.max(0, Math.min(1, progress / WARDEN_BOOM_FROM));
    }

    /** Vanilla's heartbeat delay: 40 ticks calm, down to 10 furious ({@code Warden.getHeartBeatDelay}). */
    private static long wardenBeatMillis(double anger) {
        return (40 - (long) Math.floor(anger * 30)) * 50L;
    }

    /**
     * Beats are events, so they go through {@code memo.count}, which here
     * holds the time of the last beat. The beat period moves with the slider,
     * so "which numbered beat is this" has no fixed answer the way the raid
     * horn's does. Tendrils and booms are set to a time computed from the
     * clock, so calling them every frame just sets the same value again and
     * needs no counter.
     */
    private static void driveWarden(EffectController controller, BossThemes.Memo memo,
                                    double progress, long elapsed) {
        WardenEffect w = (WardenEffect) controller;
        w.setColors(memo.colors.get(0), ColorPalette.SCULK_WARDEN_GLINT, memo.colors.get(1), memo.colors.get(2));
        w.setActive(true, elapsed);
        double anger = wardenAnger(progress);
        w.setAnger(anger);

        if (memo.count < 0 || elapsed < memo.count || elapsed - memo.count >= wardenBeatMillis(anger)) {
            memo.count = (int) elapsed;
            w.beat(elapsed);
        }
        if (progress < WARDEN_AGITATED_FROM) {
            w.tendrils(Math.floorDiv(elapsed, WARDEN_TENDRIL_MILLIS) * WARDEN_TENDRIL_MILLIS);
        }
        if (progress >= WARDEN_BOOM_FROM) {
            w.sonicBoom(Math.floorDiv(elapsed, WARDEN_BOOM_REPLAY_MILLIS) * WARDEN_BOOM_REPLAY_MILLIS);
        }
    }
    private static final int MENU_CLOUDS = 4;
    /** How often the level-up replays: its own length plus a moment of dark between plays. */
    private static final long LEVEL_UP_REPLAY_MILLIS = 2400;
    private static final LevelUpPattern LEVEL_UP_PATTERN = new LevelUpPattern();

    /** The raid, as shares of the slider: the omen, the raid, victory, then defeat. */
    private static final double RAID_OMEN_END = 0.25;
    private static final double RAID_END = 0.7;
    private static final double RAID_VICTORY_END = 0.85;
    /** How often the horn blows while the slider sits on the raid. */
    private static final long RAID_HORN_REPLAY_MILLIS = 4000;

    private static RaidHordePattern.Phase raidPhase(double progress) {
        if (progress < RAID_OMEN_END) return RaidHordePattern.Phase.OMEN;
        if (progress < RAID_END) return RaidHordePattern.Phase.RAID;
        if (progress < RAID_VICTORY_END) return RaidHordePattern.Phase.VICTORY;
        return RaidHordePattern.Phase.DEFEAT;
    }

    /**
     * Burning, as bands of the slider: not burning, then the four heights the
     * event layer chooses between, from least to most dangerous. Bands rather
     * than a ramp because in game the height only ever takes these values;
     * anything between them is the flames easing from one to the next.
     */
    private static final double[] BURNING_BAND_ENDS = {0.1, 0.3, 0.55, 0.8};
    private static final double[] BURNING_HEATS = {0, 0.3, 0.5, 0.75, 1.0};
    private static final String[] BURNING_STATES = {
            "not burning - the flames die down",
            "burning, with Fire Resistance protecting you",
            "burning",
            "standing in fire",
            "in lava - the whole board, surging",
    };

    private static final Set<BossThemes.Theme> OVERLAYS = Collections.newSetFromMap(new IdentityHashMap<>());
    private static List<BossThemes.Theme> themes;

    /** Every effect theme, built once. */
    static synchronized List<BossThemes.Theme> all() {
        if (themes != null) return themes;
        List<BossThemes.Theme> out = new ArrayList<>();

        out.add(overlay(new BossThemes.Theme("burning", "burning",
                List.of(new BossThemes.Slot("core", "coreColor", ColorPalette.BURNING_CORE),
                        new BossThemes.Slot("tips", "tipColor", ColorPalette.BURNING_TIP)),
                colors -> new BurningEffect(BURNING_PANIC_THRESHOLD, ColorPalette.BURNING_CORE,
                        ColorPalette.BURNING_TIP),
                (controller, memo, progress, elapsed) -> {
                    BurningEffect b = (BurningEffect) controller;
                    b.setColors(memo.colors.get(0), memo.colors.get(1));
                    b.setHeat(BURNING_HEATS[burningBand(progress)]);
                },
                progress -> "burning - " + BURNING_STATES[burningBand(progress)])
                .withPhases(
                        new BossThemes.Phase("not burning", 0, BURNING_BAND_ENDS[0]),
                        new BossThemes.Phase("protected", BURNING_BAND_ENDS[0], BURNING_BAND_ENDS[1]),
                        new BossThemes.Phase("burning", BURNING_BAND_ENDS[1], BURNING_BAND_ENDS[2]),
                        new BossThemes.Phase("in fire", BURNING_BAND_ENDS[2], BURNING_BAND_ENDS[3]),
                        new BossThemes.Phase("in lava", BURNING_BAND_ENDS[3], 1))));

        out.add(overlay(new BossThemes.Theme("drowning", "drowning",
                List.of(new BossThemes.Slot("deep", "deepColor", ColorPalette.DROWNING_DEEP),
                        new BossThemes.Slot("surface", "surfaceColor", ColorPalette.DROWNING_SURFACE)),
                colors -> new DrowningEffect(DROWNING_PANIC_THRESHOLD, ColorPalette.DROWNING_DEEP,
                        ColorPalette.DROWNING_SURFACE),
                (controller, memo, progress, elapsed) -> {
                    DrowningEffect d = (DrowningEffect) controller;
                    d.setColors(memo.colors.get(0), memo.colors.get(1));
                    d.setSubmersion(progress);
                },
                progress -> String.format("drowning - %.0f%% of your air gone%s", progress * 100,
                        progress > DROWNING_PANIC_THRESHOLD ? ", and the water pulsing" : ""))
                // The describer's test is > rather than <, so the threshold
                // itself is still calm; Phase keeps a loop clear of it either way.
                .withPhases(
                        new BossThemes.Phase("rising", 0, DROWNING_PANIC_THRESHOLD),
                        new BossThemes.Phase("panic", DROWNING_PANIC_THRESHOLD, 1))));

        // The slider is damage taken, so it reads left to right like the other
        // danger effects: full health at 0, dead at 1. Most of it is the
        // healthy stretch where nothing should show, which is worth being
        // able to drag through and confirm.
        out.add(overlay(new BossThemes.Theme("heartbeat", "healthFlash",
                List.of(new BossThemes.Slot("beat", "heartbeatColor", ColorPalette.HEARTBEAT_RED),
                        new BossThemes.Slot("crest", "heartbeatCrestColor", ColorPalette.HEARTBEAT_CREST)),
                colors -> new HeartbeatEffect(ColorPalette.HEARTBEAT_RED, ColorPalette.HEARTBEAT_CREST),
                (controller, memo, progress, elapsed) -> {
                    HeartbeatEffect h = (HeartbeatEffect) controller;
                    h.setColors(memo.colors.get(0), memo.colors.get(1));
                    h.setLevel(heartbeatLevel(progress));
                },
                progress -> {
                    double health = (1 - progress) * 100;
                    return health >= HEALTH_THRESHOLD_PERCENT
                            ? String.format("heartbeat - %.0f%% health, above the threshold, nothing", health)
                            : String.format("heartbeat - %.0f%% health", health);
                })
                .withPhases(
                        new BossThemes.Phase("healthy", 0, 1 - HEALTH_THRESHOLD_PERCENT / 100),
                        new BossThemes.Phase("low", 1 - HEALTH_THRESHOLD_PERCENT / 100, 1))));

        // Same left-to-right reading as the heartbeat: fed at 0, empty at 1.
        // In game food only moves in whole points, so dragging this is
        // smoother than anything a player will actually see; the six steps
        // under the default threshold are all in here somewhere.
        out.add(overlay(new BossThemes.Theme("hunger", "hungerWarning",
                List.of(new BossThemes.Slot("lip", "color", ColorPalette.HUNGER_AMBER),
                        new BossThemes.Slot("hollow", "growlHollowColor", ColorPalette.HUNGER_GROWL_HOLLOW)),
                colors -> new HungerGrowlEffect(ColorPalette.HUNGER_AMBER, ColorPalette.HUNGER_GROWL_HOLLOW),
                (controller, memo, progress, elapsed) -> {
                    HungerGrowlEffect g = (HungerGrowlEffect) controller;
                    g.setColors(memo.colors.get(0), memo.colors.get(1));
                    g.setLevel(survivalLevel(progress, HUNGER_THRESHOLD_PERCENT, HUNGER_GROWL_FLOOR));
                },
                progress -> survivalDescription("hunger", "food", progress, HUNGER_THRESHOLD_PERCENT))
                .withPhases(
                        new BossThemes.Phase("fed", 0, 1 - HUNGER_THRESHOLD_PERCENT / 100),
                        new BossThemes.Phase("hungry", 1 - HUNGER_THRESHOLD_PERCENT / 100, 1))));

        out.add(overlay(new BossThemes.Theme("thirst", "toughAsNails",
                List.of(new BossThemes.Slot("drop", "thirstColor", ColorPalette.THIRST_CYAN),
                        new BossThemes.Slot("glint", "thirstGlintColor", ColorPalette.THIRST_GLINT)),
                colors -> new ThirstDropsEffect(ColorPalette.THIRST_CYAN, ColorPalette.THIRST_GLINT),
                (controller, memo, progress, elapsed) -> {
                    ThirstDropsEffect t = (ThirstDropsEffect) controller;
                    t.setColors(memo.colors.get(0), memo.colors.get(1));
                    t.setLevel(survivalLevel(progress, THIRST_THRESHOLD_PERCENT, THIRST_DROPS_FLOOR));
                },
                progress -> survivalDescription("thirst", "thirst", progress, THIRST_THRESHOLD_PERCENT))
                .withPhases(
                        new BossThemes.Phase("hydrated", 0, 1 - THIRST_THRESHOLD_PERCENT / 100),
                        new BossThemes.Phase("thirsty", 1 - THIRST_THRESHOLD_PERCENT / 100, 1))));

        out.add(overlay(new BossThemes.Theme("freezing", "toughAsNails",
                List.of(new BossThemes.Slot("front", "freezingColor", ColorPalette.FREEZING_ICE),
                        new BossThemes.Slot("rim", "freezingRimColor", ColorPalette.FREEZING_RIM)),
                colors -> new TemperatureEdgeEffect(ColorPalette.FREEZING_ICE, ColorPalette.FREEZING_RIM,
                        ColorPalette.OVERHEATING_ORANGE, ColorPalette.OVERHEATING_RIM),
                (controller, memo, progress, elapsed) -> {
                    TemperatureEdgeEffect t = (TemperatureEdgeEffect) controller;
                    t.setFrostColors(memo.colors.get(0), memo.colors.get(1));
                    t.setLevels(temperatureEdgeLevel(progress), 0);
                },
                progress -> progress < TEMPERATURE_DANGER_AT ? "freezing - just cold, nothing yet"
                        : String.format("freezing - ICY, frozen meter %.0f%%", temperatureMeter(progress) * 100))
                .withPhases(
                        new BossThemes.Phase("cold", 0, TEMPERATURE_DANGER_AT),
                        new BossThemes.Phase("icy", TEMPERATURE_DANGER_AT, 1))));

        out.add(overlay(new BossThemes.Theme("overheating", "toughAsNails",
                List.of(new BossThemes.Slot("front", "overheatingColor", ColorPalette.OVERHEATING_ORANGE),
                        new BossThemes.Slot("rim", "overheatingRimColor", ColorPalette.OVERHEATING_RIM)),
                colors -> new TemperatureEdgeEffect(ColorPalette.FREEZING_ICE, ColorPalette.FREEZING_RIM,
                        ColorPalette.OVERHEATING_ORANGE, ColorPalette.OVERHEATING_RIM),
                (controller, memo, progress, elapsed) -> {
                    TemperatureEdgeEffect t = (TemperatureEdgeEffect) controller;
                    t.setHeatColors(memo.colors.get(0), memo.colors.get(1));
                    t.setLevels(0, temperatureEdgeLevel(progress));
                },
                progress -> progress < TEMPERATURE_DANGER_AT ? "overheating - just warm, nothing yet"
                        : String.format("overheating - HOT, heatstroke %.0f%%", temperatureMeter(progress) * 100))
                .withPhases(
                        new BossThemes.Phase("warm", 0, TEMPERATURE_DANGER_AT),
                        new BossThemes.Phase("hot", TEMPERATURE_DANGER_AT, 1))));

        out.add(overlay(new BossThemes.Theme("rain", "rainThunderstorm",
                List.of(new BossThemes.Slot("rain", "rainColor", ColorPalette.RAIN_BLUE_GRAY)),
                colors -> new SustainedOverlayEffect("rain_cascade", EffectTier.TIER2_OVERLAY, 0, null,
                        new RainStreakPattern(RAIN_PARTICLES, RAIN_FALL_MILLIS),
                        ColorPalette.RAIN_BLUE_GRAY)
                        .withLayerOpacity(RAIN_OPACITY),
                (controller, memo, progress, elapsed) -> {
                    SustainedOverlayEffect r = (SustainedOverlayEffect) controller;
                    r.setColor(memo.colors.get(0));
                    r.setActive(true, elapsed);
                },
                progress -> "rain - falling over plains; progress does nothing here")));

        out.add(overlay(new BossThemes.Theme("night moon", "nightIndicator",
                List.of(new BossThemes.Slot("moonlight", "color", ColorPalette.NIGHT_MOONLIGHT)),
                colors -> new NightIndicatorEffect(),
                (controller, memo, progress, elapsed) -> {
                    NightIndicatorEffect n = (NightIndicatorEffect) controller;
                    n.setColor(memo.colors.get(0));
                    n.setNightProgress(true, progress);
                },
                progress -> String.format("night moon - %.0f%% of the way through the night", progress * 100))));

        out.add(new BossThemes.Theme("death blood", "deathFlash",
                List.of(new BossThemes.Slot("soak", "bloodSoakColor", ColorPalette.DEATH_BLOOD_SOAK),
                        new BossThemes.Slot("blood", "bloodColor", ColorPalette.DEATH_BLOOD)),
                colors -> new SustainedOverlayEffect("death_state", EffectTier.TIER1_OPAQUE_BASE, 100, null,
                        new BloodDripPattern(BLOOD_DRIPS, BLOOD_DRIP_INTERVAL_MILLIS),
                        ColorPalette.DEATH_BLOOD_SOAK),
                (controller, memo, progress, elapsed) -> {
                    SustainedOverlayEffect d = (SustainedOverlayEffect) controller;
                    d.setColor(memo.colors.get(0));
                    d.withAccentColor(memo.colors.get(1));
                    d.setActive(true, elapsed);
                },
                progress -> "death blood - the death screen; progress does nothing here"));

        // The Warden, hunting: its heartbeat speeding up with its anger, the
        // tendrils twitching at sounds, and from WARDEN_BOOM_FROM on, a sonic
        // boom on repeat. Three cards because the tuner has three; the glints
        // over the wash stay on their shipped colour here.
        out.add(new BossThemes.Theme("warden", "wardenEncounter",
                List.of(new BossThemes.Slot("sculk", "presenceColor", ColorPalette.SCULK_AMBIENT),
                        new BossThemes.Slot("heart", "heartColor", ColorPalette.WARDEN_HEART),
                        new BossThemes.Slot("boom", "sonicBoomColor", ColorPalette.WARDEN_SONIC_BOOM)),
                colors -> new WardenEffect(11,
                        ShimmerTwinklePattern.wardenPresence(WARDEN_TWINKLES, WARDEN_TWINKLE_INTERVAL_MILLIS),
                        ColorPalette.SCULK_AMBIENT, ColorPalette.SCULK_WARDEN_GLINT,
                        ColorPalette.WARDEN_HEART, ColorPalette.WARDEN_SONIC_BOOM),
                EffectThemes::driveWarden,
                progress -> {
                    double anger = wardenAnger(progress);
                    String heart = String.format("heart every %.1fs at %.0f%% anger",
                            wardenBeatMillis(anger) / 1000.0, anger * 100);
                    if (progress < WARDEN_AGITATED_FROM) {
                        return "warden - calm, sniffing around; " + heart + ", tendrils twitch every "
                                + WARDEN_TENDRIL_MILLIS / 1000.0 + "s";
                    }
                    if (progress < WARDEN_BOOM_FROM) return "warden - agitated, closing in; " + heart;
                    return "warden - sonic boom every " + WARDEN_BOOM_REPLAY_MILLIS / 1000.0
                            + "s: 1.7s charge, then the blast; " + heart;
                }).withPhases(
                new BossThemes.Phase("calm", 0, WARDEN_AGITATED_FROM),
                new BossThemes.Phase("agitated", WARDEN_AGITATED_FROM, WARDEN_BOOM_FROM),
                new BossThemes.Phase("sonic boom", WARDEN_BOOM_FROM, 1)));

        out.add(new BossThemes.Theme("raid", "raidWarning",
                List.of(new BossThemes.Slot("horde", "color", ColorPalette.RAID_WARNING_RED),
                        new BossThemes.Slot("raiders", "raiderColor", ColorPalette.RAID_RAIDER),
                        new BossThemes.Slot("victory", "victoryColor", ColorPalette.RAID_VICTORY)),
                colors -> new RaidEffect(20),
                (controller, memo, progress, elapsed) -> {
                    RaidEffect r = (RaidEffect) controller;
                    r.setColors(memo.colors.get(0), memo.colors.get(1), memo.colors.get(2));
                    RaidHordePattern.Phase phase = raidPhase(progress);
                    double omen = phase == RaidHordePattern.Phase.OMEN ? progress / RAID_OMEN_END : 0;
                    r.setPhase(phase, omen, elapsed);
                    // The horn on a loop while the raid is on, fired on the
                    // change of beat so it plays once per beat, not per frame.
                    if (phase == RaidHordePattern.Phase.RAID) {
                        int beat = (int) Math.floorDiv(elapsed, RAID_HORN_REPLAY_MILLIS);
                        if (beat != memo.count) {
                            memo.count = beat;
                            r.horn(elapsed);
                        }
                    }
                },
                progress -> switch (raidPhase(progress)) {
                    case OMEN -> String.format("raid - Raid Omen counting down, %.0f%% of the way to the raid",
                            progress / RAID_OMEN_END * 100);
                    case RAID -> "raid - the army marching, the horn every "
                            + RAID_HORN_REPLAY_MILLIS / 1000.0 + "s";
                    case VICTORY -> "raid - won: the army routs, then fireworks";
                    case DEFEAT -> "raid - lost: the army celebrates";
                }).withPhases(
                new BossThemes.Phase("omen", 0, RAID_OMEN_END),
                new BossThemes.Phase("raid", RAID_OMEN_END, RAID_END),
                new BossThemes.Phase("victory", RAID_END, RAID_VICTORY_END),
                new BossThemes.Phase("defeat", RAID_VICTORY_END, 1)));

        out.add(new BossThemes.Theme("level up", "progressionEffects",
                List.of(new BossThemes.Slot("burst", "levelUpColor", ColorPalette.LEVEL_UP_GOLD),
                        new BossThemes.Slot("bar", "levelUpBarColor", ColorPalette.LEVEL_UP_XP_GREEN)),
                colors -> new MomentaryFlashEffect("level_up", 40),
                (controller, memo, progress, elapsed) -> {
                    // A one-shot, replayed on a loop so a parked slider still
                    // shows the whole animation, the way BossThemes replays the
                    // Elder Guardian's beam. Triggered on the change of beat and
                    // never per frame, or it would restart every frame and
                    // never get past its first.
                    int beat = (int) Math.floorDiv(elapsed, LEVEL_UP_REPLAY_MILLIS);
                    if (beat != memo.count) {
                        memo.count = beat;
                        ((MomentaryFlashEffect) controller).trigger(beat * LEVEL_UP_REPLAY_MILLIS,
                                memo.colors.get(0), memo.colors.get(1), LevelUpPattern.DURATION_MILLIS,
                                null, LEVEL_UP_PATTERN, null);
                    }
                },
                progress -> "level up - the bar fills, bursts and sparkles, replayed every "
                        + LEVEL_UP_REPLAY_MILLIS / 1000.0 + "s; progress does nothing here"));

        themes = List.copyOf(out);
        return themes;
    }

    private static List<BossThemes.Theme> menus;

    /**
     * The title-screen themes, one per {@code menuTheme.style}, built once.
     * Kept apart from {@link #all} so the tuner can list them under their own
     * {@code [menu]} category. They are not effects layered over gameplay;
     * each is a whole scene that owns the board while no world is loaded.
     *
     * <p>Their ids are the {@code style} values that select them in the
     * config, so {@code [menu] autumn} is what {@code style = "autumn"} shows.
     */
    static synchronized List<BossThemes.Theme> menus() {
        if (menus != null) return menus;
        List<BossThemes.Theme> out = new ArrayList<>();

        out.add(new BossThemes.Theme("vanilla", "menuTheme",
                List.of(new BossThemes.Slot("grass", "vanillaGrassColor", ColorPalette.MENU_VANILLA_GRASS),
                        new BossThemes.Slot("sky", "vanillaSkyColor", ColorPalette.MENU_VANILLA_SKY)),
                colors -> new SustainedOverlayEffect("menu_theme", EffectTier.TIER1_OPAQUE_BASE, 1, null,
                        new VanillaMenuPattern(MENU_CLOUDS), ColorPalette.MENU_VANILLA_GRASS),
                EffectThemes::driveMenu,
                progress -> "vanilla - the 1.21.x title screen, sky over grass; progress does nothing here"));

        // Everything below is version-bound, and the tuner is one copy shared by
        // every version branch, so each is looked up by name rather than linked
        // against. Linking directly broke the tuner on every branch that did not
        // carry the pattern yet.

        // The Sift, on branches that have it. Not tied to a game version, so no
        // version gate: a missing class just means this branch doesn't carry it.
        reflectiveMenu("sift", null, "com.everythingrgbprofile.pattern.patterns.SiftPattern", "menu",
                "mesa", "siftMesaColor", "SIFT_MESA", "sky", "siftSkyColor", "SIFT_SKY",
                "sift - the title screen for the upcoming dimension; progress does nothing here")
                .ifPresent(out::add);
        // The sulfur cave, from 26.2. Gated on the branch's game version first
        // and the class second; see GameVersion for why both.
        reflectiveMenu("sulfur", GameVersion.SULFUR,
                "com.everythingrgbprofile.pattern.patterns.SulfurCavePattern", "menu",
                "rock", "sulfurRockColor", "SULFUR_ROCK", "pool", "sulfurPoolColor", "SULFUR_ACID_POOL",
                "sulfur - the 26.2 title screen, an acid pool under a spiked ceiling; progress does nothing here")
                .ifPresent(out::add);
        // The dappled forest's falling poplar leaves, from 26.3. DriftParticlePattern
        // is older than that, but leafDrift and the autumn palette are not.
        reflectiveMenu("autumn", GameVersion.DAPPLED_FOREST,
                "com.everythingrgbprofile.pattern.patterns.DriftParticlePattern", "leafDrift",
                "leaf", "autumnLeafColor", "AUTUMN_ORANGE_LEAF", "accent", "autumnAccentColor", "AUTUMN_RED_LEAF",
                "autumn - the 26.3 title screen, poplar leaves falling in the dappled forest; "
                        + "progress does nothing here")
                .ifPresent(out::add);
        // The ice cave, from 26.4.
        reflectiveMenu("icecave", GameVersion.ICE_CAVES,
                "com.everythingrgbprofile.pattern.patterns.IceCavePattern", "menu",
                "ice", "iceCaveIceColor", "ICE_CAVE_PACKED_ICE", "crystal", "iceCaveCrystalColor", "ICE_CAVE_CRYSTAL",
                "icecave - the 26.4 title screen, icicles falling in an ice cave; progress does nothing here")
                .ifPresent(out::add);

        menus = List.copyOf(out);
        return menus;
    }

    /** Every menu theme is a sustained base layer with two colours, held on. */
    private static void driveMenu(com.everythingrgbprofile.priority.EffectController controller, BossThemes.Memo memo, double progress, long elapsed) {
        SustainedOverlayEffect m = (SustainedOverlayEffect) controller;
        m.setColor(memo.colors.get(0));
        m.withAccentColor(memo.colors.get(1));
        m.setActive(true, elapsed);
    }

    /**
     * A menu theme whose pattern and palette are looked up by name, or empty
     * when this branch doesn't have them. The pattern comes from a public
     * static no-argument factory on {@code className}; both colours are
     * {@code ColorPalette} fields named by {@code paletteA} and {@code paletteB}.
     *
     * @param since the game version the theme arrived in, or null for one
     *              that isn't tied to a version (the Sift), which is then
     *              left out silently when its class is missing
     */
    private static java.util.Optional<BossThemes.Theme> reflectiveMenu(
            String id, String since, String className, String factory,
            String labelA, String keyA, String paletteA,
            String labelB, String keyB, String paletteB,
            String description) {
        Class<?> type;
        if (since == null) {
            try {
                type = Class.forName(className);
            } catch (ClassNotFoundException | LinkageError e) {
                return java.util.Optional.empty();
            }
        } else {
            if (!GameVersion.atLeast(since)) return java.util.Optional.empty();
            type = GameVersion.required(className, "[menu] " + id);
            if (type == null) return java.util.Optional.empty();
        }
        try {
            java.lang.reflect.Method make = type.getMethod(factory);
            com.everythingrgbprofile.color.RGBColor a =
                    (com.everythingrgbprofile.color.RGBColor) ColorPalette.class.getField(paletteA).get(null);
            com.everythingrgbprofile.color.RGBColor b =
                    (com.everythingrgbprofile.color.RGBColor) ColorPalette.class.getField(paletteB).get(null);
            String call = type.getSimpleName() + "." + factory + "()";
            return java.util.Optional.of(new BossThemes.Theme(id, "menuTheme",
                    List.of(new BossThemes.Slot(labelA, keyA, a), new BossThemes.Slot(labelB, keyB, b)),
                    colors -> {
                        try {
                            return new SustainedOverlayEffect("menu_theme", EffectTier.TIER1_OPAQUE_BASE, 1, null,
                                    (com.everythingrgbprofile.pattern.Pattern) make.invoke(null), a);
                        } catch (ReflectiveOperationException e) {
                            throw new IllegalStateException(call + " failed", e);
                        }
                    },
                    EffectThemes::driveMenu,
                    progress -> description));
        } catch (ReflectiveOperationException | LinkageError e) {
            // The class is there but not the shape this expects: a renamed
            // palette constant, say. Worth hearing about, not worth a crash.
            if (since != null) System.err.println("[menu] " + id + " left out: " + e);
            return java.util.Optional.empty();
        }
    }

    /** The themes drawn over a biome rather than over black. See the class notes. */
    static boolean isOverlay(BossThemes.Theme theme) {
        all();
        return OVERLAYS.contains(theme);
    }

    private static BossThemes.Theme overlay(BossThemes.Theme theme) {
        OVERLAYS.add(theme);
        return theme;
    }

    /** Same sum as ClientEventHandlers.pollHealth, with health read off the slider. */
    private static double heartbeatLevel(double progress) {
        double percent = (1 - progress) * 100;
        if (percent >= HEALTH_THRESHOLD_PERCENT) return 0;
        return HEARTBEAT_FLOOR + (1 - HEARTBEAT_FLOOR) * (1 - percent / HEALTH_THRESHOLD_PERCENT);
    }

    /** Same sum as ClientEventHandlers.survivalLevel, with the stat read off the slider as how much is gone. */
    private static double survivalLevel(double progress, double threshold, double floor) {
        double percent = (1 - progress) * 100;
        if (percent >= threshold) return 0;
        return floor + (1 - floor) * (1 - percent / threshold);
    }

    private static String survivalDescription(String name, String stat, double progress, double threshold) {
        double percent = (1 - progress) * 100;
        return percent >= threshold
                ? String.format("%s - %.0f%% %s, above the threshold, nothing", name, percent, stat)
                : String.format("%s - %.0f%% %s", name, percent, stat);
    }

    /** The damage meter, 0..1, for a slider position inside the danger zone. */
    private static double temperatureMeter(double progress) {
        return Math.max(0, (progress - TEMPERATURE_DANGER_AT) / (1 - TEMPERATURE_DANGER_AT));
    }

    /** Same sum as ClientEventHandlers.edgeLevel, with the danger zone read off the slider. */
    private static double temperatureEdgeLevel(double progress) {
        if (progress < TEMPERATURE_DANGER_AT) return 0;
        return TEMPERATURE_EDGE_FLOOR + (1 - TEMPERATURE_EDGE_FLOOR) * temperatureMeter(progress);
    }

    private static int burningBand(double progress) {
        for (int i = 0; i < BURNING_BAND_ENDS.length; i++) {
            if (progress < BURNING_BAND_ENDS[i]) return i;
        }
        return BURNING_BAND_ENDS.length;
    }
}
