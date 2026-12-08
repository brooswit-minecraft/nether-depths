# nether-depths

Standalone Nether worldgen and a Nether travel book for NeoForge 1.21.1,
extracted from Personal End Islands (MINECRAFT-618). Mod ID: `netherdepths`.
MIT licensed. No dependency on Personal End Islands.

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
  portal behavior is unchanged.
- **Tomb of Nether Portal**: a reusable (never consumed) book, crafted
  from 1 book + 1 blaze powder, that travels the Overworld <-> Nether
  directly on use -- vanilla coordinate scaling, an existing lit
  destination portal if one is in range or a newly created one
  otherwise, landing on safe ground. Respects the same above-ground
  restriction: using it from the Overworld at or above Y=0 refuses to
  travel (with an in-game message) rather than creating a portal that
  would not work.
- No Eye of Ender teleport and no personal-island behavior -- not in
  scope for this mod. Vanilla Eyes of Ender, the End, and End portals are
  entirely untouched.

## Building

Requires a JDK 21 with `javac` on `JAVA_HOME`.

```sh
./gradlew build
```

`build` compiles and runs the no-boot JUnit test suite
(`src/test/java`) -- pure logic/data tests only, nothing that boots a
Minecraft client/server or GameTest. Real-engine verification (worldgen
in a live world, the travel book, the portal restriction at the exact
Y=0 boundary) is done by manual playtest, not CI -- see the linked Jira
ticket's playtest evidence.

## Releasing

Every PR that touches `src/` must add exactly one fragment under
`changelog.d/` (see `changelog.d/README.md`). Pushing to `main` with new
fragments tags a GitHub release automatically; nothing is committed back
by hand.
