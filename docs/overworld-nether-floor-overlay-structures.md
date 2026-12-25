# Overlay bastions, fossils and ruined portals

The `/netherdepths` commands below are only in the QA build, see `qa-build.md`.

Three more overlay-only Nether structures sit beside the overlay fortress
(`overworld-nether-floor-overlay-fortress.md`) in the Overworld Nether-floor overlay's band:

| Structure | Id | Config (default on) | Built from |
| --- | --- | --- | --- |
| Bastion remnant | `netherdepths:nether_floor_overlay_bastion_remnant` | `netherFloorOverlayBastionRemnant` | Vanilla's `minecraft:bastion/starts` jigsaw pools and loot |
| Nether fossil | `netherdepths:nether_floor_overlay_nether_fossil` | `netherFloorOverlayNetherFossil` | Vanilla's `NetherFossilPieces` |
| Ruined portal (Nether) | `netherdepths:nether_floor_overlay_ruined_portal` | `netherFloorOverlayRuinedPortal` | Vanilla's `RuinedPortalPiece`, Nether setup |

The real Nether, the `nether_floor_overworld` preset and its four adapters are unchanged.
Turning a switch off only affects chunks generated afterwards.

## Rules shared by all three

1. **Overlay only.** No start unless the generator is a `NoiseBasedChunkGenerator` that is not
   the preset's and the overlay is registered and on for this dimension. With the overlay off,
   in the real Nether and in the preset world, none of them can start. That is the control.
2. **The band's own biome decides.** The structure set is spread over Overworld biomes, so the
   attempt runs everywhere; the start then checks the biome the overlay resolves in the band
   against vanilla's tag (`#minecraft:has_structure/bastion_remnant`, `.../nether_fossil`,
   `.../ruined_portal_nether`).
3. **Band-relative height.** Vanilla's Nether heights are mapped onto the band from its lower
   edge (Nether Y 0 is the band's lowest row).
4. **Fit against the actual carve and world height.** The common base and start floor of a
   bastion are rooted in the carved band, and the terrain-reading root of a fossil or ruined
   portal remains in the unblended band. Upper geometry may extend beyond the band; every
   complete piece box must fit the real world's build height.
5. **Clear of Deep Dark.** Every quart cell in, under and two cells around each piece is
   checked against the Overworld biome source; one Deep Dark cell rejects the start.
6. **Writes are kept.** Each structure's `placeInChunk` writes are recorded per chunk, like the
   fortress's. The margin carve, native lava, band features, Nether surface rules and quartz
   skip recorded blocks.
7. **No chunk loading.** Starts only use noise and biome samples; nothing is force-loaded.

## Per structure

**Bastion remnant.** Vanilla's jigsaw layout is built first (size 6, max distance 80, liquid
settings `ignore_waterlogging` because the band's margin can hold Overworld aquifer water and
the real Nether has none). The whole layout is then moved to a random base between the band's
first carved row and the highest rooted base that fits every piece within world height,
as the fortress does. The structure set is a random spread with spacing 27 and separation
4, and an exclusion zone of 8 chunks around the overlay fortress's set, so the fortress
placement is unchanged and the two do not normally overlap.

**Nether fossil.** A start column and a Nether height between 32 and 125 (vanilla's range)
are picked, mapped onto the band, and the column is walked down on the pure Nether terrain
until air sits on a solid block, above Nether sea level (32). The fossil is placed there.

**Ruined portal.** Vanilla's Nether setup is ported (air pocket 0.5, mossiness 0, blackstone
replacement on, no vines, not overgrown, not cold; 5% giant portals). The height is vanilla's
Nether range mapped onto the band, and the portal settles on the first row, walking down,
where three of the template's four corners are solid in the pure Nether terrain. If no row in
that range has three solid corners (a tall cavern, for example), there is no portal. Vanilla
falls back to its lowest row there; the overlay does not, so a portal always has ground
contact. `/netherdepths structures` counts these as "no row with three solid corners". The checked box includes the netherrack spread
and drips vanilla writes around the template (13 blocks out from the centre, 12 below).

### Why fossils and portals must sit in the unblended rows

Structures generate before the overlay's near-seam carve, which blends Nether terrain into the
Overworld over the 8 rows below the carve top. Fossils and portals settle on terrain, so they
only start where their terrain-reading root lies in rows that end up as pure Nether terrain:
at or above the first carved row and below the carve top less those 8 rows, on every column.
Their upper geometry may extend beyond these rows within world height. Those rows carry
the same terrain whichever pass carves them. Fossils need the seam above Nether Y 32 plus the
taper, so they mostly appear where the band is deep (inland, under high continentalness).

Portal pieces read the terrain while they place (netherrack spread, drips), and so do
fortress pillars. For those structures, terrain reads in unblended, unrecorded band rows
answer with the final pure Nether terrain instead of the not-yet-carved Overworld stone.
This also means fortress pillars reach the final Nether floor.

## Checking it on a fresh world

Builds and live checks are for the reviewer and JW; none of this was run in this change. Use a
fresh disposable world for each run and never an existing save.

1. FreeTerraForged, seed `500500500`, overlay on, native lava at its default (off).
2. Teleport into the band (for a 64-deep band, Y -40 or so) and run, one at a time:
   - `/locate structure netherdepths:nether_floor_overlay_bastion_remnant`
   - `/locate structure netherdepths:nether_floor_overlay_nether_fossil`
   - `/locate structure netherdepths:nether_floor_overlay_ruined_portal`
3. Go to each result so its chunks load, then run `/netherdepths structures 8`.
4. A positive occurrence must show, for that structure:
   - at least one start rooted in the band, with all pieces within world height and clear of Deep Dark;
   - bastion: blackstone family blocks above 0, gilded blackstone, and chests with
     `chests/bastion_*` loot; piglins and hoglins nearby are expected from the band's biomes
     but are not claimed until seen;
   - fossil: bone blocks above 0;
   - portal: obsidian above 0 (crying obsidian and magma are common), and a
     `chests/ruined_portal` chest where the template has one.
   Record the coordinates of one positive occurrence for each.
5. **Overlay-off control:** a second fresh FreeTerraForged world, same seed, overlay off.
   `/netherdepths structures` should say none of the three can start, and each `/locate` should
   find nothing.
6. **Real-Nether control:** in either world, go to the Nether. `/netherdepths structures` should
   say they cannot start there, and the Nether should show only vanilla bastions, fossils and
   portals (`/locate structure minecraft:bastion_remnant`, and so on).

## Native lava opt-in test

This is separate from the exposed Overworld lava check, which looks at Overworld lava that
carving opens up. It only looks at the overlay's own native Nether lava.

1. Make two fresh FreeTerraForged worlds with the same seed (`500500500`), the overlay on and
   everything else at defaults. In the second only, set `netherFloorOverlayNativeLava` to true
   before the world is created. The default stays off.
2. In both, visit the same band coordinates (for example the positive occurrences above, and
   a Nether Wastes and a Basalt Deltas area) and run `/netherdepths features` there.
3. Compare matched coordinates: the lava sea at Nether sea level, lava springs, lava holes and
   Basalt Deltas pools should appear in the second world and not the first; terrain and
   structures should otherwise match.

## Known limits

- A bastion and the fortress can still touch at the edge of the exclusion zone, since the zone
  is counted in chunks and bastions can reach 80 blocks from their start.
- Giant ruined portals rarely fit the unblended rows.
- Fossils need a deep enough band; near coasts the seam is too low and none start.
- The record of structure blocks is in memory only, as with the fortress.
- Whether FreeTerraForged's biome ids are all vanilla, so that the Overworld biome tag
  matches, has not been checked live.
