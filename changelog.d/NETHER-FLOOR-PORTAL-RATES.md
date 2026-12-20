bump: minor

### Changed
- Complete portal frames in the Overworld Nether-floor overlay's band are now much easier to come
  across: the unlit frame gets one placement attempt per 256 by 256 blocks (was 512 by 512) and the
  lit portal one per 384 by 384 blocks (was 1024 by 1024), and each attempt tries up to 4 sites in
  its chunk instead of 1. The lit portal stays less common than the unlit frame (about 0.44 times as
  many attempts) but is no longer ultra-rare. Site rules (below Y 0, inside the band's pure Nether
  rows, clear of Deep Dark, a landing pocket) are unchanged, an unlit frame never shares the lit
  portal's chunk, and only newly generated chunks are affected.
