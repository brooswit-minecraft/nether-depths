# Overlay portal frames

Two rare, complete Nether portal frames can generate in the Overworld Nether-floor overlay's
band. They are not ruined portals: the frame is whole, with no ruin, loot or netherrack spread.

| Variant | Id | Config (default on) | Placement |
| --- | --- | --- | --- |
| Unlit frame | `netherdepths:nether_floor_overlay_portal_frame` | `netherFloorOverlayPortalFrame` | random spread, spacing 32, separation 8, salt 1624013387 |
| Lit portal | `netherdepths:nether_floor_overlay_lit_portal` | `netherFloorOverlayLitPortal` | random spread, spacing 64, separation 16, salt 906452291 |

Both structure sets keep an exclusion zone of 8 chunks around the overlay fortress's set. The
real Nether, the `nether_floor_overworld` preset and the other overlay structures are
unchanged. Turning a switch off only affects chunks generated afterwards.

## Rarity

Placement is deterministic for a seed: each variant has its own structure set and fixed salt,
so the same seed gives the same attempts, and one variant never changes the other's. The unlit
frame gets one attempt per 32 by 32 chunk region (512 by 512 blocks); the lit portal gets one
per 64 by 64 chunks (1024 by 1024 blocks), a quarter as many. Not every attempt starts: the
site has to pass the rules below, so real frames are rarer than the attempts, and a lit portal
is meant to be a lucky find. The separations keep attempts from bunching at region edges.

## What generates

- A standard frame: 4 wide, 5 tall, 14 obsidian around a 2 by 3 interior. The lit variant
  fills the interior with `nether_portal` blocks on the frame's axis; the unlit variant leaves
  it as air.
- A landing pocket: air for one block at each side of the frame, two blocks in front and
  behind, and one above it, so a player standing in front has five blocks of headroom. The
  floor row under the whole pocket is blackstone.
- A one-block shell around the pocket: any fluid there becomes blackstone, a falling block
  right over the pocket becomes blackstone, other solid blocks stay as they are, and air stays
  air, so the pocket still opens into the cave it sits in.
- The frame's facing and its place in the chunk come from the structure's own random. The whole
  pocket and shell lie in the start chunk.

## Site rules

All of these read noise only; no chunk is loaded.

1. **Overlay only.** No start unless the overlay is registered and on for this dimension, as for
   the other overlay structures. With the overlay off, in the real Nether and in the preset's
   world, neither variant can start. That is the control.
2. **A real floor.** The column under the middle of the frame is walked down on the overlay's
   pure Nether terrain (the same density the carve uses) until air sits on a solid block. The
   walk starts as high as the rules below allow, so it takes the highest floor in reach, which
   is above the band's lava sea level (band Y 32) wherever the column has one there.
3. **Below the portal limit.** Every block the piece can write, the shell's top included, is
   strictly below Y 0. `NetherPortalRestrictionHandler` lets an Overworld portal work only
   while the player's feet are below 0, and `NetherToOverworldReturnResolver` only returns to an
   existing portal below 0, so the frame always sits where portals work.
4. **Inside the band's pure Nether rows.** Every written block is at or above the first carved
   row and below the carve top less the 8-row blend taper on its column, the same unblended
   rule the overlay fossils and ruined portals use.
5. **Clear of Deep Dark.** Every quart cell in, under and two cells around the write box is
   checked; one Deep Dark cell rejects the start.

## Survival through later passes

The piece is an overlay structure, so every block it sets is recorded. The margin carve,
native lava, the Nether surface rules, quartz and the band features skip recorded blocks, so the
frame, the portal blocks, the pocket air, the floor and the solid shell stay as placed.

With native lava on (off by default), the lava sea is still and rims itself with netherrack
wherever it would touch air, the pocket's air included, so it cannot pour into the pocket. A
frame whose column has no floor above band Y 32 can land below the sea level; it stays dry, but
the sea's netherrack rim closes in that side of the pocket.

## The lit portal and the round trip

