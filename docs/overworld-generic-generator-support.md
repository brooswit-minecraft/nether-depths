# Generic Overworld generator support (MINECRAFT-632)

Follow-up to MINECRAFT-618: the Nether floor must not be exclusive to the
one opt-in `netherdepths:nether_floor_overworld` world preset
(`NetherFloorOverworldPreset`, MINECRAFT-601/608/612). This slice decouples
"is the Nether floor active in this `ServerLevel`" from that preset's
generator-class identity, and generalizes the `[minY, minY + 64)` band to
read the active dimension's own actual floor instead of a hardcoded `-64`.

## The smallest compatible route

**Activation is now generator-class-agnostic.** `NetherFloorOverworldPreset#isGenericNetherFloorBiomeSource(ServerLevel)`
asks only `ChunkGenerator#getBiomeSource()` -- a method every chunk
generator subclass has, not just `NoiseBasedChunkGenerator` -- whether the
installed biome source is our registered `NetherFloorBiomeSource`, and
that the dimension is `minecraft:overworld`. `NetherFloorOverworldPreset#isNetherFloorActive(ServerLevel)`
is `isNetherFloorOverworld(level) || isGenericNetherFloorBiomeSource(level)`
-- a strict superset of the original check, so the existing preset's
behavior is completely unchanged (see "Regression safety" below). Every
seam-relative handler (`NetherFloorBedrockFloorHandler`,
`NetherFloorGlowstoneHandler`, `NetherFloorMobSpawnHandler` and
`NetherFloorZombificationHandler` via `isActiveBelowZero`, and
`NetherFloorNetherClimate`) now gates on `isNetherFloorActive` instead of
`isNetherFloorOverworld` alone.

This works because `NetherFloorBiomeSource` was already ordinary,
data-driven vanilla registry machinery (registered into
`worldgen/biome_source` by `ModBiomeSources`) -- any chunk generator type
whose own dimension JSON exposes a substitutable `biome_source` field can
host it, with **no custom chunk-generator Java subclass required at all**.
Vanilla's own `minecraft:noise` generator type (`NoiseBasedChunkGenerator`)
is exactly such a type: its codec reads `biome_source` as an ordinary
field. The structures that already gate on the registered
`netherdepths:nether_floor_overworld` *settings key* rather than the
generator's Java class (`NetherFloorFortressStructure`,
`NetherFloorBastionRemnantStructure`, `NetherFloorRuinedPortalNetherStructure`,
`NetherFloorNetherFossilStructure` -- all via `generator.stable(SETTINGS_KEY)`)
were already generator-class-independent for the same reason, and needed
no changes.

