# Overlay portal frames

The `/netherdepths` commands below are only in the QA build, see `qa-build.md`.

Two kinds of complete Nether portal frame can generate in the Overworld Nether-floor overlay's
band. They are not ruined portals: the frame is whole, with no ruin, loot or netherrack spread.

| Variant | Id | Config (default on) | Placement |
| --- | --- | --- | --- |
| Unlit frame | `netherdepths:nether_floor_overlay_portal_frame` | `netherFloorOverlayPortalFrame` | random spread, spacing 16, separation 4, salt 1624013387 |
| Lit portal | `netherdepths:nether_floor_overlay_lit_portal` | `netherFloorOverlayLitPortal` | random spread, spacing 24, separation 6, salt 906452291 |

Both structure sets keep an exclusion zone of 8 chunks around the overlay fortress's set. Every
overlay fortress also carries one frame of its own, unlit by default, on a landing just outside it
that can be walked to from the fortress, or otherwise in an alcove off its start crossing; see
`overworld-nether-floor-overlay-fortress.md`. The
real Nether, the `nether_floor_overworld` preset and the other overlay structures are
unchanged. Turning a switch off only affects chunks generated afterwards.

## Rarity

Placement is deterministic for a seed: each variant has its own structure set and fixed salt,
so the same seed gives the same attempts, and one variant never changes the other's. In an
attempt's chunk up to 4 sites (facing and place in the chunk) are drawn from the structure's own
random, in a fixed order, and the first that passes the rules below is used. An unlit frame does
not start in the chunk the lit portal's placement picks for its region, so the two never write
over each other.

The rates were raised after playtesting found frames too hard to come across:

| | Before | Now |
| --- | --- | --- |
| Unlit frame placement | spacing 32, separation 8: one attempt per 512 by 512 blocks | spacing 16, separation 4: one attempt per 256 by 256 blocks |
| Lit portal placement | spacing 64, separation 16: one attempt per 1024 by 1024 blocks | spacing 24, separation 6: one attempt per 384 by 384 blocks |
| Sites tried per attempt | 1 | 4 |
| Unlit attempts per 1000 by 1000 blocks | 3.81 | 15.26 (4 times) |
| Lit attempts per 1000 by 1000 blocks | 0.95 | 6.78 (about 7.1 times) |
| Lit attempts per unlit attempt | 0.25 | 0.44 |

So the lit portal stays less common than the unlit frame (a bit under half as many attempts),
but it is no longer a once-in-a-world find. Both sets still keep an 8-chunk exclusion zone
around the overlay fortress set's placement chunks, and attempts still fail where the site rules
do; the expected count per area is attempts, times the share left by the exclusion zone, times
the chance that one of the tried sites passes. Real encounters on fixed seeds, counted with the
real site code, are in "Measured encounters" below.

## Measured encounters

Counted by the `qa/portal-rates` GameTest probe (run 50644258197, QA commit 43a024a) in the
FreeTerraForged deep preset, structures on, over a 6144 by 6144 block square (37.7 square
kilometres) centred on 0,0. "Before" rebuilds the old placements (spacing 32/8 and 64/16, one
site try); "now" uses the registered structure sets and four site tries. Both run the real site
code on the generation random, and the probe checked that `Structure.generate` agreed with the
counted rule on every attempt it compared (34 and 33 attempts near 0,0).

| Seed | Unlit frames, before → now | Lit portals, before → now | Per 1000 by 1000 blocks, unlit | Per 1000 by 1000 blocks, lit |
| --- | --- | --- | --- | --- |
| 500500500 | 30 → 133 | 9 → 59 | 0.79 → 3.52 | 0.24 → 1.56 |
| 20261220 | 39 → 177 | 10 → 82 | 1.03 → 4.69 | 0.26 → 2.17 |

Lit portals came out at 0.44 and 0.46 of the unlit count. About 36 to 48 percent of the attempts
left after the fortress exclusion found a site; nearly every failed site had no floor in the
band below the Y 0 limit and the blend taper, and a few were near Deep Dark. Nearest new frames
to 0,0: on seed 500500500 an unlit frame at 5, -249, 104 and a lit portal at 101..104, -249..-245,
56 (stand at 102, -248, 54); on seed 20261220 an unlit frame at -104, -248, 52 and a lit portal at
-247..-244, -250..-246, 42 (stand at -246, -249, 40).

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
existing portals through those points of interest. So a generated lit frame notes each portal
block it writes on that block's chunk while the chunk generates, and when the chunk first loads
as a full chunk `NetherFloorOverlayPortalFramePoi` registers the noted blocks that are still
portal blocks and not registered yet, then drops the note. That covers an overlay fortress's lit
frame, which can span two chunks; a stand-alone lit portal start is also checked directly, as
before. It writes no blocks and loads no chunks, and registering twice is impossible.

The round trip then follows the existing below-zero rules unchanged:

- Walking into the lit portal (feet below 0) takes the player to the Nether, where vanilla
  finds or builds the linked Nether portal.
