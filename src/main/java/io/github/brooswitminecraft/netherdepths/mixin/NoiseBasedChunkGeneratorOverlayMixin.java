package io.github.brooswitminecraft.netherdepths.mixin;

import io.github.brooswitminecraft.netherdepths.NetherFloorOverlayBiomes;
import io.github.brooswitminecraft.netherdepths.NetherFloorOverlayRegistry;
import io.github.brooswitminecraft.netherdepths.NetherFloorOverlayTerrain;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.biome.BiomeResolver;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.concurrent.CompletableFuture;

/**
 * MINECRAFT-632 (John's follow-up, comment 58136): "evaluate the smallest
 * isolated generation hook... scoped to new Overworld chunks and the
 * configured bottom band. Keep the selected generator/settings and
 * above-band output intact." This is that hook's terrain and biome half,
 * targeting vanilla's own {@link NoiseBasedChunkGenerator} directly (the
 * exact class an operator's own already-selected, untouched dimension
 * JSON instantiates for {@code minecraft:noise} -- see
 * {@code docs/overworld-generic-generator-support.md}'s and this ticket's
 * own investigation of this environment's decompiled sources for why that
 * class, specifically, is the right target).
 *
 * <p>Both injections are deliberately the thinnest possible glue: a single
 * {@link NetherFloorOverlayRegistry#activeFor} lookup (a plain map read,
 * populated once per level load by {@link NetherFloorOverlayRegistry#onLevelLoad},
 * never recomputed per-chunk/per-block) decides whether anything happens
 * at all. When it returns {@code null} -- not opted in for this level,
 * wrong generator class, or a failed fail-safe bounds check -- every
 * method below is a no-op, including for the real vanilla Nether and End
 * (which also run {@link NoiseBasedChunkGenerator} but are never
 * registered, since {@link NetherFloorOverlayRegistry#prime} hard-gates on
 * {@code minecraft:overworld}). The actual decision logic
 * ({@link NetherFloorOverlayTerrain}/{@link NetherFloorOverlayBiomes}) is
 * plain, mixin-free, and unit-testable on its own; nothing testable lives
 * in this class.
 *
 * <p><b>Why {@code fillFromNoise}'s RETURN, not the private {@code doFill}
 * it delegates to:</b> {@code fillFromNoise} is public, and its own body
 * either returns an already-completed future (the degenerate
 * zero-height-cells case) or {@code CompletableFuture.supplyAsync(...)} --
 * injecting at {@code RETURN} fires when that future OBJECT is constructed
 * (both branches), so this wraps it with {@code .thenApply(...)} to run
 * the actual overlay strictly after the real async fill work the wrapped
 * future represents has completed, whichever branch produced it, without
 * needing to inject into the private {@code doFill} this method delegates
 * to at all.
 *
 * <p><b>Why {@code doCreateBiomes}'s local {@code BiomeResolver}, not a
 * parameter or the method's own return:</b> {@code doCreateBiomes} is
 * {@code void} (it writes into {@code chunk} itself via
 * {@code chunk.fillBiomesFromNoise(biomeResolver, sampler)}) and receives
 * no resolver as a parameter -- the resolver is built as a local
 * (ultimately wrapping {@code this.biomeSource}, the operator's own
 * installed biome source, untouched) a few lines before that call.
 * {@code @ModifyVariable} intercepts that exact local the moment it is
 * stored, substituting a wrapper that defers to the original everywhere
 * at/above the seam and only overrides below it -- so the operator's own
 * biome source is never replaced, only consulted first.
 */
@Mixin(NoiseBasedChunkGenerator.class)
public abstract class NoiseBasedChunkGeneratorOverlayMixin {

    @Inject(method = "fillFromNoise", at = @At("RETURN"), cancellable = true)
    private void netherdepths$applyTerrainOverlay(
            Blender blender,
            RandomState randomState,
            StructureManager structureManager,
            ChunkAccess chunk,
            CallbackInfoReturnable<CompletableFuture<ChunkAccess>> cir) {
        NetherFloorOverlayRegistry.Entry entry = NetherFloorOverlayRegistry.activeFor((ChunkGenerator) (Object) this);
        if (entry == null) {
            return;
        }
        CompletableFuture<ChunkAccess> original = cir.getReturnValue();
        cir.setReturnValue(original.thenApply(result -> {
            NetherFloorOverlayTerrain.applyOverlay(entry, randomState, result);
            return result;
        }));
    }

    @ModifyVariable(method = "doCreateBiomes", at = @At(value = "STORE"), ordinal = 0)
    private BiomeResolver netherdepths$wrapBiomeResolver(BiomeResolver biomeResolver) {
        NetherFloorOverlayRegistry.Entry entry = NetherFloorOverlayRegistry.activeFor((ChunkGenerator) (Object) this);
        return entry == null ? biomeResolver : NetherFloorOverlayBiomes.wrap(biomeResolver, entry);
    }
}
