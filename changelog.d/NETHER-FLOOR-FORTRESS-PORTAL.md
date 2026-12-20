bump: minor

### Added
- Every Nether fortress in the Overworld Nether-floor overlay's band now generates with exactly one
  complete obsidian portal frame: on a safe landing just outside the fortress where one fits (12
  fixed places checked with the stand-alone frames' site rule) and a player can walk to it from the
  fortress (a bounded search from the start crossing's walkway: steps of at most one block, two
  clear blocks, no fluid, only terrain known when the fortress starts), otherwise in an alcove
  opening off the start bridge crossing's walkway. A landing that fits but is sealed behind rock or
  stranded on a ledge is never used. Always below Y 0, clear of Deep Dark, written once as part of
  the fortress start, and left alone by later overlay passes. Unlit by default; about one in four is
  lit (`netherFloorOverlayFortressPortalLitChance`, default 0.25, needs `netherFloorOverlayLitPortal`).
  `netherFloorOverlayFortressPortal` (default on) switches it off. Only newly generated fortresses.
- A generated lit portal's blocks are registered as portals when their chunk first loads, also when
  the frame spans chunks, so the return trip from the Nether finds them.
- `/netherdepths fortress` and `/netherdepths portalframe` report each fortress's frame.
