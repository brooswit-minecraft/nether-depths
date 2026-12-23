# Lava and structures in the Overworld overlay

The `/netherdepths` commands below are only in the QA build, see `qa-build.md`.

Lava and structures are not decorations, so they are accounted for here, apart from the
surface blocks and the features.

## Lava

Four kinds of Nether lava exist in vanilla. None of them was in the overlay before this change.

| Lava | Vanilla source | In the overlay |
| --- | --- | --- |
| Lava sea | the Nether's noise settings fill every cave below Nether Y 32 with lava | Native lava on: still lava in pure-Nether carved air below band Y 32 |
| Floor lava holes | Nether surface rule: floor tops below Nether Y 32 with no surface depth | Native lava on: placed only where lava can't flow into air; otherwise netherrack (counted) |
| Lava springs | `spring_open`, `spring_closed`, `spring_closed_double`, `spring_delta`, `spring_lava` | Native lava on: placed by the band feature pass, band-relative; open springs flow |
| Delta lava pools | `delta` in basalt deltas (lava with a magma rim) | Native lava on: placed by the band feature pass |

Separately, the band has natural lava pools, wall springs and ceiling lava falls of its own, on by
default in new worlds and richest in basalt deltas; they are not a lava sea and have their own
switch (`netherFloorOverlayLavaPools`). See `overworld-nether-floor-lava-pools.md`, which also says
how to keep a band fully lava-free.

Native lava is **off by default** (`netherFloorOverlayNativeLava = false` in
`netherdepths-overlay-server.toml`) because it changes how the band plays: half of the band's
height is below Nether Y 32. Turn it on for newly generated chunks only.

How the sea is kept from leaking:

- Only carved air with boundary blend weight 0 becomes sea: never a preserved Deep Dark cell,
  never the blend toward the original terrain, never above the carve top.
- Every sea block that touches air that is not sea (down or sideways, in the chunk or across
  an edge into a neighbour the generation region already holds) becomes netherrack instead.
  Edge air of a chunk that touches a neighbour's lava gets the same netherrack rim.
- The sea gets no fluid update, so it stays put like the real Nether's lava sea.
- No chunk is loaded for any of this.

What can still flow: open lava springs, by design, as in the Nether. Overworld caves can only be
reached by a spring's lava if they open into the band.

### Not the same as the exposed-lava fix

The exposed-lava fix (`netherFloorOverlayExposedFluidUpdates`) is about lava that was already in
the Overworld terrain and that the carve opened up: it gets one normal fluid update so it flows
instead of hanging in the ceiling. Native lava is new Nether lava. Where Overworld lava meets the
sea's rim, the rim wins and covers it.

## Structures

The mod has four Nether structure adapters for its own `nether_floor_overworld` world type, and
four overlay-only structures (see `overworld-nether-floor-overlay-fortress.md` and
`overworld-nether-floor-overlay-structures.md`):

| Structure | Adapter | Under the overlay |
| --- | --- | --- |
| Nether fortress | `netherdepths:nether_floor_fortress` | Not generated |
| Bastion remnant | `netherdepths:nether_floor_bastion_remnant` | Not generated |
| Nether fossil | `netherdepths:nether_floor_nether_fossil` | Not generated |
| Ruined portal (Nether) | `netherdepths:nether_floor_ruined_portal_nether` | Not generated |
| Overlay nether fortress | `netherdepths:nether_floor_overlay_fortress` | Generated in the band (on by default, `netherFloorOverlayFortress`) |
| Overlay bastion remnant | `netherdepths:nether_floor_overlay_bastion_remnant` | Generated in the band (on by default, `netherFloorOverlayBastionRemnant`) |
| Overlay nether fossil | `netherdepths:nether_floor_overlay_nether_fossil` | Generated in the band (on by default, `netherFloorOverlayNetherFossil`) |
| Overlay ruined portal | `netherdepths:nether_floor_overlay_ruined_portal` | Generated in the band (on by default, `netherFloorOverlayRuinedPortal`) |

Two things keep the four preset adapters out of an overlay world, each enough on its own:

1. Each adapter returns no start unless the generator's noise settings are
   `netherdepths:nether_floor_overworld` (the real-Nether gate). The overlay keeps the operator's
   own generator and settings, such as FreeTerraForged's.
2. Structure sets are only considered for biomes the dimension's biome source says it can make.
   The overlay keeps the operator's own biome source, which lists no Nether biomes; the Nether
   biomes in the band come from the overlay, not from that source.

The overlay adapters are gated on the overlay registry instead of the world type, their
structure sets are placed by an Overworld biome tag, they check the band's own biome at the
start, and every piece is placed in band Y. Overworld structures (ancient cities in the Deep
Dark, for example) are unchanged by the overlay.

`/netherdepths features` reports lava blocks per biome, sea and rim counts, and placed or
skipped lava holes, so both settings can be compared on fresh disposable worlds. The native
lava opt-in test is in `overworld-nether-floor-overlay-structures.md`.
