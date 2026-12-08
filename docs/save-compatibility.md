# MINECRAFT-618: save compatibility

**Fresh-world-only for the `nether_floor_overworld` world preset. No
registry migration is implemented or planned.**

This mod's resource/data namespace is `netherdepths`, distinct from
Personal End Islands' `personalendislands` namespace it was extracted
from. A world generated under PEI's `personalendislands:nether_floor_overworld`
world preset baked that preset's specific registry references (noise
settings, biome source, structure sets, the world preset id itself) into
the world's own saved dimension generator settings at creation time.
Removing PEI's Nether code (MINECRAFT-616, in parallel) and/or installing
this mod does **not** retroactively relink that existing world onto
`netherdepths:nether_floor_overworld` -- the IDs do not match, by design
(this mod has no dependency on, and does not silently inherit, PEI's
namespace).

Concretely:

- A **new** world created with this mod installed, selecting its own
  `netherdepths:nether_floor_overworld` world preset ("Overworld (Nether
  Floor Preview)"), works as documented.
- An **existing** world created under PEI's `personalendislands:nether_floor_overworld`
  preset is untouched by this mod -- this mod never writes to, rewrites,
  or re-opens that world's dimension generator settings. Whether that
  world continues to load at all depends entirely on whether
  `personalendislands`'s own worldgen registry entries are still present
  (i.e. on MINECRAFT-616's own removal timeline and choices), not on
  anything in this repository.
- The vanilla Overworld, Nether and End (the default world type, not the
  opt-in preset) are never affected by either mod and always load
  normally.

Players and server operators who want this mod's Nether worldgen on an
existing world must start a fresh world (or a fresh Nether dimension via
a per-dimension datapack, outside this mod's scope) -- this mod does not
attempt in-place conversion.
