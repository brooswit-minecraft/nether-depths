package io.github.brooswitminecraft.netherdepths.mixin;

import io.github.brooswitminecraft.netherdepths.NetherFloorFortressWrites;
import io.github.brooswitminecraft.netherdepths.NetherFloorOverlayFortressStructure;
import io.github.brooswitminecraft.netherdepths.NetherFloorSpireReservation;
import io.github.brooswitminecraft.netherdepths.NetherFloorSpireStructure;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * While an overlay fortress or Nether Spire start places its pieces in a chunk, hands them a level that records
 * every block they set ({@link NetherFloorFortressWrites}). Every other structure gets its level unchanged. Every
 * structure gets the level from under the decoration's Nether Spire reservation ({@link NetherFloorSpireReservation}).
 */
@Mixin(StructureStart.class)
public abstract class StructureStartFortressWritesMixin {

    @ModifyVariable(method = "placeInChunk", at = @At("HEAD"), argsOnly = true)
    private WorldGenLevel netherdepths$recordOverlayFortressWrites(WorldGenLevel level) {
        // Every structure writes under its own rules; only features are kept out of the spires.
        level = NetherFloorSpireReservation.unwrapped(level);
        StructureStart start = (StructureStart) (Object) this;
        return start.getStructure() instanceof NetherFloorOverlayFortressStructure
                || start.getStructure() instanceof NetherFloorSpireStructure
                ? NetherFloorFortressWrites.recording(level)
                : level;
    }
}