**The band now derives from the active dimension's own `minY`, not a
hardcoded constant.** `NetherFloorOverworldPreset#genericBandBounds(int minY)`
is the ticket's required `[minY, minY + 64)`, computed purely from
whatever `minY` is passed in (e.g. `[-128, -64)` for a deeper dimension).
`NetherFloorOverworldPreset#bandBoundsFor(int minY)` is the single
dispatch point every seam-height/biome-selection call site now goes
through: when `minY` is this preset's own default floor (`-64` --
`usesConfiguredBounds(minY)`), it defers to `NetherFloorBoundaryConfig`'s
existing live, server-configurable range (unchanged -- the existing
preset's own `minY` is always `-64`, so it always takes this branch);
otherwise it uses `genericBandBounds(minY)` directly. `NetherFloorBiomeSource`
gained an optional `min_y` codec field (default `-64`, so the existing
preset's own JSON -- which never sets it -- decodes identically to before)
so biome selection (which only ever receives coordinates and a
`Climate.Sampler`, never the level) can resolve the same band without a
level reference.

**Shipped demonstration artifact:** `data/netherdepths/worldgen/world_preset/nether_floor_generic_overworld.json`,
a new, player-selectable World Type ("Overworld (Nether Floor Preview,
vanilla generator)") whose Overworld entry uses vanilla's own
`minecraft:noise` generator type (not `netherdepths:nether_floor_noise`)
with `biome_source.type: netherdepths:nether_floor_biome_source` plugged
in directly, reusing the existing `netherdepths:nether_floor_overworld`
noise settings resource (deliberately -- that settings JSON is already
"vanilla's own Overworld noise router, unmodified above the seam" by
design, and duplicating its ~2700 lines under a second resource ID would
add real diff for zero behavioral difference). `NetherFloorGenericOverworldPresetDatapackContractTest`
confirms this JSON's structure (vanilla generator type, our biome source
type, our `min_y` field, untouched Nether/End) with no engine boot.

## What's verified vs. documented-but-unverified vs. a concrete incompatibility

- **Verified (vanilla):** the generic activation path (`isGenericNetherFloorBiomeSource`),
  the generalized band arithmetic (`genericBandBounds`/`bandBoundsFor`,
  covered by `NetherFloorGenericBandTest` for both this preset's own `-64`
  floor and the ticket's own `-128` deeper-dimension example), and the
  shipped `nether_floor_generic_overworld.json` artifact's structure are
  all covered by fast no-boot tests and compile against this mod's real
  classes. **Real in-game terrain/biome/mob/structure generation under
  this new preset has NOT been run through a live client/server in this
  change** -- that is explicitly Tayne's manual Zippy-sandbox verification
  pass per the ticket, not a GameTest this change adds (the ticket
  disallows new full-boot tests here).
- **Concrete, known incompatibility for this specific generic path:**
  `NetherFloorNoiseChunkGenerator#applyBiomeDecoration` -- the override
  that write-guards vanilla Nether biomes' own native `glowstone_extra`
  decoration below the seam (MINECRAFT-612 "route 2", see that class's own
  Javadoc) -- only runs for dimensions using the
  `netherdepths:nether_floor_noise` chunk generator *type*. The new
  generic preset deliberately uses vanilla's own `minecraft:noise` type
  instead (to actually demonstrate generator-class independence), so that
  guard does not run there: vanilla Nether biomes' own glowstone decoration
  below the seam can land anywhere that biome's own placement window
  reaches, including above the seam in this one generic demo. This mod's
  own direct `Feature#GLOWSTONE_BLOB` placement (`NetherFloorGlowstoneHandler`
  route 1) IS still guarded, since that guard lives in the handler itself,
  not the generator subclass. This is scoped, understood, and documented
  here rather than silently shipped as "fully equivalent" to the original
  preset -- a future slice could close this gap with either a NeoForge
  mixin into `ChunkGenerator#applyBiomeDecoration` (not currently
  available as a plain overridable hook for an arbitrary third-party
  generator) or an event-based post-decoration scrub, but that is out of
  this ticket's "smallest compatible route" scope.
- **TerraForged/FreeTerraForged: documented, explicitly UNVERIFIED.**
  TerraForged is not vendored in this repository and is not a build
  dependency, so it cannot be compiled against, instantiated, or exercised
  by any test here. The compatibility *story*, to the extent it can be
  reasoned about from this repo alone: the activation mechanism
  (`isGenericNetherFloorBiomeSource`) only requires that the biome source
  actually installed on the level is our `NetherFloorBiomeSource` --
  nothing about `ChunkGenerator#getBiomeSource()` is specific to vanilla's
  own generator classes, so in principle this works for ANY `ChunkGenerator`
  subclass, including TerraForged's own, **provided TerraForged's own
  dimension JSON format exposes a substitutable `biome_source` field the
  same way vanilla's `minecraft:noise` type does.** Whether TerraForged's
  registered chunk generator type's own codec actually allows that
  substitution -- or instead hardcodes/derives its own biome source
  internally, which would make this mechanism inapplicable to it -- is
  **not knowable from this repository** without the actual TerraForged jar
  and its own registered codec to inspect. Per the ticket's explicit
  instruction not to claim an untested mod works: **this is not claimed to
  work, and is not shipped as a supported configuration.** Validating it
  is explicitly left to Tayne's own Zippy sandbox, which has the real mod
  installed, following the same recipe demonstrated by
  `nether_floor_generic_overworld.json` (swap TerraForged's dimension
  JSON's `biome_source` field, if and only if one is exposed, to
  `netherdepths:nether_floor_biome_source` with an appropriate `min_y`) --
  if TerraForged's generator type does not expose a substitutable
  `biome_source` field at all, that is the concrete incompatibility to
  report back, not a bug in this mod.

## Regression safety

`isNetherFloorOverworld` (the original MINECRAFT-601 identity check) is
byte-for-byte unchanged. `isNetherFloorActive` is strictly `isNetherFloorOverworld
|| isGenericNetherFloorBiomeSource`, so the existing preset's activation
can never become `false` where it used to be `true`. `bandBoundsFor(-64)`
always resolves to `NetherFloorBoundaryConfig.currentBounds()` -- the
exact live, user-configurable range the existing preset already used
unconditionally -- since the existing preset's own `minY` is always `-64`.
`NetherFloorBiomeSource`'s new `min_y` field defaults to `-64` and the
existing preset's own JSON never sets it, so that preset's biome source
decodes to the exact same instance state as before. The existing
`NetherFloorSeamArithmeticTest`, `NetherFloorNyliumSurfaceRuleTest`, and
`NetherFloorOverworldPresetDatapackContractTest` suites all still pass
unmodified (see the full `./gradlew test` run recorded in this ticket's
final report).

## What this deliberately does NOT do

- Does not retrofit any existing chunk, save, or world. Nothing here
  rewrites previously generated terrain on config or code changes --
  consistent with `docs/save-compatibility.md`'s "fresh-world-only"
  policy.
- Does not alter the real Nether or End dimensions, or `PlayerEventHandler`'s
  portal-routing split, in any way.
- Does not add a new global "activate the Nether floor on every vanilla
  Overworld" toggle. Opting in happens exactly the way it already did --
  by selecting a specific, explicit World Type/dimension JSON at world
  creation -- never automatically for an ordinary vanilla world that never
  asked for this.
- Does not add any new full Minecraft/GameTestServer boot test. All new
  coverage (`NetherFloorGenericBandTest`,
  `NetherFloorGenericOverworldPresetDatapackContractTest`) is plain JUnit,
  no `@GameTest`, no server bootstrap.