- Walking back through that Nether portal runs `NetherReturnPortalHandler`. Its target is the
  scaled X/Z at Y -3 (8 times the player's Nether X and Z). Among registered Overworld portal
  blocks within 128 blocks of the target on X and on Z, it takes the closest to the target in
  3D (the lower one on a tie). It lands there if that portal is below Y 0, and otherwise carves
  a new portal at the target.
- So the trip returns to the generated portal only when nothing registered is closer to that
  target. The generated portal sits deep in the band, often 30 to 50 rows under Y -3, so an
  underground portal near Y -3 can be closer even if it is further away sideways. Then the
  player lands at that portal instead. This is the normal linking rule. It is not changed for
  generated portals, and no pairing between the two portals is stored: each trip searches
  again.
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
   radius. The fixture below shows both variants' blocks either way, but it does not stand in
   for a generated lit portal in the round trip (step 4).
3. **Fixture (no hunting):** in the same world, stand anywhere in the band away from Deep Dark
   and run `/netherdepths portalframe place unlit`, then move a few chunks and run
   `/netherdepths portalframe place lit`. Each prints the frame's coordinates and where to stand.
   It uses the same site rule as world generation and refuses, with the reason and counts, if
   no site in the 5 by 5 chunks around the player passes, or if the overlay is not active.
   It overwrites the blocks in its pocket, so only use it in a test world. A placed frame is not
   a structure start, so `/netherdepths portalframe` does not list it.
4. **Lit-portal round trip.** Two successful dimension changes are not enough, because the
   return can also carve a new portal near Y -3. Record every landing as XYZ (F3 "XYZ", or
   `/data get entity @s Pos`). Use a fresh disposable world for this step, with no portal built
   by hand yet.
   - **Use a naturally generated lit portal, found with `/locate` in step 2, for a and b.** The
     `place lit` fixture registers its portal blocks when the command runs, not through the
     chunk-load path a generated portal relies on, so a fixture round trip does not count here.
     If `/locate` finds no lit portal on this seed, try the next seeds (`500500501`, `500500502`,
     and so on) in new disposable worlds and record which seed and coordinates were used.
   - **Do a and b in one session, before any save, quit or reload.** The reopen comes only in c.
   - **a. Clean world.** Stand in front of the located lit portal. Record the
     frame's coordinates and `/netherdepths portalframe` output for it. Walk in, then record
     the Nether arrival XYZ. Before walking back, run `/netherdepths portalframe returnpick`
     while standing in the Nether portal and record its output. Walk back and record the
     Overworld landing XYZ. Expected, and the pass condition: `returnpick` names the generated
     lit portal, and the landing is in that frame's own portal blocks (landing X and Z inside the
     frame's interior x/z range, landing Y at its interior's lowest Y). Reaching the Overworld
     somewhere else fails this step, even if both dimension changes worked. No new obsidian
     appears near the target Y -3, and no portal is built above ground.
   - **b. Competing near-zero portal.** In the same world, build an obsidian frame with its
     interior at Y -3 to -1 (obsidian from Y -4 to 0 is allowed; the portal blocks stay below 0),
     8 blocks sideways from the target that `returnpick` printed, and light it. Go to the Nether
     through the generated portal again, record the arrival XYZ, run `returnpick`, walk back and
     record the landing XYZ. Expected: `returnpick` names the built portal, because it is closer
     to the target in 3D, and the landing is at the built portal. That is normal linking. Then
     break one obsidian block of the built frame so it goes out, repeat, and record the landing
     again. Expected: back at the generated portal.
   - **c. Reopen.** Rebuild and light the competing frame, save and quit to the title screen,
     reopen the world, and repeat a then b's trip once each (with the competing portal out, then
     lit). Record both landings. Expected: the same landings as before the reopen. Nothing about
     the link is saved except the portals themselves, so the reopen should change nothing.
   - **Report** for each trip: frame XYZ, Nether arrival XYZ, `returnpick` target and pick, and
     Overworld landing XYZ. Say for each whether it returned to the generated frame or used
     normal linking to another portal.
   - For the unlit frame, light it with flint and steel. It should light because it is below 0,
     and trip a applies.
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
- The return reaches the generated portal only when no other registered portal is closer to the
  scaled target at Y -3 in 3D. A closer portal below 0 wins, which is normal linking. A closer
  portal at or above Y 0 makes the trip carve a new portal at the target. Step 4 records both
  cases; the rule itself is unchanged.
- `returnpick` reads registered portal points of interest and only loaded chunks. The trip
  first refreshes points of interest in the search area, so in rare cases (a portal whose
  points of interest were never registered) the real landing can differ. The recorded landing
  is what counts.
- The exclusion zone keeps the frames away from overlay fortresses only; overlap with a bastion
  remnant or a ruined portal is possible but rare.
- Sites need at least about 16 rows between the band's first carved row and the seam (8 for the
  pocket and shell, 8 for the blend taper); where the seam is very low, near coasts, none start.
- The fixture only checks the chunks around the player and only places into loaded chunks.
- The fixture registers its portal blocks as points of interest itself, so it does not exercise
  the chunk-load registration of a generated lit portal. Round-trip acceptance uses a located one.
