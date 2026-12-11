# Generic Overworld generator support (MINECRAFT-632)

> **Superseded (this revision):** review 58135 (CHANGES_REQUESTED) rejected
> the delegate-codec/JSON-swap approach documented below as "the"
> compatibility path -- it still required picking/editing a specific
> dimension JSON, not overlaying onto an operator's own already-selected,
> completely untouched generator. John's follow-up (comment 58136)
> authorized a minimal Mixin instead; see `changelog.d/MINECRAFT-632.md`
> and the new `NetherFloorOverlayConfig`/`NetherFloorOverlayRegistry`/
> `NetherFloorOverlayTerrain`/`NetherFloorOverlayBiomes`/
> `io.github.brooswitminecraft.netherdepths.mixin` classes for the actual
> shipped mechanism. Everything below this notice describes the PRIOR,
> now-superseded revision -- kept for history (the demo preset and
> delegate-codec machinery it describes are still present and unmodified,
> for backward compatibility with any save already using them), not as a
> description of the current compatibility story.

Follow-up to MINECRAFT-618: the Nether floor must not be exclusive to the
one opt-in `netherdepths:nether_floor_overworld` world preset
(`NetherFloorOverworldPreset`, MINECRAFT-601/608/612). This slice decouples
"is the Nether floor active in this `ServerLevel`" from that preset's
generator-class identity, and generalizes the `[minY, minY + depth)` band
to read the active dimension's own actual floor instead of a hardcoded
`-64`, with `depth` itself configurable (default 64).

## Review kickback (this revision) -- what changed and why

The first pass (commit `80cbd71`) shipped a working but incomplete slice:
generator-class-agnostic activation and a `[minY, minY + 64)` band with a
fixed 64-block width, plus a second, demonstration world preset. John's
review (comments 58094/58105/58106/58116/58122) corrected the direction on
four concrete points, all addressed in this revision:

1. **Nether Depths is an overlay on the SELECTED generator, not a second
   preset.** The second preset (`nether_floor_generic_overworld.json`) is
   kept only as one example wiring (regression-tested, unmodified in
   intent), explicitly **not** reframed as "the" compatibility path -- the
   generic mechanism is the delegate-codec capability on
   `NetherFloorBiomeSource` itself, usable on any operator's own dimension
   JSON that already exposes a substitutable `biome_source` field. See
   "The smallest compatible route" below, unchanged in substance from the
   first pass, and "What's verified" for the honest TerraForged/
   FreeTerraForged scoping, refined below.
2. **Band depth is now a real, independently configurable value (default
   64), not a width baked into `genericBandBounds`.** `NetherFloorBiomeSource`
   gained a `depth` codec field (optional, default 64.0, so every existing
   JSON that never sets it decodes unchanged). `NetherFloorOverworldPreset#genericBandBounds(int minY, double depth)`
   and `#bandBoundsFor(int minY, double depth)` take it explicitly;
   `bandBoundsFor` only defers to `NetherFloorBoundaryConfig`'s live range
   when BOTH `minY` is this preset's own default floor AND `depth` is the
   default 64 -- so an operator's explicit non-default depth at the
   default floor is never silently ignored. `NetherFloorGenericBandTest`
   now covers a non-default, non-64-aligned depth (65, per John's own
   example) at both the default and a deeper floor.
3. **`NetherFloorBiomeSource`'s delegate side is now a genuine, arbitrary
   `BiomeSource`, fixing the actual bug John found (comment 58105).**
   `overworld_preset` decodes via `BiomeSource.CODEC` -- the same
   registry-dispatch codec vanilla's own `minecraft:noise` generator type
   uses for ITS `biome_source` field -- instead of being hardcoded to
   `MultiNoiseBiomeSourceParameterList.CODEC`. Above the seam,
   `getNoiseBiome` now delegates wholesale to that arbitrary `BiomeSource`'s
   own `getNoiseBiome` (it does its own climate sampling however it wants)
   instead of reaching into `MultiNoiseBiomeSourceParameterList#parameters()`
   directly. This is the change that actually lets this class compose with
   a third party's own registered biome source type, not just vanilla's
   named Overworld/Nether presets. Existing JSON needed a shape change to
   match (see "JSON shape change" below) -- correctness over zero-diff
   compatibility, as directed. The `nether_preset` side deliberately stays
   a `MultiNoiseBiomeSourceParameterList`: below the seam this class still
   wants direct `Climate.ParameterList` access to classify against the
   real Nether-native sampler (`NetherFloorNetherClimate`), and the
   reviewer's complaint was specifically about the above-the-seam side.
