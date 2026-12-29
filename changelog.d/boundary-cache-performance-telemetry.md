bump: patch

### Added
- Optional sampled Deep Dark boundary build timing, biome lookup time and cache hit, miss and eviction histograms through the existing consent-gated Sickos Observability API. Maintains the same per-worker cache capacity, keying, source queries and eviction order. No hard dependency, world positions, player labels or direct network export.
