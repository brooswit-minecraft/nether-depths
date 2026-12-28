package io.github.brooswitminecraft.netherdepths;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * No-boot checks that {@link NetherFloorLevelCalls} reaches the wrapped level's own method, with the arguments and
 * the answer untouched. The level is a recording {@link Proxy}: a real one, and any real block state, needs a
 * booted game.
 */
class NetherFloorLevelCallsTest {

    private final List<String> reached = new ArrayList<>();

    private static WorldGenLevel level(InvocationHandler handler) {
        return (WorldGenLevel) Proxy.newProxyInstance(
                WorldGenLevel.class.getClassLoader(), new Class<?>[] {WorldGenLevel.class}, handler);
    }

    /** Records each call and answers {@code answer}. */
    private WorldGenLevel recording(Object answer) {
        return level((proxy, method, args) -> {
            reached.add(method.getName() + (args == null ? "[]" : Arrays.toString(args)));
            return answer;
        });
    }

    /** What the overlay's wrappers do with a call they have no rule for. */
    private static WorldGenLevel forwarding(WorldGenLevel target) {
        return level((proxy, method, args) -> NetherFloorLevelCalls.forward(target, method, args));
    }

    @Test
    void frequentCallsReachTheirOwnMethod() {
        BlockPos pos = new BlockPos(-3, -40, 17);
        Predicate<BlockState> any = state -> true;
        WorldGenLevel yes = forwarding(recording(true));
        assertTrue(yes.isEmptyBlock(pos));
        assertTrue(yes.isStateAtPosition(pos, any));
        assertTrue(yes.ensureCanWrite(pos));
        assertEquals(List.of("isEmptyBlock[" + pos + "]", "isStateAtPosition[" + pos + ", " + any + "]",
                "ensureCanWrite[" + pos + "]"), reached);
        reached.clear();
        assertEquals(71, forwarding(recording(71)).getHeight(Heightmap.Types.WORLD_SURFACE_WG, -5, 9));
        assertEquals(List.of("getHeight[WORLD_SURFACE_WG, -5, 9]"), reached);
        reached.clear();
        forwarding(recording(null)).getBlockState(pos);
        forwarding(recording(null)).getFluidState(pos);
        forwarding(recording(null)).getBiome(pos);
        assertEquals(List.of("getBlockState[" + pos + "]", "getFluidState[" + pos + "]", "getBiome[" + pos + "]"), reached);
    }

    @Test
    void theCallersOwnPositionIsPassedOn() {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(1, 2, 3);
        Object[] seen = new Object[1];
        forwarding(level((proxy, method, args) -> {
            seen[0] = args[0];
            return null;
        })).getBlockState(pos);
        assertSame(pos, seen[0]);
    }

    @Test
    void everyOtherCallIsForwardedToo() {
        BlockPos pos = new BlockPos(4, 5, 6);
        assertEquals(-64, forwarding(recording(-64)).getMinBuildHeight());
        // No block state exists without a booted game, so these take the general route.
        assertTrue(forwarding(recording(true)).setBlock(pos, null, 3));
        assertTrue(forwarding(recording(true)).setBlock(pos, null, 3, 512));
        assertEquals(List.of("getMinBuildHeight[]", "setBlock[" + pos + ", null, 3]", "setBlock[" + pos + ", null, 3, 512]"), reached);
    }

    @Test
    void theLevelsOwnExceptionComesOut() {
        IllegalStateException own = new IllegalStateException("outside the region");
        WorldGenLevel failing = forwarding(level((proxy, method, args) -> {
            throw own;
        }));
        assertSame(own, assertThrows(IllegalStateException.class, () -> failing.getBlockState(BlockPos.ZERO)));
        assertSame(own, assertThrows(IllegalStateException.class, failing::getMinBuildHeight));
    }

    @Test
    void aTargetThatIsNoLevelIsForwardedByReflection() throws Throwable {
        Method method = List.class.getMethod("get", int.class);
        assertEquals("b", NetherFloorLevelCalls.forward(List.of("a", "b"), method, new Object[] {1}));
    }
}
