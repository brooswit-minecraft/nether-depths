bump: patch

### Added
- `/netherdepths exposedfluids [radius]` (permission level 2): a read-only
  count of fluid sources in the Overworld Nether-floor band that face air
  without a pending fluid update, by lava or water and by whether the source
  is original Overworld terrain, with example coordinates. It is a locator for
  comparing worlds, not a pass or fail test. It never loads chunks and never
  writes.

### Fixed
- Lava or water sealed in the original Overworld terrain no longer stays
  frozen when the Nether-floor carve opens air next to it. Newly generated
  chunks give each newly exposed fluid one normal fluid update, within the
  chunk or, across an edge, only for neighbour chunks generation already
  holds. Fluids that already faced an existing Overworld cave are left as
  they were. No chunks are loaded and existing saves are unchanged. Server
  config `netherFloorOverlayExposedFluidUpdates` (default true) can turn it
  off.
