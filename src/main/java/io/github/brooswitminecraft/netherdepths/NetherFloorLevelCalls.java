package io.github.brooswitminecraft.netherdepths;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Hands a call made on one of the overlay's level wrappers ({@link java.lang.reflect.Proxy}) on to the level
 * underneath. The handful of methods features call for nearly every block are called directly; everything else,
 * including methods other mods add to the interface, goes through reflection. Either way the level's own
 * implementation runs with the same arguments, and an exception it throws comes out as itself.
 */
final class NetherFloorLevelCalls {

    private NetherFloorLevelCalls() {
    }

    static Object forward(Object target, Method method, Object[] args) throws Throwable {
        if (args != null && target instanceof WorldGenLevel level) {
            switch (method.getName()) {
                case "getBlockState" -> {
                    if (args.length == 1 && args[0] instanceof BlockPos pos) {
                        return level.getBlockState(pos);
                    }
                }
                case "getFluidState" -> {
                    if (args.length == 1 && args[0] instanceof BlockPos pos) {
                        return level.getFluidState(pos);
                    }
                }
                case "isEmptyBlock" -> {
                    if (args.length == 1 && args[0] instanceof BlockPos pos) {
                        return level.isEmptyBlock(pos);
                    }
                }
                case "isStateAtPosition" -> {
                    if (args.length == 2 && args[0] instanceof BlockPos pos && args[1] instanceof Predicate<?> test) {
                        @SuppressWarnings("unchecked")
                        Predicate<BlockState> stateTest = (Predicate<BlockState>) test;
                        return level.isStateAtPosition(pos, stateTest);
                    }
                }
                case "setBlock" -> {
                    if (args.length == 3 && args[0] instanceof BlockPos pos && args[1] instanceof BlockState state
                            && args[2] instanceof Integer flags) {
                        return level.setBlock(pos, state, flags);
                    }
                    if (args.length == 4 && args[0] instanceof BlockPos pos && args[1] instanceof BlockState state
                            && args[2] instanceof Integer flags && args[3] instanceof Integer recursionLeft) {
                        return level.setBlock(pos, state, flags, recursionLeft);
                    }
                }
                case "ensureCanWrite" -> {
                    if (args.length == 1 && args[0] instanceof BlockPos pos) {
                        return level.ensureCanWrite(pos);
                    }
                }
                case "getHeight" -> {
                    if (args.length == 3 && args[0] instanceof Heightmap.Types type && args[1] instanceof Integer x
                            && args[2] instanceof Integer z) {
                        return level.getHeight(type, x, z);
                    }
                }
                case "getBiome" -> {
                    if (args.length == 1 && args[0] instanceof BlockPos pos) {
                        return level.getBiome(pos);
                    }
                }
                default -> {
                }
            }
        }
        try {
            return method.invoke(target, args);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }
}
