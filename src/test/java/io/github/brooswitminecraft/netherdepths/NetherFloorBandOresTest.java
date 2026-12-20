package io.github.brooswitminecraft.netherdepths;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * No-boot checks of the band's deepslate ore deposits ({@link NetherFloorBandOres}): proportions, biome weighting,
 * the substrate rule, the seed slots, and that the shipped data files say what the table says.
 */
class NetherFloorBandOresTest {

    private static final String DATA = "/data/netherdepths/";

    private static NetherFloorBandOres.Ore ore(String name) {
        return NetherFloorBandOres.ORES.stream().filter(o -> o.name().equals(name)).findFirst().orElseThrow();
    }

    @Test
    void depositsAreTheEightDeepslateOres() {
        Set<String> blocks = new HashSet<>();
        for (NetherFloorBandOres.Ore o : NetherFloorBandOres.ORES) {
            assertTrue(o.block().startsWith("minecraft:deepslate_") && o.block().endsWith("_ore"), o.block());
            assertEquals("minecraft:deepslate_" + o.name() + "_ore", o.block());
            blocks.add(o.block());
        }
        assertEquals(Set.of("minecraft:deepslate_coal_ore", "minecraft:deepslate_copper_ore", "minecraft:deepslate_iron_ore",
                "minecraft:deepslate_gold_ore", "minecraft:deepslate_redstone_ore", "minecraft:deepslate_lapis_ore",
                "minecraft:deepslate_diamond_ore", "minecraft:deepslate_emerald_ore"), blocks);
    }

    @Test
    void proportionsGoFromCommonToRareInEveryBiome() {
        for (String biome : NetherFloorBandOres.BIOMES) {
            double coal = ore("coal").blocksPerChunk(biome);
            double copper = ore("copper").blocksPerChunk(biome);
            double iron = ore("iron").blocksPerChunk(biome);
            double gold = ore("gold").blocksPerChunk(biome);
            double redstone = ore("redstone").blocksPerChunk(biome);
            double lapis = ore("lapis").blocksPerChunk(biome);
            double diamond = ore("diamond").blocksPerChunk(biome);
            double emerald = ore("emerald").blocksPerChunk(biome);
            double leastCommon = Math.min(coal, Math.min(copper, iron));
            double mostMedium = Math.max(gold, Math.max(redstone, lapis));
            double leastMedium = Math.min(gold, Math.min(redstone, lapis));
            assertTrue(leastCommon > mostMedium, biome + ": coal, copper and iron above gold, redstone and lapis");
            assertTrue(leastMedium > diamond, biome + ": gold, redstone and lapis above diamond");
            assertTrue(diamond > emerald, biome + ": diamond above emerald");
            assertTrue(emerald > 0, biome + ": emerald still present");
            assertTrue(ore("diamond").veinsPerChunk(biome) <= 3, biome + ": diamond stays rare");
            assertTrue(ore("emerald").veinsPerChunk(biome) < ore("diamond").veinsPerChunk(biome),
                    biome + ": fewer emerald veins than diamond veins");
        }
    }

    @Test
    void everyBiomeGetsEveryOreAndBasaltDeltasAreRichest() {
        String richest = NetherFloorBandOres.RICHEST_BIOME;
        assertTrue(NetherFloorBandOres.BIOMES.contains(richest));
        for (NetherFloorBandOres.Ore o : NetherFloorBandOres.ORES) {
            for (String biome : NetherFloorBandOres.BIOMES) {
                assertTrue(o.veinsPerChunk(biome) > 0, o.name() + " in " + biome);
                if (!biome.equals(richest)) {
                    assertTrue(o.veinsPerChunk(richest) >= 1.5 * o.veinsPerChunk(biome),
                            o.name() + ": Basalt Deltas at least half again as rich as " + biome);
                }
            }
        }
        for (String biome : NetherFloorBandOres.BIOMES) {
            if (!biome.equals(richest)) {
                assertTrue(NetherFloorBandOres.blocksPerChunk(richest) >= 1.9 * NetherFloorBandOres.blocksPerChunk(biome),
                        "Basalt Deltas about twice as rich in all as " + biome);
                assertEquals(NetherFloorBandOres.blocksPerChunk("nether_wastes"), NetherFloorBandOres.blocksPerChunk(biome),
                        "the other four biomes share the base deposits");
            }
        }
    }

    @Test
    void depositsReplaceOnlyTheBandsGeneratedNetherStone() {
        for (String id : List.of("minecraft:netherrack", "minecraft:basalt", "minecraft:blackstone", "minecraft:soul_soil")) {
            assertTrue(NetherFloorBandOres.replaceable(id), id);
        }
        for (String id : List.of("minecraft:bedrock", "minecraft:deepslate", "minecraft:cobbled_deepslate",
                "minecraft:sculk", "minecraft:sculk_vein", "minecraft:sculk_catalyst", "minecraft:sculk_shrieker",
                "minecraft:stone", "minecraft:tuff", "minecraft:air", "minecraft:cave_air", "minecraft:lava",
                "minecraft:water", "minecraft:soul_sand", "minecraft:magma_block",
                "minecraft:glowstone", "minecraft:nether_gold_ore", "minecraft:nether_quartz_ore",
                "minecraft:ancient_debris", "minecraft:polished_blackstone_bricks", "minecraft:gilded_blackstone",
                "minecraft:chiseled_polished_blackstone", "minecraft:polished_basalt", "minecraft:nether_bricks",
                "minecraft:bone_block", "minecraft:obsidian", "minecraft:crying_obsidian", "minecraft:crimson_nylium",
                "minecraft:warped_nylium", "minecraft:deepslate_diamond_ore")) {
            assertFalse(NetherFloorBandOres.replaceable(id), id);
        }
    }

