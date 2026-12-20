bump: minor

### Added
- Rare complete Nether portal frames in the Overworld Nether-floor overlay's band, separate
  from ruined portals: an unlit obsidian frame
  (`netherdepths:nether_floor_overlay_portal_frame`, about one attempt per 32 by 32 chunks) and
  an even rarer portal that generates already lit
  (`netherdepths:nether_floor_overlay_lit_portal`, about one attempt per 64 by 64 chunks). Each
  stands in a small blackstone-floored landing pocket, entirely below Y 0 so the below-zero
  portal rules apply, inside the band's pure Nether rows and clear of preserved Deep Dark. Later
  overlay passes leave the frame, portal blocks and pocket alone. Both are on by default
  (`netherFloorOverlayPortalFrame`, `netherFloorOverlayLitPortal`) and only affect newly
  generated chunks. The real Nether and the `nether_floor_overworld` preset are unchanged.
- A generated lit portal is registered as a portal when its chunk loads, so the return trip
  from the Nether finds it instead of carving a new portal beside it.
- `/netherdepths portalframe [radius]` reports, from loaded chunks only, whether each variant can
  start here, each start's frame, portal blocks, pocket, Y limit, band fit and portal
  registration, and start counters. `/netherdepths portalframe place <unlit|lit>` places either
  variant near the player on a disposable test world, using the same site rule.
  `/netherdepths portalframe returnpick`, run in the Nether, says where the return trip would
  land and whether that is a generated lit portal or another portal (normal linking).
