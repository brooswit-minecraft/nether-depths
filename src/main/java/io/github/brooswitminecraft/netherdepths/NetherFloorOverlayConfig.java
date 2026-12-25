package io.github.brooswitminecraft.netherdepths;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.ModConfigSpec;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * MINECRAFT-632 (John's follow-up, comment 58136): the opt-in surface for
 * the actual Nether-floor OVERLAY -- a Mixin-based mechanism
 * ({@link NetherFloorOverlayRegistry}, wired by the two mixins in
 * {@code io.github.brooswitminecraft.netherdepths.mixin}) that leaves an
 * operator's own already-selected generator/settings/biome source
 * completely untouched above a configurable bottom band, instead of the
 * rejected "swap in a dimension JSON/World Type" approach
 * ({@link NetherFloorOverworldPreset}/{@link NetherFloorBiomeSource}, kept
 * unmodified for backward compatibility -- see class Javadocs there).
 *
 * <p>Since this mechanism no longer requires picking a specific World
 * Type/dimension JSON to opt in, the opt-in surface itself has to move: a
 * server operator now explicitly lists which dimension(s) the overlay
 * applies to ({@link #ENABLED_DIMENSIONS}, default empty -- opt-in, never
 * automatic for an ordinary vanilla world that never asked for this) and a
 * single band {@link #DEPTH} (default {@link NetherFloorOverworldPreset#DEFAULT_DEPTH},
 * 64) applied uniformly to every listed dimension. {@link NetherFloorOverlayRegistry#onLevelLoad}
 * additionally hard-restricts activation to {@code minecraft:overworld}
 * regardless of what this list contains (per John's own scope decision --
 * "Scope this STRICTLY to: dimensions that are minecraft:overworld"), so a
 * mistyped or forward-looking entry for some other dimension can never
 * accidentally activate anything there; it is simply ignored.
 */
public final class NetherFloorOverlayConfig {

    /**
     * MINECRAFT-632 review (comment 58182): an explicit, unique config
     * filename for this additive spec, passed to {@code ModContainer}'s
     * 3-arg {@code registerConfig} overload in {@link NetherDepthsMod}. The
     * 2-arg overload derives {@code "<modid>-<type>.toml"} from the mod id
     * alone, which collided with {@link NetherFloorBoundaryConfig}'s own
     * file (both SERVER-type) -- FancyModLoader's {@code ConfigTracker}
     * throws on the second such registration. {@link NetherFloorBoundaryConfig}'s
     * own file name/keys are deliberately left exactly as they were (no
     * behavior/compat change there); only this newer, additive spec needs
     * a name of its own.
     */
    public static final String FILE_NAME = NetherDepthsMod.MODID + "-overlay-server.toml";

    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.ConfigValue<List<? extends String>> ENABLED_DIMENSIONS;
    public static final ModConfigSpec.DoubleValue DEPTH;
    public static final ModConfigSpec.BooleanValue EXPOSED_FLUID_UPDATES;
    public static final ModConfigSpec.BooleanValue NATIVE_SURFACE;
    public static final ModConfigSpec.BooleanValue NATIVE_FEATURES;
    public static final ModConfigSpec.BooleanValue NATIVE_LAVA;
    public static final ModConfigSpec.EnumValue<NetherFloorLavaPools.Mode> LAVA_POOLS;
    public static final ModConfigSpec.BooleanValue FORTRESS;
    public static final ModConfigSpec.BooleanValue FORTRESS_PORTAL;
    public static final ModConfigSpec.DoubleValue FORTRESS_PORTAL_LIT_CHANCE;
    public static final ModConfigSpec.BooleanValue BASTION_REMNANT;
    public static final ModConfigSpec.BooleanValue NETHER_FOSSIL;
    public static final ModConfigSpec.BooleanValue RUINED_PORTAL;
    public static final ModConfigSpec.BooleanValue PORTAL_FRAME;
    public static final ModConfigSpec.BooleanValue LIT_PORTAL;
    public static final ModConfigSpec.BooleanValue SPIRE;
    public static final ModConfigSpec.IntValue SPIRE_REGION_CHUNKS;
    public static final ModConfigSpec.DoubleValue SPIRE_CHANCE;
    public static final ModConfigSpec.BooleanValue SPIRE_TEST_EVERY_REGION;

    /** Default size of a Nether Spire region, in chunks along each side. */
    public static final int DEFAULT_SPIRE_REGION_CHUNKS = 64;
    /** Default chance that a region's one candidate site is tried at all. */
    public static final double DEFAULT_SPIRE_CHANCE = 0.2;
    public static final ModConfigSpec.BooleanValue BIOME_TERRAIN;
    public static final ModConfigSpec.BooleanValue BAND_ORES;

    static {
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();
        ENABLED_DIMENSIONS = builder
                .comment("Dimension IDs (e.g. \"minecraft:overworld\") the Nether-floor overlay applies to. "
                        + "Empty by default -- this is opt-in. The overlay never replaces, forks, or requires "
                        + "picking a specific World Type/dimension JSON/generator: it leaves whatever generator, "
                        + "settings and biome source the operator already selected completely untouched above the "
                        + "configured band. Only \"minecraft:overworld\" is actually honored in this release; any "
                        + "other entry is accepted by this config (future-proofing the list shape) but ignored.")
                .defineListAllowEmpty("netherFloorOverlayDimensions", List.of(), NetherFloorOverlayConfig::isValidDimensionId);
        DEPTH = builder
                .comment("Thickness (in blocks) of the opt-in Nether-floor overlay's bottom band, applied to every "
                        + "dimension listed in netherFloorOverlayDimensions. Must be strictly positive and must fit "
                        + "within the active dimension's own real height, or the overlay disables itself for that "
                        + "dimension (logged once) rather than applying a divergent/invalid band. Default: 64.")
                .defineInRange("netherFloorOverlayDepth", NetherFloorOverworldPreset.DEFAULT_DEPTH, 1.0, 4064.0);
        EXPOSED_FLUID_UPDATES = builder
                .comment("When true (default), newly generated chunks give lava or water in the original terrain one "
                        + "normal fluid update where the overlay carve opens air next to it, so it flows instead of "
                        + "staying frozen. Only affects chunks generated after the change; never loads chunks. "
                        + "Set false only to reproduce the old behaviour on a disposable world.")
                .define("netherFloorOverlayExposedFluidUpdates", true);
        NATIVE_SURFACE = builder
                .comment("When true (default), newly generated chunks get the Nether's own surface blocks on the "
                        + "overlay's carved netherrack in the five Nether biomes (soul sand and soul soil, basalt and "
                        + "blackstone, nylium and wart blocks, gravel), following the vanilla Nether surface rules. "
                        + "Only affects chunks generated after the change. Set false for plain netherrack.")
                .define("netherFloorOverlayNativeSurface", true);
        NATIVE_FEATURES = builder
                .comment("When true (default), newly generated chunks get the five Nether biomes' own vanilla features "
                        + "in the overlay's carved band: fungi, roots, vines and sprouts in the forests, basalt "
                        + "columns and blobs in basalt deltas, basalt pillars and soul fire in soul sand valleys, "
                        + "mushrooms, fire, magma and Nether ores. Discrete plants and formations rooted in the "
                        + "band may extend above it into replaceable blocks, but deposits and terrain cannot. "
                        + "Lava springs and delta lava pools are not part of "
                        + "this. Only affects chunks generated after the change.")
                .define("netherFloorOverlayNativeFeatures", true);
        NATIVE_LAVA = builder
                .comment("Off by default. When true, newly generated chunks also get the Nether's own lava in the "
                        + "overlay's carved band: a still lava sea below band Y 32 (rimmed with netherrack wherever it "
                        + "would touch an Overworld cave or Deep Dark), floor lava holes, and the Nether biomes' lava "
                        + "springs and basalt delta lava pools. Springs flow. Only affects chunks generated after the change.")
                .define("netherFloorOverlayNativeLava", false);
        LAVA_POOLS = builder
                .comment("Natural lava pools and springs in the overlay band, separate from the native lava sea above: "
                        + "small lava pools set into band floors (delta pools with a magma rim in basalt deltas, the "
                        + "richest biome), lava springs in walls and lava falls from ceilings. Never a lava sea, never a "
                        + "terrain change; never in Deep Dark, structures or near their entrances. "
                        + "NEW_WORLDS (default): on in worlds created with this version or later, off in worlds that "
                        + "existed before, so their new chunks match their old ones. ON: on in every world (new chunks "
                        + "only). OFF: no lava from this pass. For a fully lava-free band set this to OFF and keep "
                        + "netherFloorOverlayNativeLava = false. Only affects chunks generated after the change.")
                .defineEnum("netherFloorOverlayLavaPools", NetherFloorLavaPools.Mode.NEW_WORLDS);
        FORTRESS = builder
                .comment("On by default. When true, the overlay band can hold Nether fortresses: vanilla fortress pieces "
                        + "with their nether wart gardens, loot chests, blaze spawner and fortress mobs, placed only "
                        + "where the footprint is rooted in the band and all pieces fit world height and stay clear of Deep Dark. Never in the real "
                        + "Nether. Only affects chunks generated after the change.")
                .define("netherFloorOverlayFortress", true);
        FORTRESS_PORTAL = builder
                .comment("On by default. When true, every overlay fortress that generates gets exactly one complete "
                        + "obsidian portal frame: on a safe landing just outside the fortress where one fits, otherwise "
                        + "in an alcove opening off the start bridge crossing's walkway. Always below Y 0 where Overworld "
                        + "portals work and clear of Deep Dark. Only affects fortresses generated after the change.")
                .define("netherFloorOverlayFortressPortal", true);
        FORTRESS_PORTAL_LIT_CHANCE = builder
                .comment("Share of overlay fortress portal frames that generate already lit (0 to 1; default 0.25, so "
                        + "unlit frames are preferred). Decided per fortress from its own seed. Lit frames also need "
                        + "netherFloorOverlayLitPortal on. Only affects fortresses generated after the change.")
                .defineInRange("netherFloorOverlayFortressPortalLitChance", NetherFloorOverlayFortressPortal.DEFAULT_LIT_CHANCE, 0.0, 1.0);
        BASTION_REMNANT = builder
                .comment("On by default. When true, the overlay band can hold bastion remnants: vanilla bastion pieces, "
                        + "loot chests and piglins, placed only where every piece fits the carved band and stays clear of "
                        + "Deep Dark, and never overlapping an overlay fortress's placement. Never in the real Nether. "
                        + "Only affects chunks generated after the change.")
                .define("netherFloorOverlayBastionRemnant", true);
        NETHER_FOSSIL = builder
                .comment("On by default. When true, the overlay band can hold Nether fossils (vanilla bone block "
                        + "fossils on the band's floors, in the Nether biomes that have them). Never in the real Nether. "
                        + "Only affects chunks generated after the change.")
                .define("netherFloorOverlayNetherFossil", true);
        RUINED_PORTAL = builder
                .comment("On by default. When true, the overlay band can hold Nether-style ruined portals (vanilla "
                        + "ruined portal templates with the Nether setup: blackstone, magma, netherrack spread and a loot "
                        + "chest). Never in the real Nether. Only affects chunks generated after the change.")
                .define("netherFloorOverlayRuinedPortal", true);
        PORTAL_FRAME = builder
                .comment("On by default. When true, the overlay band can hold complete, unlit obsidian Nether "
                        + "portal frames (not ruined portals; about one placement attempt per 256 by 256 blocks), each in "
                        + "a small blackstone-floored landing pocket, always below "
                        + "Y 0 where Overworld portals work and clear of Deep Dark. "
                        + "Never in the real Nether. Only affects chunks generated after the change.")
                .define("netherFloorOverlayPortalFrame", true);
        LIT_PORTAL = builder
                .comment("On by default. When true, the overlay band can hold complete Nether portals "
                        + "that generate already lit (about one placement attempt per 384 by 384 blocks, less common "
                        + "than the unlit frame), with the same landing pocket and the same rules as "
                        + "netherFloorOverlayPortalFrame. Never in the real Nether. Only affects chunks generated "
                        + "after the change.")
                .define("netherFloorOverlayLitPortal", true);
        SPIRE = builder
                .comment("On by default. When true, the overlay can hold a Nether Spire: a huge tapering blackstone, "
                        + "basalt and magma landmark rooted on the band's floor that rises through the Overworld to "
                        + "100 blocks above the natural surface (capped at the build height). Rare: at most one per "
                        + "region (netherFloorOverlaySpireRegionChunks) and only when the region's roll passes "
                        + "netherFloorOverlaySpireChance and its one candidate site is valid. Never in the real "
                        + "Nether. Only affects chunks generated after the change.")
                .define("netherFloorOverlaySpire", true);
        SPIRE_REGION_CHUNKS = builder
                .comment("Side of a Nether Spire region in chunks. Each region has exactly one candidate site, "
                        + "picked from the world seed and a fixed salt; a site that fails its checks means no spire "
                        + "in that region, never a retry elsewhere. Default 64 (1024 blocks). Changing it moves the "
                        + "candidates for chunks generated afterwards.")
                .defineInRange("netherFloorOverlaySpireRegionChunks", DEFAULT_SPIRE_REGION_CHUNKS, 4, 1024);
        SPIRE_CHANCE = builder
                .comment("Chance (0 to 1) that a region's candidate site is tried. Default 0.2. The roll is fixed "
                        + "per region by the world seed and salt.")
                .defineInRange("netherFloorOverlaySpireChance", DEFAULT_SPIRE_CHANCE, 0.0, 1.0);
        SPIRE_TEST_EVERY_REGION = builder
                .comment("Testing only, off by default. When true every region's roll passes (the chance is "
                        + "treated as 1), so every region whose candidate site is valid gets a spire. Use it on a "
                        + "disposable world, together with a smaller netherFloorOverlaySpireRegionChunks if wanted.")
                .define("netherFloorOverlaySpireTestEveryRegion", false);
        BIOME_TERRAIN = builder
                .comment("On by default. When true, each of the five Nether biomes in the overlay band gets its own "
                        + "terrain shape (Nether wastes raised and rugged with pillars, crimson forests on rolling hills, "
                        + "warped forests under a lower domed ceiling, soul sand valleys as valleys with raised banks), blended smoothly between biomes; basalt deltas "
                        + "keep the band's earlier shape exactly. Set false to give every biome the earlier shape, e.g. "
                        + "so that new chunks of a world made before this change match its old ones. "
                        + "Never in the real Nether. Only affects chunks generated after the change.")
                .define("netherFloorOverlayBiomeTerrain", true);
        BAND_ORES = builder
                .comment("On by default. When true, newly generated chunks get deposits of the Overworld's deepslate ores "
                        + "in the overlay's carved band: coal, copper and iron common, gold, redstone and lapis less so, "
                        + "diamond rare and emerald rarest, in all five Nether biomes, with Basalt Deltas the richest. "
                        + "They replace only the band's generated netherrack, basalt, blackstone and soul soil, never bedrock, Deep "
                        + "Dark, structures or anything outside the band, and leave the Nether's own ores where they were. "
                        + "Set false for a band with only the Nether's own ores. Never in the real Nether. Only affects "
                        + "chunks generated after the change.")
                .define("netherFloorOverlayBandOres", true);
        SPEC = builder.build();
    }

    private NetherFloorOverlayConfig() {
    }

    private static boolean isValidDimensionId(Object value) {
        return value instanceof String s && ResourceLocation.tryParse(s) != null;
    }

    /** The live set of dimension IDs listed in {@link #ENABLED_DIMENSIONS}, as parsed {@link ResourceLocation}s. */
    private static Set<ResourceLocation> enabledDimensionIds() {
        return parseDimensionIds(ENABLED_DIMENSIONS.get());
    }

    /**
     * The pure parsing half of {@link #enabledDimensionIds()} -- given an
     * already-resolved list of raw strings (rather than reading
     * {@link #ENABLED_DIMENSIONS}'s own {@code ConfigValue#get()}, which
     * throws {@link IllegalStateException} until the backing config is
     * actually loaded, same limitation as {@link NetherFloorBoundaryConfig}'s
     * own {@code ModConfigSpec} fields), parses each into a
     * {@link ResourceLocation}, silently dropping anything unparseable
     * (the config's own element validator already rejects those at
     * load/edit time -- this is just defensive). No engine/registry
     * dependency at all, so this is unit-testable directly -- see
     * {@code NetherFloorFailSafeBoundsTest}.
     */
    public static Set<ResourceLocation> parseDimensionIds(List<? extends String> rawIds) {
        return rawIds.stream()
                .map(ResourceLocation::tryParse)
                .filter(java.util.Objects::nonNull)
                .collect(Collectors.toSet());
    }

    /**
     * True iff {@code dimension} is listed in {@link #ENABLED_DIMENSIONS}.
     * Does NOT by itself restrict to {@code minecraft:overworld} -- see
     * {@link NetherFloorOverlayRegistry#onLevelLoad} for that additional,
     * hard-coded restriction.
     */
    public static boolean isDimensionListed(ResourceKey<Level> dimension) {
        return isDimensionListed(enabledDimensionIds(), dimension);
    }

    /**
     * The pure membership check {@link #isDimensionListed(ResourceKey)}
     * delegates to, given an already-resolved set of enabled IDs -- see
     * {@link #parseDimensionIds} for why this overload, not the live-config
     * one, is what {@code NetherFloorFailSafeBoundsTest} actually exercises.
     */
    public static boolean isDimensionListed(Set<ResourceLocation> enabledIds, ResourceKey<Level> dimension) {
        return enabledIds.contains(dimension.location());
    }

    /** The live, configured band depth -- see {@link #DEPTH}. */
    public static double depth() {
        return DEPTH.get();
    }

    /** {@link #EXPOSED_FLUID_UPDATES}, or its default when the config is not loaded yet. */
    public static boolean exposedFluidUpdates() {
        try {
            return EXPOSED_FLUID_UPDATES.get();
        } catch (IllegalStateException notLoaded) {
            return true;
        }
    }

    /** {@link #NATIVE_SURFACE}, or its default when the config is not loaded yet. */
    public static boolean nativeSurface() {
        try {
            return NATIVE_SURFACE.get();
        } catch (IllegalStateException notLoaded) {
            return true;
        }
    }

    /** {@link #NATIVE_FEATURES}, or its default when the config is not loaded yet. */
    public static boolean nativeFeatures() {
        try {
            return NATIVE_FEATURES.get();
        } catch (IllegalStateException notLoaded) {
            return true;
        }
    }

    /** {@link #BIOME_TERRAIN}, or its default (on) when the config is not loaded yet. */
    public static boolean biomeTerrain() {
        try {
            return BIOME_TERRAIN.get();
        } catch (IllegalStateException notLoaded) {
            return true;
        }
    }

    /** {@link #BAND_ORES}, or its default (on) when the config is not loaded yet. */
    public static boolean bandOres() {
        try {
            return BAND_ORES.get();
        } catch (IllegalStateException notLoaded) {
            return true;
        }
    }

    /** {@link #NATIVE_LAVA}, or its default (off) when the config is not loaded yet. */
    public static boolean nativeLava() {
        try {
            return NATIVE_LAVA.get();
        } catch (IllegalStateException notLoaded) {
            return false;
        }
    }

    /** {@link #LAVA_POOLS}, or its default ({@code NEW_WORLDS}) when the config is not loaded yet. */
    public static NetherFloorLavaPools.Mode lavaPools() {
        try {
            return LAVA_POOLS.get();
        } catch (IllegalStateException notLoaded) {
            return NetherFloorLavaPools.Mode.NEW_WORLDS;
        }
    }

    /** {@link #FORTRESS}, or its default (on) when the config is not loaded yet. */
    public static boolean fortress() {
        try {
            return FORTRESS.get();
        } catch (IllegalStateException notLoaded) {
            return true;
        }
    }

    /** {@link #FORTRESS_PORTAL}, or its default (on) when the config is not loaded yet. */
    public static boolean fortressPortal() {
        try {
            return FORTRESS_PORTAL.get();
        } catch (IllegalStateException notLoaded) {
            return true;
        }
    }

    /** {@link #FORTRESS_PORTAL_LIT_CHANCE}, or its default when the config is not loaded yet. */
    public static double fortressPortalLitChance() {
        try {
            return FORTRESS_PORTAL_LIT_CHANCE.get();
        } catch (IllegalStateException notLoaded) {
            return NetherFloorOverlayFortressPortal.DEFAULT_LIT_CHANCE;
        }
    }

    /** {@link #BASTION_REMNANT}, or its default (on) when the config is not loaded yet. */
    public static boolean bastionRemnant() {
        try {
            return BASTION_REMNANT.get();
        } catch (IllegalStateException notLoaded) {
            return true;
        }
    }

    /** {@link #NETHER_FOSSIL}, or its default (on) when the config is not loaded yet. */
    public static boolean netherFossil() {
        try {
            return NETHER_FOSSIL.get();
        } catch (IllegalStateException notLoaded) {
            return true;
        }
    }

    /** {@link #RUINED_PORTAL}, or its default (on) when the config is not loaded yet. */
    public static boolean ruinedPortal() {
        try {
            return RUINED_PORTAL.get();
        } catch (IllegalStateException notLoaded) {
            return true;
        }
    }

    /** {@link #PORTAL_FRAME}, or its default (on) when the config is not loaded yet. */
    public static boolean portalFrame() {
        try {
            return PORTAL_FRAME.get();
        } catch (IllegalStateException notLoaded) {
            return true;
        }
    }

    /** {@link #LIT_PORTAL}, or its default (on) when the config is not loaded yet. */
    public static boolean litPortal() {
        try {
            return LIT_PORTAL.get();
        } catch (IllegalStateException notLoaded) {
            return true;
        }
    }

    /** {@link #SPIRE}, or its default (on) when the config is not loaded yet. */
    public static boolean spire() {
        try {
            return SPIRE.get();
        } catch (IllegalStateException notLoaded) {
            return true;
        }
    }

    /** {@link #SPIRE_REGION_CHUNKS}, or its default when the config is not loaded yet. */
    public static int spireRegionChunks() {
        try {
            return SPIRE_REGION_CHUNKS.get();
        } catch (IllegalStateException notLoaded) {
            return DEFAULT_SPIRE_REGION_CHUNKS;
        }
    }

    /** {@link #SPIRE_TEST_EVERY_REGION}, or its default (off) when the config is not loaded yet. */
    public static boolean spireTestEveryRegion() {
        try {
            return SPIRE_TEST_EVERY_REGION.get();
        } catch (IllegalStateException notLoaded) {
            return false;
        }
    }

    /** The chance a region's roll must beat: 1 under {@link #SPIRE_TEST_EVERY_REGION}, else {@link #SPIRE_CHANCE}. */
    public static double spireChance() {
        if (spireTestEveryRegion()) {
            return 1.0;
        }
        try {
            return SPIRE_CHANCE.get();
        } catch (IllegalStateException notLoaded) {
            return DEFAULT_SPIRE_CHANCE;
        }
    }
}
