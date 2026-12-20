bump: minor

### Changed
- The Nether Spire is now a hollow, walkable dungeon tower. A doorway at the natural surface
  leads in; a spiral stair round a central newel climbs through storeys every 6 rows with
  exactly 3 clear rows over every tread, every storey having a way up and a way down; a lower
  exit corridor (with stairs where it changes height) opens onto open floor in the carved
  band. The route is walkable both ways with no jumping, mining or flying. Optional side rooms
  branch off the wider storeys and never stand on the route. The silhouette keeps its root in
  the band and its tip at `min(surface + 100, build height - 1)`; the cone above the surface is
  a little fuller so the upper storeys have room, and is solid above the last storey at least 3
  blocks wide inside. A site with no room for the entrance or the exit gets no spire. Another
  structure across the stair core or either corridor rejects the whole spire, so the route is
  never cut. Spires already saved keep building as the original solid spire.
- `/netherdepths spire` reports the tower's layout and walks its route on the world's actual
  blocks; `/netherdepths spire candidates` lists the entrance and lower exit landing.