4. **`min_y` two-sources-of-truth gap (comment 58094) is now reconciled,
   not silently left to disagree.** `NetherFloorOverworldPreset#minYMatchesLevel(int, int)`
   is the pure comparison (unit-tested in `NetherFloorGenericBandTest`);
   `NetherFloorNetherClimate#warnIfMinYMismatched`, called from `#prime`
   (the one real call site that already has both a live `ServerLevel` and
   its real `NetherFloorBiomeSource` instance at once -- see that class's
   own Javadoc on why `LevelEvent.Load` is the right hook), checks it
   against production data and logs a loud, latched (once per offending
   instance) warning on mismatch rather than silently misplacing the seam.
   This is "the smaller correct fix" per John's framing: the biome source
   still can't read the level directly inside `getNoiseBiome` (vanilla's
   `BiomeSource` contract never hands it one -- see class Javadoc), so
   reconciliation happens at the one place both values are actually
   available together, instead of inventing a new code path to thread the
   level through `getNoiseBiome` itself.

### JSON shape change (regression-safety note)

`overworld_preset` changed shape to match the new `BiomeSource.CODEC`
dispatch: previously a bare string naming a `MultiNoiseBiomeSourceParameterList`
registry entry (`"overworld_preset": "minecraft:overworld"`), now an
ordinary biome-source object with vanilla's own `minecraft:multi_noise`
type and its own `preset` field (`"overworld_preset": {"type":
"minecraft:multi_noise", "preset": "minecraft:overworld"}`) -- the exact
shape vanilla's own dimension JSONs already use for a `biome_source` field
of this type. Both shipped presets
(`nether_floor_overworld.json`, `nether_floor_generic_overworld.json`)
were updated to the new shape; this is a datapack-format change for any
third-party datapack already using the old shape (none exist yet -- this
mod has shipped no stable release with the old shape), not a save-data
change (no block/biome data on disk is affected).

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

**The band now derives from the active dimension's own `minY` AND a
configurable `depth` (default 64), not a hardcoded constant.**
`NetherFloorOverworldPreset#genericBandBounds(int minY, double depth)` is
the ticket's required `[minY, minY + depth)`, computed purely from
whatever `minY`/`depth` are passed in (e.g. `[-128, -64)` for a deeper
dimension at the default depth, or `[-64, 1)` for the default floor at a
non-default depth of 65). `NetherFloorOverworldPreset#bandBoundsFor(int minY, double depth)`
is the single dispatch point every seam-height/biome-selection call site
now goes through: only when `minY` is this preset's own default floor
(`-64`) AND `depth` is the default 64 does it defer to
`NetherFloorBoundaryConfig`'s existing live, server-configurable range
(unchanged -- the existing preset's own `minY`/implicit depth are always
`-64`/64, so it always takes this branch); otherwise it uses
`genericBandBounds(minY, depth)` directly, so an operator's explicit
non-default depth is never silently overridden just because `minY` happens
to be the default. `NetherFloorBiomeSource` gained optional `min_y` (default
`-64`) and `depth` (default `64.0`) codec fields, so the existing preset's
JSON -- which never sets either -- decodes identically to before, and
biome selection (which only ever receives coordinates and a
`Climate.Sampler`, never the level) can resolve the same band without a
level reference. One-argument `genericBandBounds(minY)`/`bandBoundsFor(minY)`
overloads default to the ticket's own 64-block depth for existing callers
that have no depth concept of their own (`NetherFloorOverworldPreset#seamHeight`).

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
type, our `min_y` field, untouched Nether/End) with no engine boot. As of
this revision its `overworld_preset` field is an object
(`{"type": "minecraft:multi_noise", "preset": "minecraft:overworld"}`),
not a bare string -- see "JSON shape change" above. This demo is explicitly
**one example wiring, not the generic mechanism itself** -- the generic
mechanism is `NetherFloorBiomeSource`'s delegate-codec capability, usable
on any operator's own dimension JSON.

## Architecture question (reviewer comment 58116): can the chosen generator/settings/biome source be preserved, or what hook blocks it?

