package io.github.brooswitminecraft.netherdepths;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.BitSet;
import java.util.function.Consumer;

/**
 * Pure, no-boot pieces of the overlay fortress's write record: a proxy that reports a write only after the
 * real level accepted it, and the per-chunk mask that write lands in.
 *
 * <p>A write refused by the level (for example vanilla's generation region turning away a block outside the
 * area it may write) is not reported, so the overlay's later passes never skip a block the fortress did not
 * place. The proxy never changes what the call returns or throws.
 *
 * <p>This class imports nothing from Minecraft so it can be unit tested without booting the game.
 */
public final class NetherFloorAcceptedWrites {

    private NetherFloorAcceptedWrites() {
    }

    /**
     * {@code delegate}, where every call is forwarded unchanged and a call to {@code method} that returns
     * {@code true} is then reported to {@code onAccepted} with its arguments. A call that returns anything
     * else, or throws, is not reported; the delegate's own exception is rethrown as is.
     */
    public static <T> T reportingAccepted(Class<T> type, T delegate, String method, Consumer<Object[]> onAccepted) {
        InvocationHandler handler = (proxy, called, args) -> {
            Object result;
            try {
                result = called.invoke(delegate, args);
            } catch (InvocationTargetException e) {
                throw e.getCause();
            }
            if (Boolean.TRUE.equals(result) && called.getName().equals(method) && args != null) {
                onAccepted.accept(args);
            }
            return result;
        };
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, handler));
    }

    /**
     * Marks block {@code (x, y, z)} in a chunk's mask, for a chunk whose rows start at {@code minBuildHeight}
     * and are {@code height} tall. Rows outside the chunk are ignored.
     */
    public static void mark(BitSet mask, int minBuildHeight, int height, int x, int y, int z) {
        int relY = y - minBuildHeight;
        if (relY < 0 || relY >= height) {
            return;
        }
        mask.set(NetherFloorFluidExposure.index(x & 15, relY, z & 15));
    }

    /** Whether block {@code (x, y, z)} is marked in a chunk's mask; a {@code null} mask marks nothing. */
    public static boolean marked(BitSet mask, int minBuildHeight, int x, int y, int z) {
        return mask != null && y >= minBuildHeight
                && mask.get(NetherFloorFluidExposure.index(x & 15, y - minBuildHeight, z & 15));
    }
}
