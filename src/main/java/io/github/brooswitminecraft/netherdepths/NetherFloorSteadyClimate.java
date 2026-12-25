package io.github.brooswitminecraft.netherdepths;

import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.levelgen.DensityFunction;

/**
 * Whether a world's climate gives the same answer for the same position at any time. Minecraft's own density
 * functions do. A terrain mod's may not: FreeTerraForged 1.0.0 replaces the climate with functions that read its
 * terrain cache, and those answer slightly differently before an area's terrain exists than after. So only a climate
 * built from nothing but Minecraft's own functions counts as steady; anything else is treated as able to change.
 */
final class NetherFloorSteadyClimate {

    private NetherFloorSteadyClimate() {
    }

    static boolean isSteady(Climate.Sampler sampler) {
        return isVanilla(sampler.temperature()) && isVanilla(sampler.humidity()) && isVanilla(sampler.continentalness())
                && isVanilla(sampler.erosion()) && isVanilla(sampler.depth()) && isVanilla(sampler.weirdness());
    }

    /** True when {@code function} and every function inside it is one of Minecraft's own classes. */
    static boolean isVanilla(DensityFunction function) {
        boolean[] vanilla = {isVanillaClass(function.getClass())};
        function.mapAll(part -> {
            vanilla[0] &= isVanillaClass(part.getClass());
            return part;
        });
        return vanilla[0];
    }

    private static boolean isVanillaClass(Class<?> type) {
        return type.getName().startsWith("net.minecraft.");
    }
}
