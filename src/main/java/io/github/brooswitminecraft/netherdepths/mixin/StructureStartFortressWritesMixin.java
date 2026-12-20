package io.github.brooswitminecraft.netherdepths.mixin;

import io.github.brooswitminecraft.netherdepths.NetherFloorFortressWrites;
import io.github.brooswitminecraft.netherdepths.NetherFloorOverlayFinalTerrain;
import io.github.brooswitminecraft.netherdepths.NetherFloorOverlayStructure;
import io.github.brooswitminecraft.netherdepths.NetherFloorSpireReservation;
import io.github.brooswitminecraft.netherdepths.NetherFloorSpireStructure;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * While an overlay structure start ({@link NetherFloorOverlayStructure}: fortress, bastion remnant, Nether
 * fossil, Nether ruined portal) places its pieces in a chunk, hands them a level that records every block they
 * set ({@link NetherFloorFortressWrites}), reading the band's final terrain where it is not carved yet when the
 * structure reads terrain ({@link NetherFloorOverlayFinalTerrain}). A Nether Spire start ({@link NetherFloorSpireStructure})
 * also records its writes, on the level as given. Every other structure gets its level unchanged. Every structure
 * gets the level from under the decoration's Nether Spire reservation ({@link NetherFloorSpireReservation}).
 */
@Mixin(StructureStart.class)
public abstract class StructureStartFortressWritesMixin {

    @ModifyVariable(method = "placeInChunk", at = @At("HEAD"), argsOnly = true)
    private WorldGenLevel netherdepths$recordOverlayStructureWrites(WorldGenLevel level) {
        // Every structure writes under its own rules; only features are kept out of the spires.
        level = NetherFloorSpireReservation.unwrapped(level);
        StructureStart start = (StructureStart) (Object) this;
        if (start.getStructure() instanceof NetherFloorSpireStructure) {
            return NetherFloorFortressWrites.recording(level);
        }
        if (!(start.getStructure() instanceof NetherFloorOverlayStructure overlay)) {
            return level;
        }
        WorldGenLevel reads = overlay.readsFinalTerrain() ? NetherFloorOverlayFinalTerrain.view(level) : level;
        return NetherFloorFortressWrites.recording(reads);
    }
}
