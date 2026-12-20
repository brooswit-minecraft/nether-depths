package io.github.brooswitminecraft.netherdepths;

/**
 * Marks a structure that generates only inside the Overworld overlay's carved band: the overlay fortress,
 * bastion remnant, Nether fossil and Nether ruined portal. While a start of one of these places its pieces,
 * every block it sets is recorded ({@link NetherFloorFortressWrites}), so the overlay passes that run after
 * structures (the near-seam carve, the Nether surface, quartz, the optional lava sea and band features)
 * leave those blocks exactly as the structure wrote them.
 */
public interface NetherFloorOverlayStructure {

    /**
     * Whether the structure's pieces read the terrain while placing (pillars filled down to the floor, a ruined
     * portal's netherrack spread). Such pieces see the band's final terrain where it is not carved yet
     * ({@link NetherFloorOverlayFinalTerrain}); pieces that never read terrain get the level unchanged.
     */
    default boolean readsFinalTerrain() {
        return true;
    }
}
