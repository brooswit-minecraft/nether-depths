package io.github.brooswitminecraft.netherdepths;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * MINECRAFT-632 review (comment 58204, finding 1): a fast, no-boot
 * regression proving the new Mixin-wired overlay's own bounds
 * ({@link NetherFloorOverlayRegistry#prime}) can never be entangled with
 * the legacy {@code nether_floor_overworld} preset's independently
 * configurable {@link NetherFloorBoundaryConfig}.
 *
 * <p>The actual bug: {@link NetherFloorOverworldPreset#bandBoundsFor(int, double)}
 * deliberately defers to {@link NetherFloorBoundaryConfig#currentBounds()}
 * whenever {@code (minY, depth)} equals {@code (-64, DEFAULT_DEPTH)} --
 * correct for the legacy preset (whose own minY/depth are ALWAYS exactly
 * that pair, so this is "the same live-configurable range it always used,
 * zero behavior change"), but wrong for the overlay: a vanilla Overworld
 * (minY {@code -64}) left at the overlay's own DEFAULT depth (64, an
 * entirely separate config, {@link NetherFloorOverlayConfig#depth()}) hits
 * that exact same special case, so {@code bandBoundsFor} would have
 * silently handed the overlay whatever band an operator customized in the
 * UNRELATED legacy TOML. {@link NetherFloorOverlayRegistry#prime} now
 * calls {@link NetherFloorOverworldPreset#genericBandBounds(int, double)}
 * directly instead, which NEVER reads {@link NetherFloorBoundaryConfig} at
 * all -- this test can't safely construct a real "legacy config diverged"
 * scenario itself (reading the live {@code ModConfigSpec} throws outside a
 * real engine bootstrap, same limitation every other test in this suite
 * touching that config already avoids), so what IS checkable with zero
 * engine/registry dependency is the exact condition that makes this bug
 * possible in the first place, and that the fixed call site's own helper
 * is immune to it by construction.
 */
class NetherFloorOverlayBoundsIndependenceTest {

    @Test
    void theDangerousCollapseConditionIsReal() {
        // This is exactly the (minY, depth) pair a vanilla Overworld overlay at the
        // ticket's own default depth produces -- and exactly the pair bandBoundsFor
        // treats as "defer to the legacy config" (see its own Javadoc). If this ever
        // stops being true, the bug this test guards against can no longer occur via
        // this exact collapse, but a new overlay/legacy entanglement could still be
        // introduced some other way -- this assertion exists to make that collapse
        // condition visible, not to declare the whole class of bug permanently closed.
        assertTrue(NetherFloorOverworldPreset.usesConfiguredBounds(-64));
        assertEquals(NetherFloorOverworldPreset.DEFAULT_DEPTH, 64.0);
    }

    @Test
    void genericBandBoundsNeverCollapsesToTheLegacyConfigAtTheDangerousPair() {
        // The overlay's own, legacy-config-free band at minY=-64/depth=64 is exactly
        // [-64, 0) -- purely arithmetic, the overlay's own default, completely
        // independent of whatever NetherFloorBoundaryConfig's live TOML says (e.g. a
        // divergent -64/+32 customization for the LEGACY preset alone, per comment
        // 58204's own example): genericBandBounds has no code path that could ever
        // read that config, unlike bandBoundsFor at this exact (minY, depth) pair.
        NetherFloorOverworldPreset.Bounds overlayBounds =
                NetherFloorOverworldPreset.genericBandBounds(-64, NetherFloorOverworldPreset.DEFAULT_DEPTH);
        assertEquals(new NetherFloorOverworldPreset.Bounds(-64.0, 0.0), overlayBounds);
    }

    @Test
    void genericBandBoundsAtANonDefaultOverlayDepthStillIgnoresTheLegacyConfig() {
        // A non-default overlay depth (32) at the same minY=-64 the legacy preset
        // always uses -- genericBandBounds still only ever depends on its own two
        // arguments.
        NetherFloorOverworldPreset.Bounds overlayBounds = NetherFloorOverworldPreset.genericBandBounds(-64, 32.0);
        assertEquals(new NetherFloorOverworldPreset.Bounds(-64.0, -32.0), overlayBounds);
    }
}