Vanilla registers a portal block as a portal point of interest when a player lights it, or when
a saved chunk is read back, but not when world generation places it. The return trip finds
existing portals through those points of interest. So when a chunk with a lit portal start
loads, `NetherFloorOverlayPortalFramePoi` registers that frame's portal blocks if they are not
registered yet. It writes no blocks and loads no chunks.

The round trip then follows the existing below-zero rules unchanged:

- Walking into the lit portal (feet below 0) takes the player to the Nether, where vanilla
  finds or builds the linked Nether portal.
- Walking back through that Nether portal runs `NetherReturnPortalHandler`, which looks for the
  closest Overworld portal near the scaled position and accepts it only if it is below Y 0. The
  generated portal is below 0, so the player should come back to it, not to a new portal.
- Lighting or using a portal at or above Y 0 still fails, as before.

## Checking it on a fresh world

Builds and live checks are for the reviewer and JW; none of this was run in this change, and
no in-game result is claimed. Use fresh disposable worlds and never an existing save.

1. FreeTerraForged, seed `500500500`, overlay on, everything else at defaults.
2. **Locate:** from inside the band (Y -40 or so), run one at a time:
   - `/locate structure netherdepths:nether_floor_overlay_portal_frame`
   - `/locate structure netherdepths:nether_floor_overlay_lit_portal`
   Teleport to each result, stand near it so its chunk loads, and run
   `/netherdepths portalframe 8`. A positive occurrence shows obsidian 14/14; for the lit portal,
   portal blocks 6/6 on the frame's axis and 6/6 registered as portal points of interest; for
   the unlit frame, interior air 6/6; pocket clear and floor solid equal to their totals; fluid
   0; highest write below 0; inside the band's unblended rows; clear of Deep Dark. Record the
   coordinates. The lit portal is rare, so `/locate` may search far or report none within its
   radius; the fixture below covers it either way.
3. **Fixture (no hunting):** in the same world, stand anywhere in the band away from Deep Dark
   and run `/netherdepths portalframe place unlit`, then move a few chunks and run
   `/netherdepths portalframe place lit`. Each prints the frame's coordinates and where to stand.
   It uses the same site rule as world generation and refuses, with the reason and counts, if
   no site in the 5 by 5 chunks around the player passes, or if the overlay is not active.
   It overwrites the blocks in its pocket, so only use it in a test world. A placed frame is not
   a structure start, so `/netherdepths portalframe` does not list it.
4. **Lit-portal round trip:** stand where the message says (in front of the lit portal, located
   or placed), note the frame's coordinates, and walk in. You should arrive in the Nether. Walk
   back into the Nether portal you arrived through. You should arrive back in the same frame
   below Y 0, with no new portal carved nearby and none built above ground. For the unlit frame,
   light it with flint and steel; it should light because it is below 0, and the same trip
   applies.
5. **Above-limit check:** build an obsidian frame with its interior at or above Y 0 (on the
   surface is fine) and try to light it; it should not light. A portal entered with feet at or
   above Y 0 should not teleport. This is the existing rule and should be unchanged.
6. **Overlay-off control:** a second fresh FreeTerraForged world, same seed, overlay off.
   `/netherdepths portalframe` should say neither variant can start, both `/locate` commands
   should find nothing, and `place` should refuse because the overlay is not active.
7. **Real-Nether control:** in either world, go to the Nether. `/netherdepths portalframe`
   should say neither variant can start there, and `place` should refuse.

## Known limits

- With native lava on, a lava spring the band features place in rock just outside the shell can
  still flow into the pocket through an open side. Lava cannot replace obsidian or portal
  blocks, so the frame survives; the landing may not. Native lava is off by default.
- If another Overworld portal at or above Y 0 is closer to the return point than the generated
  one, the existing return rule picks the closer one, finds it above 0 and carves a new
  below-zero portal instead. Keep other portals away during the round-trip check.
- The exclusion zone keeps the frames away from overlay fortresses only; overlap with a bastion
  remnant or a ruined portal is possible but rare.
- Sites need at least about 16 rows between the band's first carved row and the seam (8 for the
  pocket and shell, 8 for the blend taper); where the seam is very low, near coasts, none start.
- The fixture only checks the chunks around the player and only places into loaded chunks.
