package io.github.brooswitminecraft.netherdepths;

import net.minecraft.core.Holder;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;

import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * MINECRAFT-632 review (self-review kickback on de052d7): a fast, no-boot
 * regression for {@link NetherFloorOverlayFeatures#dispatch} -- the
 * registry-lookup -&gt; null-check -&gt; delegate decision extracted out of
 * {@code ChunkGeneratorDecorationGuardMixin}'s own {@code @Inject} body
 * into this plain, independently testable method. {@code dispatch} itself
 * never touches {@link NetherFloorOverlayRegistry} (the Mixin resolves the
 * one real {@code Entry} and passes it in, nullable), so both branches are
 * exercised here with a synthetic {@code Entry}/{@code null} and no real
 * {@code ChunkGenerator} registry key needed at all.
 *
 * <p><b>What this does NOT cover</b> (needs the real engine): whether the
 * real Mixin class itself is correctly woven at ModLauncher boot time, and
 * whether {@code NetherFloorOverlayRegistry#activeFor} itself resolves the
 * right {@code Entry} for a real generator instance -- both remain Tayne's
 * Zippy verification, consistent with every other "needs the real engine"
 * case already documented across this ticket.
 */
class NetherFloorOverlayFeaturesDispatchTest {

    private static WorldGenLevel inertLevel() {
        InvocationHandler handler = (proxy, method, args) -> {
            throw new AssertionError("dispatch(..., null) must be a complete no-op -- WorldGenLevel#"
                    + method.getName() + " must never be called");
        };
        return (WorldGenLevel) Proxy.newProxyInstance(
                WorldGenLevel.class.getClassLoader(), new Class<?>[] {WorldGenLevel.class}, handler);
    }

    @Test
    void aNullEntryIsACompleteNoOp() {
        int[] placerCalls = {0};
        NetherFloorOverlayFeatures.dispatch(inertLevel(), null, new ChunkPos(0, 0), null,
                (feature, level, generator, random, pos) -> {
                    placerCalls[0]++;
                    return true;
                });

        assertEquals(0, placerCalls[0], "the placer must never be invoked when there is no active Entry");
    }

    @Test
    void aPresentEntryDelegatesExactlyOnceWithThatSameEntrysOwnFeature() {
        Holder<PlacedFeature> featurePlaceholder = Holder.direct(null);
        NetherFloorOverlayRegistry.Entry entry = new NetherFloorOverlayRegistry.Entry(
                new NetherFloorOverworldPreset.Bounds(-64.0, 0.0), null, null, featurePlaceholder);

        java.util.List<Holder<PlacedFeature>> seenFeatures = new java.util.ArrayList<>();
        NetherFloorOverlayFeatures.dispatch(inertLevelAllowingGetters(), null, new ChunkPos(2, 3), entry,
                (feature, level, generator, random, pos) -> {
                    seenFeatures.add(feature);
                    return true;
                });

        assertEquals(1, seenFeatures.size(), "exactly one delegated placement call when an Entry is present");
        assertSame(featurePlaceholder, seenFeatures.get(0), "must delegate with the SAME Entry's own feature holder");
    }

    /** Unlike {@link #inertLevel()}, {@code dispatch} with a present Entry legitimately reads {@code getMinBuildHeight()}/{@code getSeed()} before handing off to the placer (see {@code NetherFloorOverlayFeaturesIntegrationPathTest}'s own fake level for why those two calls alone are safe). */
    private static WorldGenLevel inertLevelAllowingGetters() {
        InvocationHandler handler = (proxy, method, args) -> switch (method.getName()) {
            case "getMinBuildHeight" -> -64;
            case "getSeed" -> 0L;
            default -> throw new AssertionError("unexpected WorldGenLevel#" + method.getName() + " call");
        };
        return (WorldGenLevel) Proxy.newProxyInstance(
                WorldGenLevel.class.getClassLoader(), new Class<?>[] {WorldGenLevel.class}, handler);
    }
}
