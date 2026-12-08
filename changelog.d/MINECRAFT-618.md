bump: minor

### Added
- Standalone extraction of the opt-in `nether_floor_overworld` world
  preset, its five vanilla Nether biomes/features, Nether mobs and
  glowstone decoration, anti-zombification handling, and the four
  vanilla Nether structures (fortress, bastion remnant, nether fossil,
  ruined portal), from Personal End Islands' pre-split baseline
  (`275ad18`). No Personal End Islands dependency.
- A reusable Tomb of Nether Portal book (craft: 1 book + 1 blaze powder)
  that travels Overworld <-> Nether directly, reusing vanilla's own
  portal destination lookup/creation and coordinate scaling.
- Overworld Nether portals (lighting a new one, or travelling through an
  existing lit one) stop working at or above Y=0; below Y=0 is
  untouched vanilla behavior.

### Changed
- Resource/data namespace is `netherdepths`, not `personalendislands` --
  see `docs/save-compatibility.md` for what this means for an existing
  world that already used the `nether_floor_overworld` preset.
