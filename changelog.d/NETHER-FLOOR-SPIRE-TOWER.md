bump: minor

### Changed
- The Nether Spire is now a hollow, walkable dungeon tower. A doorway at the natural surface
  leads in; a spiral stair round a central newel climbs through storeys every 6 rows with
  exactly 3 clear rows over every tread, every storey having a way up and a way down, down into
  the carved band. The route is walkable both ways with no jumping, mining or flying. Some
  storeys below the entrance get a seeded side mini-dungeon of connected rooms and passages,
  small and short high up and larger and longer with depth (at most 6 rooms, 40 blocks from the
  centre). Dungeons carve only solid rock and never place a block into natural air, so where one
  meets a cave, the band or the open Overworld that opening stays a way in; a dungeon ends before an
  aquifer's lava or water instead of running through it, and a pocket the planner misses is sealed
  with blackstone, never drained into it. Dead ends are fine. A dungeon too far from a
  nearby structure's start to check it from every chunk is left out whole, never built in part. Optional side rooms
  branch off the wider storeys and never stand on the route. The silhouette keeps its root in
  the band and its tip at `min(surface + 100, build height - 1)`; the cone above the surface is
  a little fuller so the upper storeys have room, and is solid above the last storey at least 3
  blocks wide inside. A site with no room for the entrance gets no spire; a tower with no
  dungeon that fits is still built. Another structure across the stair core or the entrance
  corridor rejects the whole spire, so the route is never cut; one across a side dungeon only
  notches it. Spires already saved keep building as the original solid spire.
- Features keep out of a spire's blocks while chunks decorate: a geode, lake or tree from the chunk
  next door no longer carves through a side dungeon's floor after it is built, or leaves a cavity
  there first that the dungeon took for natural air, so a dungeon that is kept stays connected
  room to room whichever chunk generates first. Caves the world was carved with stay open.
- `/netherdepths spire` reports the tower's layout and walks its route on the world's actual
  blocks; `/netherdepths spire candidates` lists the entrance and the side dungeons.
