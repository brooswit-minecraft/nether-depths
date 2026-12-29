package io.github.brooswitminecraft.netherdepths;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.concurrent.atomic.AtomicInteger;

/** Optional, bounded measurement of boundary builds; never changes biome lookup order or cache policy. */
final class NetherFloorBoundaryMetrics {
    static final String BUILD_MS = "netherdepths.boundary.build_ms";
    static final String LOOKUP_MS = "netherdepths.boundary.lookup_ms";
    static final String HITS = "netherdepths.boundary.cache_hits";
    static final String MISSES = "netherdepths.boundary.cache_misses";
    static final String EVICTIONS = "netherdepths.boundary.cache_evictions";
    static final int INTERVAL = 64;
    private static final String API = "io.github.brooswitminecraft.observability.ObservabilityApi";

    interface Port {
        boolean enabled();
        void record(String name, double value);
    }

    /** Confined to the thread and lifetime of one sampled build. */
    static final class Sample {
        final long start = System.nanoTime();
        long lookupNanos;
        int misses;
        int evictions;
    }

    private static final class Holder {
        static final NetherFloorBoundaryMetrics INSTANCE = discover();
    }
    static NetherFloorBoundaryMetrics instance() { return Holder.INSTANCE; }
    private volatile Port port;
    private final AtomicInteger builds = new AtomicInteger();

    NetherFloorBoundaryMetrics(Port port) { this.port = port; }

    private static NetherFloorBoundaryMetrics discover() {
        try {
            return bind(Class.forName(API,false,NetherFloorBoundaryMetrics.class.getClassLoader()));
        } catch (ClassNotFoundException | LinkageError | SecurityException unavailable) {
            return new NetherFloorBoundaryMetrics(null);
        }
    }

    static NetherFloorBoundaryMetrics bind(Class<?> api) {
        try {
            var lookup = MethodHandles.publicLookup();
            var register = lookup.findStatic(api,"registerHistogram",
                MethodType.methodType(boolean.class,String.class,String.class));
            var enabled = lookup.findStatic(api,"enabled",MethodType.methodType(boolean.class));
            var record = lookup.findStatic(api,"record",MethodType.methodType(void.class,String.class,double.class));
            if (!(boolean) register.invokeExact(BUILD_MS,"ms")
                || !(boolean) register.invokeExact(LOOKUP_MS,"ms")
                || !(boolean) register.invokeExact(HITS,"{cell}")
                || !(boolean) register.invokeExact(MISSES,"{cell}")
                || !(boolean) register.invokeExact(EVICTIONS,"{cell}")) {
                return new NetherFloorBoundaryMetrics(null);
            }
            return new NetherFloorBoundaryMetrics(new ReflectivePort(enabled,record));
        } catch (Throwable incompatible) {
            rethrowFatal(incompatible);
            return new NetherFloorBoundaryMetrics(null);
        }
    }

    Sample begin() {
        Port current = port;
        if (current == null || (builds.incrementAndGet() & (INTERVAL-1)) != 0) return null;
        try { return current.enabled() ? new Sample() : null; }
        catch (RuntimeException | LinkageError unavailable) { port = null; return null; }
    }

    void finish(Sample sample, int queries) {
        Port current = port;
        if (current == null || sample == null) return;
        double elapsed = (System.nanoTime()-sample.start)/1_000_000.0;
        try {
            current.record(BUILD_MS,elapsed);
            current.record(LOOKUP_MS,sample.lookupNanos/1_000_000.0);
            current.record(HITS,queries-sample.misses);
            current.record(MISSES,sample.misses);
            current.record(EVICTIONS,sample.evictions);
        } catch (RuntimeException | LinkageError unavailable) { port = null; }
    }

    private record ReflectivePort(MethodHandle enabledHandle,MethodHandle recordHandle) implements Port {
        public boolean enabled() {
            try { return (boolean) enabledHandle.invokeExact(); }
            catch (Throwable failure) { rethrowFatal(failure); throw new IllegalStateException("Optional metrics unavailable"); }
        }
        public void record(String key,double value) {
            try { recordHandle.invokeExact(key,value); }
            catch (Throwable failure) { rethrowFatal(failure); throw new IllegalStateException("Optional metrics unavailable"); }
        }
    }

    private static void rethrowFatal(Throwable failure) {
        if (failure instanceof VirtualMachineError fatal) throw fatal;
        if (failure instanceof ThreadDeath fatal) throw fatal;
    }
}