    @Test
    void seedSlotsAreTheirOwn() {
        List<String> paths = NetherFloorBandOres.placedFeaturePaths();
        assertEquals(2 * NetherFloorBandOres.ORES.size(), paths.size());
        assertEquals(paths.size(), new HashSet<>(paths).size(), "one slot per placed feature");
        assertTrue(NetherFloorBandOres.SEED_SLOT >= NetherFloorFeatureInventory.GLOWSTONE_SEED_SLOT + 100,
                "past the glowstone slots");
        for (Map<Integer, List<String>> steps : NetherFloorFeatureInventory.VANILLA.values()) {
            assertFalse(steps.containsKey(NetherFloorBandOres.SEED_STEP), "no Nether biome feature shares the ore step");
        }
        assertEquals("band_ore_coal", paths.get(0));
        assertEquals("band_ore_coal_basalt_deltas", paths.get(NetherFloorBandOres.ORES.size()));
    }

    @Test
    void substrateTagMatchesTheRule() throws IOException {
        JsonObject tag = load(DATA + "tags/block/band_ore_replaceable.json");
        Set<String> values = new HashSet<>();
        for (JsonElement e : tag.getAsJsonArray("values")) {
            values.add(e.getAsString());
        }
        assertEquals(NetherFloorBandOres.SUBSTRATE, values);
        assertFalse(tag.has("replace") && tag.get("replace").getAsBoolean());
    }

    @Test
    void configuredFeaturesMatchTheTable() throws IOException {
        for (NetherFloorBandOres.Ore o : NetherFloorBandOres.ORES) {
            JsonObject feature = load(DATA + "worldgen/configured_feature/" + o.baseFeature() + ".json");
            assertEquals("minecraft:ore", feature.get("type").getAsString(), o.name());
            JsonObject config = feature.getAsJsonObject("config");
            assertEquals(o.size(), config.get("size").getAsInt(), o.name());
            assertEquals(0.0, config.get("discard_chance_on_air_exposure").getAsDouble(), o.name()
                    + ": no reads outside the vein, so a chunk's ores never depend on its neighbours");
            JsonArray targets = config.getAsJsonArray("targets");
            assertEquals(1, targets.size(), o.name());
            JsonObject target = targets.get(0).getAsJsonObject();
            assertEquals(o.block(), target.getAsJsonObject("state").get("Name").getAsString());
            assertEquals("minecraft:tag_match", target.getAsJsonObject("target").get("predicate_type").getAsString());
            assertEquals(NetherFloorBandOres.SUBSTRATE_TAG, target.getAsJsonObject("target").get("tag").getAsString());
        }
    }

    @Test
    void placedFeaturesMatchTheTable() throws IOException {
        for (NetherFloorBandOres.Ore o : NetherFloorBandOres.ORES) {
            checkPlaced(o, o.baseFeature(), o.count(), o.chance(), Set.of("minecraft:nether_wastes",
                    "minecraft:soul_sand_valley", "minecraft:basalt_deltas", "minecraft:crimson_forest", "minecraft:warped_forest"));
            checkPlaced(o, o.deltasFeature(), o.deltasCount(), o.deltasChance(), Set.of("minecraft:basalt_deltas"));
        }
    }

    private static void checkPlaced(NetherFloorBandOres.Ore o, String path, int count, int chance, Set<String> biomes)
            throws IOException {
        JsonObject placed = load(DATA + "worldgen/placed_feature/" + path + ".json");
        assertEquals("netherdepths:" + o.baseFeature(), placed.get("feature").getAsString(), path);
        JsonArray mods = placed.getAsJsonArray("placement");
        int seenCount = -1;
        int seenChance = 1;
        boolean inSquare = false;
        boolean fullBand = false;
        Set<String> seenBiomes = null;
        for (JsonElement e : mods) {
            JsonObject m = e.getAsJsonObject();
            switch (m.get("type").getAsString()) {
                case "minecraft:count" -> seenCount = m.get("count").getAsInt();
                case "minecraft:rarity_filter" -> seenChance = m.get("chance").getAsInt();
                case "minecraft:in_square" -> inSquare = true;
                case "minecraft:height_range" -> {
                    JsonObject h = m.getAsJsonObject("height");
                    fullBand = h.get("type").getAsString().equals("minecraft:uniform")
                            && h.getAsJsonObject("min_inclusive").get("above_bottom").getAsInt() == 0
                            && h.getAsJsonObject("max_inclusive").get("below_top").getAsInt() == 0;
                }
                case "netherdepths:band_biome" -> {
                    seenBiomes = new HashSet<>();
                    JsonElement b = m.get("biomes");
                    if (b.isJsonArray()) {
                        for (JsonElement x : b.getAsJsonArray()) {
                            seenBiomes.add(x.getAsString());
                        }
                    } else {
                        seenBiomes.add(b.getAsString());
                    }
                }
                default -> throw new AssertionError(path + ": unexpected modifier " + m);
            }
        }
        assertEquals(count, seenCount, path + " count");
        assertEquals(chance, seenChance, path + " rarity");
        assertTrue(inSquare, path + " in_square");
        assertTrue(fullBand, path + " spans the band (band-relative above_bottom 0 to below_top 0)");
        assertEquals(biomes, seenBiomes, path + " biomes");
        assertEquals("netherdepths:band_biome", mods.get(mods.size() - 1).getAsJsonObject().get("type").getAsString(),
                path + ": biome checked last, at the vein's own position");
    }

    private static JsonObject load(String resource) throws IOException {
        try (InputStream in = NetherFloorBandOresTest.class.getResourceAsStream(resource)) {
            assertNotNull(in, resource);
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }
}
