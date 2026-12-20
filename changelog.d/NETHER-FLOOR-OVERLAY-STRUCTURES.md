bump: minor

### Added
- Overlay-only bastion remnants (`netherdepths:nether_floor_overlay_bastion_remnant`), Nether
  fossils (`netherdepths:nether_floor_overlay_nether_fossil`) and Nether-style ruined portals
  (`netherdepths:nether_floor_overlay_ruined_portal`) in the Overworld Nether-floor overlay's
  band, built from vanilla's pieces, pools and loot. Each starts only where its pieces fit the
  actual carved band at band-relative height, in a band biome vanilla allows, clear of
  preserved Deep Dark; the carve, native lava, surface rules, quartz and band features leave
  their blocks alone. Each is on by default (`netherFloorOverlayBastionRemnant`,
  `netherFloorOverlayNetherFossil`, `netherFloorOverlayRuinedPortal`) and only affects newly
  generated chunks. The real Nether and the `nether_floor_overworld` preset are unchanged.
- `/netherdepths structures [radius]` reports, from loaded chunks only, whether each of the
  three can start here, its starts with the fit re-checked live, its characteristic blocks and
  loot chests, and start counters.

### Changed
- Overlay fortress pillars now reach the final Nether floor in the band's unblended rows.
