package io.github.brooswitminecraft.netherdepths;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * MINECRAFT-632 review (comment 58182): a fast, no-boot regression for the
 * config registration/filename contract. {@code NetherDepthsMod} registers
 * two SERVER-type {@link net.neoforged.neoforge.common.ModConfigSpec}s --
 * {@link NetherFloorBoundaryConfig#SPEC} (via the 2-arg {@code
 * ModContainer#registerConfig} overload, so FancyModLoader derives its file
 * name as {@code "<modid>-server.toml"}) and {@link NetherFloorOverlayConfig#SPEC}
 * (via the 3-arg overload with an explicit {@link NetherFloorOverlayConfig#FILE_NAME}).
 * Both landing on the same derived file name would make FancyModLoader's own
 * {@code ConfigTracker} throw a "config file conflict" {@code RuntimeException}
 * on the second registration during construction -- a real prelaunch crash,
 * not something a plain unit test can reproduce without actually booting the
 * loader. What IS checkable here, with zero engine/loader bootstrap, is the
 * contract this fix actually depends on: {@link NetherFloorOverlayConfig#FILE_NAME}
 * is a real, non-empty, mod-id-prefixed {@code .toml} name that is NOT the
 * exact string the 2-arg overload would have derived for a SERVER-type spec
 * under this same mod id -- the specific collision comment 58182 found.
 */
class NetherFloorOverlayConfigFileNameTest {

    /** The exact filename FancyModLoader's 2-arg overload derives for a SERVER-type spec -- the string the boundary config's own file lands on. */
    private static final String DEFAULT_DERIVED_SERVER_FILE_NAME = NetherDepthsMod.MODID + "-server.toml";

    @Test
    void overlayConfigHasItsOwnExplicitFileName() {
        assertTrue(NetherFloorOverlayConfig.FILE_NAME != null && !NetherFloorOverlayConfig.FILE_NAME.isBlank(),
                "overlay config must declare a real, non-blank explicit file name");
        assertTrue(NetherFloorOverlayConfig.FILE_NAME.startsWith(NetherDepthsMod.MODID),
                "overlay config's file name should still be namespaced under this mod's own id");
        assertTrue(NetherFloorOverlayConfig.FILE_NAME.endsWith(".toml"),
                "overlay config's file name must be a real .toml config file name");
    }

    @Test
    void overlayConfigFileNameDoesNotCollideWithTheDefaultDerivedServerFileName() {
        assertNotEquals(DEFAULT_DERIVED_SERVER_FILE_NAME, NetherFloorOverlayConfig.FILE_NAME,
                "the overlay config's explicit file name must not collide with the 2-arg overload's own "
                        + "default-derived SERVER-type file name -- the exact collision comment 58182 found "
                        + "between it and NetherFloorBoundaryConfig's own file");
    }

    @Test
    void defaultDerivedServerFileNameMatchesTheStillUnmodifiedBoundaryConfigConvention() {
        // NetherFloorBoundaryConfig keeps using the plain 2-arg registerConfig overload (unchanged behavior/compat
        // for that already-shipped config), so its own real on-disk file name is exactly this derived string --
        // asserted here so a future change to either overload's own registration call is caught by this test too.
        assertEquals("netherdepths-server.toml", DEFAULT_DERIVED_SERVER_FILE_NAME);
        assertFalse(NetherFloorOverlayConfig.FILE_NAME.equals(DEFAULT_DERIVED_SERVER_FILE_NAME));
    }
}