**Confirmed: no Mixin tooling exists in this repository.**
`find . -iname "*.mixins.json"` returns nothing; `grep -ri mixin build.gradle
settings.gradle gradle.properties` returns nothing; `grep -i mixin
src/main/templates/META-INF/neoforge.mods.toml` (the only `neoforge.mods.toml`
in this repo -- templated into the real one at build time by
`generateModMetadata`; there is no `META-INF` under `src/main/resources`
itself) returns nothing, i.e. no mixin config is registered there either.
No Mixin Gradle plugin is applied in `build.gradle`.

**Biome-source-side preservation (this ticket's scope) is fully achievable
without Mixin, and this revision ships it.** Vanilla's own `minecraft:noise`
chunk generator type reads `biome_source` as an ordinary, independently
substitutable codec field -- already exploited pre-632 by this mod's own
preset, and now generalized by `BiomeSource.CODEC` (item 3 above) to accept
literally any registered `BiomeSource`, not just vanilla's named presets.
No mixin, no custom chunk-generator subclass, needed for this.

**Terrain/decoration-side preservation of an arbitrary ALREADY-SELECTED
third-party `ChunkGenerator` is NOT achievable through public NeoForge API
alone, confirmed.** `NoiseGeneratorSettings` is a monolithic record decoded
from a single resource with no public partial-override mechanism, and
`NetherFloorNoiseChunkGenerator#applyBiomeDecoration` only runs for
dimensions actually using THIS mod's own registered chunk generator type
(`netherdepths:nether_floor_noise`) -- it cannot be injected into an
arbitrary third-party generator class this mod does not register, since
that would require overriding a method on a class this mod never
instantiates. The only way to intercept an arbitrary already-selected
`ChunkGenerator` subclass's own terrain/decoration pipeline is a Mixin into
that class, which this project has no tooling for -- confirmed above, and
correctly out of this ticket's bounded scope as build-infrastructure work.

**Re FreeTerraForged 1.0.0 specifically (comment 58106): plausible but NOT
independently verifiable from this repository.** John's own read of the
installed build's disposable preset export shows it overriding vanilla's
own `data/minecraft/dimension_type/overworld.json` and
`data/minecraft/worldgen/noise_settings/overworld.json` resource IDs via
datapack, with `level.dat` still referencing `minecraft:overworld` --
consistent with (but not proof of) a datapack-level override riding on
vanilla's own `minecraft:noise` generator type rather than a custom
`ChunkGenerator` Java subclass. This repository has no FreeTerraForged jar,
dependency, or datapack export to compile against or inspect directly, so
this mod's own code cannot confirm or refute that reading -- it is relayed
here as John's evidence, not independently verified. **If** that reading is
accurate, then for that specific installed build, this revision's
generic-biome-source-delegate fix is sufficient for biome preservation
above the seam (FreeTerraForged's own custom biome source, if registered
as one, can now be the `overworld_preset` delegate directly), and the
narrower remaining question -- whether this mod's below-seam terrain gate
can run without forking FreeTerraForged's own `overworld.json` noise
settings resource -- stays open and **unverified either way** without the
actual jar: this mod cannot determine from here whether FreeTerraForged's
density functions/terrain shape could coexist with
`NetherFloorSeamGateDensityFunction` inside the SAME noise-settings
resource (FreeTerraForged's own) without forking it, or whether that
resource's own density function tree structure would even accept wrapping
the way `nether_floor_overworld.json`'s does. This is Tayne's own Zippy
sandbox verification to run, not something this pass can resolve.

## Y-2 / off-by-one biome resolution investigation (reviewer comment 58122)

Investigated directly against this environment's own decompiled
`net.minecraft.world.level.biome.BiomeManager#getBiome(BlockPos)` -- the
method every REAL in-game biome query (mob spawning, ambient sound, the F3
debug screen) actually goes through, not `BiomeSource#getNoiseBiome`
directly. Confirmed: it subtracts 2 from each coordinate before computing
its quart-cell anchor (`int j = pos.getY() - 2; int i1 = j >> 2;`), then
picks the nearest of the 8 surrounding quart-cell corners via a per-position
noise "fiddle" -- vanilla's own universal biome-zoom smoothing, applied
identically at every biome boundary in the game, not something unique to
this mod's seam.

**Conclusion: this mod's own seam arithmetic is already correct at the
resolution it actually controls, and the blur is bounded, explained, and
NOT silently rounded away.** `NetherFloorBiomeSource#getNoiseBiome` and
`NetherFloorOverworldPreset#isBelowSeamGivenContinentalness` are only ever
asked "which raw biome owns THIS quart cell" -- exactly the contract
`BiomeSource#getNoiseBiome` is specified to answer, and exactly what gets
written once per quart cell into each chunk's biome storage at generation
time. `NetherFloorBiomeResolutionOffsetTest` proves (a) the Y-2 shift
directly, reproducing John's own `-192`/`-191` example against a depth-64
band bottoming at `-256`; (b) the shift is bounded to at most one quart
cell (4 blocks) before the fuzzy pick, confirmed for a sweep of boundary
Y values; (c) the same bound holds independent of band depth, including
the review's own non-default, non-64-aligned depth (65); and (d) a real
`BiomeManager` round trip (not just the reproduced formula) resolves to one
of the predicted adjacent quart cells. "Fixing" this inside
`NetherFloorBiomeSource` would mean either silently rounding/widening the
configured depth to hide it (the ticket explicitly forbids this) or
disabling vanilla's own universal biome-zoom smoothing, which is not a
`BiomeSource`-level change at all -- it would require a Mixin into
`BiomeManager` itself, which this project has no tooling for (same finding
as above). A column more than one quart cell from the seam is never
affected; only the immediate boundary columns are, exactly where vanilla's
own biome blending already applies at every other biome edge in the game.

## What's verified vs. documented-but-unverified vs. a concrete incompatibility

- **Verified (vanilla):** the generic activation path (`isGenericNetherFloorBiomeSource`),
  the generalized band arithmetic (`genericBandBounds`/`bandBoundsFor`,
  covered by `NetherFloorGenericBandTest` for this preset's own `-64`
  floor, the ticket's own `-128` deeper-dimension example, the default
  64-block depth, and a non-default, non-64-aligned depth of 65), the
  `min_y` two-sources-of-truth reconciliation (`minYMatchesLevel`), the
  generalized delegate `BiomeSource` codec on `NetherFloorBiomeSource`
  (compiles and decodes against real vanilla `BiomeSource` implementations
  via `BiomeSource.CODEC`), the Y-2 biome-resolution bound
  (`NetherFloorBiomeResolutionOffsetTest`, including a real `BiomeManager`
  round trip), and the shipped `nether_floor_generic_overworld.json`
  artifact's updated structure are all covered by fast no-boot tests and
  compile against this mod's real classes. **Real in-game terrain/biome/
  mob/structure generation under this new preset, and real composition
  with a genuinely third-party `BiomeSource` (none exist in this repo to
  test against), has NOT been run through a live client/server in this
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
can never become `false` where it used to be `true`. `bandBoundsFor(-64, 64.0)`
(and its one-argument overload, used everywhere the existing preset's own
call sites never had a depth concept) always resolves to
`NetherFloorBoundaryConfig.currentBounds()` -- the exact live,
user-configurable range the existing preset already used unconditionally
-- since the existing preset's own `minY`/depth are always `-64`/`64`.
`NetherFloorBiomeSource`'s `min_y` field still defaults to `-64` and its
new `depth` field defaults to `64.0`; the existing preset's own JSON never
sets either, so that preset's biome source decodes to the exact same
*numeric* state as before. The one REAL change to that preset's own JSON
this revision makes is the `overworld_preset` field's shape (bare string
-> `BiomeSource` object, see "JSON shape change" above) -- required by the
delegate-codec generalization itself, and exercised by the updated
`NetherFloorOverworldPresetDatapackContractTest`/`NetherFloorGenericOverworldPresetDatapackContractTest`.
The existing `NetherFloorSeamArithmeticTest` and `NetherFloorNyliumSurfaceRuleTest`
suites pass completely unmodified; the two datapack-contract suites and
`NetherFloorGenericBandTest` were extended (not behaviorally altered) to
cover this revision's new fields (see the full `./gradlew test` run
recorded in this ticket's final report -- 63 tests, 0 failures).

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
  `NetherFloorGenericOverworldPresetDatapackContractTest`,
  `NetherFloorBiomeResolutionOffsetTest`) is plain JUnit, no `@GameTest`,
  no server bootstrap.
- Does not add a second world preset as "the" generic compatibility path.
  `nether_floor_generic_overworld.json` remains one example wiring, kept
  for regression coverage of the delegate-codec mechanism; the mechanism
  itself (`NetherFloorBiomeSource`'s generic `BiomeSource` delegate) is
  what's generic, usable on any operator's own dimension JSON, not this
  preset.
