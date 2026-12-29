package io.github.brooswitminecraft.netherdepths;

import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class NetherFloorBoundaryMetricsTest {
    public static final class Api {
        static final Map<String,String> schema = new LinkedHashMap<>();
        static final Map<String,Double> values = new LinkedHashMap<>();
        static boolean enabled, fail;
        static int checks;
        public static boolean registerHistogram(String name,String unit) { schema.put(name,unit); return true; }
        public static boolean enabled() { checks++; return enabled; }
        public static void record(String name,double value) {
            if (fail) throw new IllegalStateException("observer failure");
            values.put(name,value);
        }
        static void reset(){schema.clear();values.clear();enabled=false;fail=false;checks=0;}
    }
    @Test void sampledBuildCountsActualCacheHitsMissesAndEvictionsWithoutChangingOrder() {
        Api.reset();
        var metrics=NetherFloorBoundaryMetrics.bind(Api.class);
        assertEquals(5,Api.schema.size());
        for(int i=0;i<NetherFloorBoundaryMetrics.INTERVAL;i++) assertNull(metrics.begin());
        assertEquals(1,Api.checks);
        assertTrue(Api.values.isEmpty());
        Api.enabled=true;
        for(int i=1;i<NetherFloorBoundaryMetrics.INTERVAL;i++) assertNull(metrics.begin());
        var sample=metrics.begin();
        assertNotNull(sample);
        var cache=new NetherFloorRecentCells();
        var control=new NetherFloorRecentCells();
        int[] asked={0}, controlAsked={0};
        var source=(NetherFloorRecentCells.Cell)(x,y,z)->(++asked[0]&1)==0;
        var controlSource=(NetherFloorRecentCells.Cell)(x,y,z)->(++controlAsked[0]&1)==0;
        int queries=0;
        for(int i=0;i<NetherFloorRecentCells.CELLS+1;i++) {
            assertEquals(control.isDeepDark(i,0,0,controlSource),cache.isDeepDark(i,0,0,source,sample));
            queries++;
        }
        for(int i=0;i<7;i++){
            assertEquals(control.isDeepDark(1,0,0,controlSource),cache.isDeepDark(1,0,0,source,sample));
            queries++;
        }
        assertEquals(controlAsked[0],asked[0]);
        metrics.finish(sample,queries);
        assertEquals(7.0,Api.values.get(NetherFloorBoundaryMetrics.HITS));
        assertEquals((double)NetherFloorRecentCells.CELLS+1,Api.values.get(NetherFloorBoundaryMetrics.MISSES));
        assertEquals(1.0,Api.values.get(NetherFloorBoundaryMetrics.EVICTIONS));
        assertTrue(Api.values.get(NetherFloorBoundaryMetrics.BUILD_MS)>=0);
        assertTrue(Api.values.get(NetherFloorBoundaryMetrics.LOOKUP_MS)>=0);
    }
    @Test void observerUnavailableOrFailedDoesNotAffectGeneration() {
        var absent=NetherFloorBoundaryMetrics.bind(Object.class);
        for(int i=0;i<128;i++) assertNull(absent.begin());
        Api.reset(); Api.enabled=true;
        var metrics=NetherFloorBoundaryMetrics.bind(Api.class);
        for(int i=1;i<NetherFloorBoundaryMetrics.INTERVAL;i++) assertNull(metrics.begin());
        var sample=metrics.begin();
        assertNotNull(sample);
        Api.fail=true;
        assertDoesNotThrow(()->metrics.finish(sample,0));
        for(int i=0;i<128;i++) assertNull(metrics.begin());
        assertEquals(1,Api.checks);
    }
}
