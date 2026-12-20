package io.github.brooswitminecraft.netherdepths.qamixin;

import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.world.level.levelgen.WorldOptions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * QA branch qa/deep-landmark only, never merged or shipped. Vanilla's game test server always makes its
 * throwaway world with seed 0; this lets {@code QaDeepLandmarkSetup} give it the seed the QA run asks for.
 */
@Mixin(GameTestServer.class)
public interface QaGameTestServerAccessor {

    @Accessor("WORLD_OPTIONS")
    @Mutable
    static void netherdepths$setWorldOptions(WorldOptions options) {
        throw new AssertionError();
    }

    @Accessor("WORLD_OPTIONS")
    static WorldOptions netherdepths$worldOptions() {
        throw new AssertionError();
    }
}
