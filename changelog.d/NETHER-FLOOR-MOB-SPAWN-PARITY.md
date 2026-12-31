bump: patch

### Fixed
- Below the seam, monster spawns now come only from the real Nether biome
  there. Nether Depths used to add the `nether_wastes` monster list on top,
  which doubled Nether Wastes' own entries. It also put ghasts, zombified
  piglins and piglins into Crimson Forest, Warped Forest, Soul Sand Valley,
  Basalt Deltas, fortresses and preserved Deep Dark, and crowded out
  fortress blazes. The extra list is still added where the biome below the
  seam is an Overworld biome that is not Deep Dark.
