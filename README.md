# nether-depths

Standalone Nether worldgen and underground portal rules for NeoForge
1.21.1, extracted from Personal End Islands (MINECRAFT-618). Mod ID:
`netherdepths`. MIT licensed. No dependency on Personal End Islands.

## What's in this mod

- The opt-in **"Overworld (Nether Floor Preview)"** world preset
  (`netherdepths:nether_floor_overworld`): the default Overworld above
  Y=0; below Y=0, all five vanilla Nether biomes, Nether mobs and
  glowstone decoration, anti-zombification handling, and the four
  vanilla Nether structures (fortress, bastion remnant, nether fossil,
  ruined portal). The seam between them defaults to a wavy, configurable
  band from Y=-64 to Y=0 (server config, see `NetherFloorBoundaryConfig`)
  and the world floor is a sealed bedrock bottom. Deep Dark still
  generates wherever the vanilla Overworld biome source would place it,
  even below the seam. Opt-in only: selecting this World Type on a new
  world never touches an existing save (see `docs/save-compatibility.md`
  for what that means for a world previously created under Personal End
  Islands' own preset of the same shape, under a different namespace).
- **Overworld Nether portal restriction**: a vanilla Nether portal (new
  or already lit) does not work at or above Y=0 in the Overworld --
  neither lighting one nor travelling through one. Below Y=0, vanilla
  portal behavior is unchanged, including a normal round trip: a
  Nether-side return is steered (by `NetherReturnPortalHandler`) to an
  existing or newly carved Overworld portal that stays below Y=0,
  instead of vanilla's own natural pick (usually at or near the
  surface), so the below-zero route never turns into an inert one-way
  trip.
- No travel item: a Tomb of Nether Portal book was built and playtested
  for this ticket, then dropped from scope after the Zippy playtest
  surfaced an unresolved above-ground-arrival/retrigger bug (see the
  linked Jira ticket). It is not in this mod, and none is planned here.
- No Eye of Ender teleport and no personal-island behavior -- not in
  scope for this mod. Vanilla Eyes of Ender, the End, and End portals are
  entirely untouched.

## Quick start: the Nether floor under your own Overworld (overlay)

The overlay puts the Nether floor at the bottom of the Overworld generator
you already use, such as vanilla's or a data-driven one like
FreeTerraForged's presets, without picking a special World Type. It works
with any Overworld that uses vanilla's own noise generator. It is **off
until you turn it on**: `netherFloorOverlayDimensions` is empty by default.

1. Set this line in `config/netherdepths-overlay-server.toml`:

   ```toml
   netherFloorOverlayDimensions = ["minecraft:overworld"]
   ```

   The file is in the game instance's `config/` folder (it appears there
   after the first launch with the mod). Edit it with Minecraft closed,
   before you create the world. To change only one world instead, put a
   copy of the file in that world's own `serverconfig/` folder, which
   overrides `config/` for that world.
   The band is the bottom 64 blocks of the world (`netherFloorOverlayDepth`).
2. Generate fresh chunks. The overlay only changes chunks generated after
   it is turned on. Chunks that already exist keep what they have. New
   chunks get the five Nether biomes' terrain shapes, Nether Spires, the
   band's deepslate ore deposits (richest in Basalt Deltas), the scattered
   intact, lit and ruined portals, and Nether fortresses, each with one
   reachable portal frame.

Lava in the band comes from two separate settings:

- `netherFloorOverlayLavaPools` (lava pools and springs) defaults to
  `NEW_WORLDS`. Worlds created with this version or later get them; a
  world made before keeps generating new chunks without them, so its new
  chunks match its old ones. Set `ON` or `OFF` to choose for every world.
- `netherFloorOverlayNativeLava` (the Nether's own lava sea) is off by
  default and does not depend on the setting above.

To find a generated structure, run Minecraft's own `/locate structure` (operator or cheats) and
teleport to the X and Z it prints:

- `/locate structure netherdepths:nether_floor_overlay_spire` (the Nether Spire, visible from the surface)
- `/locate structure netherdepths:nether_floor_overlay_fortress`
- `/locate structure netherdepths:nether_floor_overlay_portal_frame`
- `/locate structure netherdepths:nether_floor_overlay_bastion_remnant`
- `/locate structure netherdepths:nether_floor_overlay_ruined_portal`

Nether fossils (`nether_floor_overlay_nether_fossil`) only start in a soul sand valley where the band is
deep, so `/locate` may find none nearby.

The overlay never runs in the real Nether. Each feature has its own
on/off line in the same file.

The **"Overworld (Nether Floor Preview)"** world preset described above is
the older, separate way to get a Nether floor. It is a World Type you pick
when creating a world, and does not need this setting.

## Building

Requires a JDK 21 with `javac` on `JAVA_HOME`.

```sh
./gradlew build
```

`build` compiles and runs the no-boot JUnit test suite
(`src/test/java`) -- pure logic/data tests only, nothing that boots a
Minecraft client/server or GameTest. Real-engine verification (worldgen
in a live world, the portal restriction at the exact Y=0 boundary) is
done by manual playtest, not CI -- see the linked Jira ticket's playtest
evidence.

## Releasing

Every PR that touches `src/` must add exactly one fragment under
`changelog.d/` (see `changelog.d/README.md`). Pushing to `main` with new
fragments tags a GitHub release automatically; nothing is committed back
by hand.

## CurseForge and Nexus Mods

GitHub releases are the original; other sites only get the same jar. A workflow for each site can send a new
release there by itself. Both are off (`curseforge_publishing` and `nexus_publishing` in
`distribution.properties`) until the steps in [docs/publishing-setup.md](docs/publishing-setup.md) are done. More:
[CurseForge](docs/curseforge-publishing.md), [Nexus Mods by hand](docs/nexus-release-checklist.md).
Its Nexus page is mod 1631. It has no CurseForge project yet.
