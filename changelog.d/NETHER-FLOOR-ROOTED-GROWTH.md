bump: patch

### Fixed
- Huge Nether fungi, vegetation and discrete formations rooted in the Nether
  floor can finish growing above the local band boundary, instead of ending
  in a flat clipped top. Terrain, lava and ore placement remain band-limited;
  growth cannot excavate ordinary Overworld rock or overwrite protected
  structures or Deep Dark.
- Nether fortresses, bastions, fossils and Nether-style ruined portal templates
  can extend above the band while their roots stay in it and their complete
  geometry fits the world's build height. Fortress portal frames still observe
  the below-Y-zero portal limit.
