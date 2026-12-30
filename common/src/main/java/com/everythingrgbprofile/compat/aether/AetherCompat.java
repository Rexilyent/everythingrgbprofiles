package com.everythingrgbprofile.compat.aether;

import com.everythingrgbprofile.RGBProfileMod;
import com.everythingrgbprofile.compat.ModCompatRegistry;
import com.everythingrgbprofile.config.Feature;

import java.util.ArrayList;
import java.util.List;

/**
 * The Aether integration.
 *
 * <p>Its three dungeon bosses are already covered by the generic detector,
 * because the mod lists the Slider, the Valkyrie Queen and the Sun Spirit in
 * {@code c:bosses} all by itself.
 *
 * <p>The Slider gets more than that, for the same reason the Naga does. What
 * makes a Slider a Slider is the way it moves: a two-block cube of stone that
 * only ever travels in straight lines along the world axes, accelerating until
 * it hits something. A generic health pulse throws every bit of that away. So
 * its room gets drawn on the keys with the cube in it. See
 * {@code SliderEffect}.
 *
 * <p>The Sun Spirit's fight is a loop the board can genuinely help you with. It
 * cannot be hurt at all until one of its own ice crystals gets knocked back
 * into it, and then only during the few seconds it stays frozen. So it is a sun
 * over the bottom of the board, with a cue for when an ice crystal is close
 * enough to hit and a sheet of ice that melts as the freeze runs out. See
 * {@code SunSpiritEffect}.
 *
 * <p>The Valkyrie Queen teleports to your side, drops on you out of her jumps,
 * and throws thunder crystals that become lightning fifteen seconds later. She
 * is drawn face on, wings across the whole board. See
 * {@code ValkyrieQueenEffect}. Neither of those two is a map: that only suits
 * the Slider, whose fight really is about where it is.
 *
 * <p>This class exists to gate all of it, exactly the way
 * {@code TwilightForestCompat} does: each poll costs one boolean read when the
 * Aether isn't installed. No import of anything from the mod. Entities and
 * blocks are matched by registry id, and whether a fight is happening comes
 * from vanilla's boss overlay rather than from the Aether's own synced flags.
 */
public final class AetherCompat {

    /** The Aether's modid, which is also the namespace of everything it registers. */
    public static final String NAMESPACE = "aether";

    /** Registry ids, matched as strings and never imported. */
    public static final String SLIDER_ID = "aether:slider";
    public static final String SUN_SPIRIT_ID = "aether:sun_spirit";
    /** What the Sun Spirit throws: mostly fire crystals, and every fifth one ice. */
    public static final String FIRE_CRYSTAL_ID = "aether:fire_crystal";
    public static final String ICE_CRYSTAL_ID = "aether:ice_crystal";
    public static final String VALKYRIE_QUEEN_ID = "aether:valkyrie_queen";
    /** What the Valkyrie Queen throws. */
    public static final String THUNDER_CRYSTAL_ID = "aether:thunder_crystal";

    public static void logStatusIfPresent() {
        if (!ModCompatRegistry.isAetherLoaded()) return;
        List<String> rooms = new ArrayList<>();
        if (Feature.SLIDER.isAvailable()) rooms.add("the Slider");
        if (Feature.SUN_SPIRIT.isAvailable()) rooms.add("the Sun Spirit");
        if (Feature.VALKYRIE_QUEEN.isAvailable()) rooms.add("the Valkyrie Queen");
        RGBProfileMod.LOGGER.info(
                "RGB Profile: the Aether detected — its dungeon bosses are covered by the 'c:bosses' "
                        + "tag it declares{}.",
                rooms.isEmpty() ? ""
                        : ", and " + String.join(", ", rooms) + " additionally get drawn "
                                + "on the keys, each doing what the real one is doing");
    }

    private AetherCompat() {
    }
}
