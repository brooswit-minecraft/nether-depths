bump: minor

### Added
- `/netherdepths cliffs [radius]` (permission level 2): a read-only report
  on tall walls below the Overworld Nether-floor seam in already loaded
  chunks, attributing each one to Deep Dark cell preservation, the seam, or
  Nether density thresholding, with how many sit on 4-block biome cell
  lines. It never loads chunks and never writes blocks.
