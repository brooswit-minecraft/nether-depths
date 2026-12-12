package io.github.brooswitminecraft.netherdepths;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * MINECRAFT-632: a "no-boot" structural check of
 * {@code nether_floor_generic_overworld.json} -- same technique as
 * {@code NetherFloorOverworldPresetDatapackContractTest} (plain
 * {@code com.google.gson} reading the real shipped datapack JSON off the
 * test classpath as text, no Minecraft/NeoForge class referenced at all,
 * no registry/modlauncher bootstrap).
 *
 * <p>This is the "integration-path" check for the ticket's actual claim:
 * the Nether floor can activate under vanilla's own {@code minecraft:noise}
 * chunk generator TYPE (not this mod's {@code netherdepths:nether_floor_noise}
 * subclass) by substituting only the {@code biome_source} field -- the
 * exact substitution {@code NetherFloorOverworldPreset#isGenericNetherFloorBiomeSource}
 * now keys the generalized activation check on. Confirms the shipped JSON
 * actually uses vanilla's generator type (not a custom one) with our
 * biome source type plugged in, and that the Nether/End entries remain
 * vanilla's own, completely untouched -- the same real/End contract
 * {@code NetherFloorOverworldPresetDatapackContractTest} already checks for
 * the original preset.
 *
 * <p><b>What this does NOT cover</b> (needs the real engine, left to
 * Tayne's Zippy sandbox verification per the ticket -- see
 * {@code docs/overworld-generic-generator-support.md}): whether NeoForge's
 * datapack loader actually accepts this JSON as well-formed, whether this
 * preset's {@code minecraft:overworld} entry actually generates Nether
 * terrain below the seam and vanilla Overworld terrain above it when
 * played, and the one known, DOCUMENTED gap this specific generic path has
 * versus the original preset: vanilla Nether biomes' own native glowstone
 * decoration below the seam is not write-guarded here, because that guard
 * lives in {@code NetherFloorNoiseChunkGenerator#applyBiomeDecoration},
 * which this preset's vanilla-type generator never runs.
 */
class NetherFloorGenericOverworldPresetDatapackContractTest {

    private static final String RESOURCE_PATH =
            "/data/netherdepths/worldgen/world_preset/nether_floor_generic_overworld.json";

    private static JsonObject loadPresetJson() throws IOException {
        try (InputStream in = NetherFloorGenericOverworldPresetDatapackContractTest.class.getResourceAsStream(RESOURCE_PATH)) {
            assertNotNull(in, "could not find " + RESOURCE_PATH + " on the test classpath");
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    private static JsonObject dimension(JsonObject preset, String dimensionId) {
        JsonObject dimensions = preset.getAsJsonObject("dimensions");
        assertNotNull(dimensions, "preset JSON has no \"dimensions\" object");
        JsonObject dimension = dimensions.getAsJsonObject(dimensionId);
        assertNotNull(dimension, "preset JSON has no \"" + dimensionId + "\" dimension entry");
        return dimension;
    }

    private static JsonObject generator(JsonObject dimension) {
        JsonObject generator = dimension.getAsJsonObject("generator");
        assertNotNull(generator, "dimension entry has no \"generator\" object");
        return generator;
    }

    @Test
    void overworldEntryUsesVanillasOwnNoiseGeneratorTypeNotOurCustomSubclass() throws IOException {
        JsonObject preset = loadPresetJson();
        JsonObject generator = generator(dimension(preset, "minecraft:overworld"));
        assertEquals("minecraft:noise", generator.get("type").getAsString(),
                "the generic demo must activate under vanilla's own minecraft:noise generator type, "
                        + "not netherdepths:nether_floor_noise, to actually demonstrate generator-class independence");
    }

    @Test
    void overworldEntrysBiomeSourceIsOurRegisteredNetherFloorBiomeSourceType() throws IOException {
        JsonObject preset = loadPresetJson();
        JsonObject biomeSource = generator(dimension(preset, "minecraft:overworld")).getAsJsonObject("biome_source");
        assertNotNull(biomeSource, "overworld generator has no \"biome_source\" object");
        assertEquals("netherdepths:nether_floor_biome_source", biomeSource.get("type").getAsString());
    }

    @Test
    void overworldEntrysBiomeSourceDeclaresTheMinYTheNewGenericBandMachineryReadsBackOff() throws IOException {
        JsonObject preset = loadPresetJson();
        JsonObject biomeSource = generator(dimension(preset, "minecraft:overworld")).getAsJsonObject("biome_source");
        assertEquals(-64, biomeSource.get("min_y").getAsInt(),
                "this demo's own min_y must match the noise settings it reuses (netherdepths:nether_floor_overworld, min_y=-64)");
    }

    @Test
    void netherDimensionUsesVanillaNetherNoiseSettings() throws IOException {
        JsonObject preset = loadPresetJson();
        assertEquals("minecraft:nether", generator(dimension(preset, "minecraft:the_nether")).get("settings").getAsString(),
                "nether_floor_generic_overworld's the_nether entry must stay on vanilla's own minecraft:nether noise settings");
    }

    @Test
    void endDimensionUsesVanillaEndNoiseSettings() throws IOException {
        JsonObject preset = loadPresetJson();
        assertEquals("minecraft:end", generator(dimension(preset, "minecraft:the_end")).get("settings").getAsString(),
                "nether_floor_generic_overworld's the_end entry must stay on vanilla's own minecraft:end noise settings");
    }

    @Test
    void netherAndEndDimensionsUseVanillasOwnNoiseGeneratorType() throws IOException {
        JsonObject preset = loadPresetJson();
        assertEquals("minecraft:noise", generator(dimension(preset, "minecraft:the_nether")).get("type").getAsString());
        assertEquals("minecraft:noise", generator(dimension(preset, "minecraft:the_end")).get("type").getAsString());
    }
}
