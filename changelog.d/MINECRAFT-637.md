bump: minor

### Added
- Inside the active Overworld Nether-floor band, piglins (including
  brutes) and hoglins no longer zombify, and an already-zombified
  piglin/zoglin that enters the band reverts to a living piglin/hoglin,
  preserving a piglin's brute/non-brute subtype where known.
- Villagers and illagers (pillagers, vindicators, evokers, illusioners)
  zombify after sustained exposure inside the band without needing a
  zombie attack. A zombie villager produced this way is marked so only
  this mod's own conversions are ever auto-reversed; when it rises above
  the band it is restored to a normal villager (even if originally an
  illager), carrying over villager data, XP, trade offers and gossip. An
  illager mid-conversion that is an active raid participant has its raid
  membership/leadership cleaned up consistently.

### Fixed
- The anti-zombification handler used the variable per-column terrain
  seam as its boundary; it now shares the same flat
  `[minY, minY + depth)` active-band check as every other rule here, so
  prevention, conversion and reversal can never disagree about where the
  boundary is.
