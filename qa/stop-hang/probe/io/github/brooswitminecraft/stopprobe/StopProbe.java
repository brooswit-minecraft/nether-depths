package io.github.brooswitminecraft.stopprobe;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collection;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReferenceArray;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;

/** QA only: when a stop takes over 20 seconds, says which part of each level's chunk map still has work. */
@Mod("stopprobe")
public final class StopProbe {

    public StopProbe() {
        NeoForge.EVENT_BUS.addListener((ServerStoppingEvent event) -> {
            Thread thread = new Thread(() -> watch(event.getServer()), "stop-probe");
            thread.setDaemon(true);
            thread.start();
        });
    }

    private static void watch(MinecraftServer server) {
        try {
            for (int round = 0; round < 3; round++) {
                Thread.sleep(round == 0 ? 20_000 : 5_000);
                for (ServerLevel level : server.getAllLevels()) {
                    say("round " + round + " " + level.dimension().location());
                    dump(level.getChunkSource().chunkMap);
                }
            }
            say("END");
        } catch (Throwable failure) {
            say("failed " + failure);
        }
    }

    private static void say(String text) {
        System.out.println("[PROBE] " + text);
    }

    private static Object field(Object owner, String name) {
        for (Class<?> c = owner.getClass(); c != null; c = c.getSuperclass()) {
            try {
                Field field = c.getDeclaredField(name);
                field.setAccessible(true);
                return field.get(owner);
            } catch (NoSuchFieldException e) {
                continue;
            } catch (Throwable e) {
                return "?" + e;
            }
        }
        return "?no field " + name;
    }

    private static Object call(Object owner, String name) {
        for (Class<?> c = owner.getClass(); c != null; c = c.getSuperclass()) {
            try {
                Method method = c.getDeclaredMethod(name);
                method.setAccessible(true);
                return method.invoke(owner);
            } catch (NoSuchMethodException e) {
                continue;
            } catch (Throwable e) {
                return "?" + e;
            }
        }
        return "?no method " + name;
    }

    private static String size(Object o) {
        if (o instanceof Collection<?> c) return "size " + c.size();
        if (o instanceof Map<?, ?> m) return "size " + m.size();
        return String.valueOf(o);
    }

    /** The unload runnables going round the queue, and what keeps each from being ready for saving. */
    private static void spinning(Object map) {
        if (!(field(map, "unloadQueue") instanceof java.util.Queue<?> queue)) return;
        Map<String, Integer> seen = new TreeMap<>();
        for (int i = 0; i < 20_000_000 && seen.size() < 12; i++) {
            Object run = queue.peek();
            if (run == null) continue;
            Object fn = field(run, "fn");
            if (fn == null || fn instanceof String) {
                if (fn != null) seen.merge("unreadable " + fn, 1, Integer::sum);
                continue;
            }
            Object holder = null;
            Object at = null;
            for (Field f : fn.getClass().getDeclaredFields()) {
                try {
                    f.setAccessible(true);
                    Object v = f.get(fn);
                    if (v instanceof net.minecraft.server.level.ChunkHolder) holder = v;
                    if (v instanceof Long) at = v;
                } catch (Throwable e) {
                    seen.merge("unreadable " + e, 1, Integer::sum);
                }
            }
            if (holder == null) continue;
            Map<?, ?> updating = (Map<?, ?>) field(map, "updatingChunkMap");
            Map<?, ?> pending = (Map<?, ?>) field(map, "pendingUnloads");
            seen.merge((at == null ? "?" : pos(at)) + " refs=" + field(holder, "generationRefCount") + " saveSyncDone="
                    + ((CompletableFuture<?>) field(holder, "saveSync")).isDone() + " ticketLevel=" + field(holder, "ticketLevel")
                    + " inUpdatingMap=" + (updating.get(at) == holder) + " inPendingUnloads=" + (pending.get(at) == holder)
                    + " started=" + field(holder, "startedWork"), 1, Integer::sum);
        }
        seen.forEach((k, v) -> say(" SPINNING " + v + " x " + k));
    }

    private static void dump(Object map) {
        spinning(map);
        say(" hasWork=" + call(map, "hasWork"));
        say(" light=" + call(field(map, "lightEngine"), "hasLightWork") + " poi=" + call(field(map, "poiManager"), "hasWork")
                + " sorter=" + call(field(map, "queueSorter"), "hasWork") + " tickets=" + call(field(map, "distanceManager"), "hasTickets"));
        for (String name : new String[] {"updatingChunkMap", "visibleChunkMap", "pendingUnloads", "toDrop", "unloadQueue",
                "pendingGenerationTasks"}) {
            say(" " + name + " " + size(field(map, name)));
        }
        for (String name : new String[] {"worldgenMailbox", "mainThreadMailbox"}) {
            say(" " + name + " " + field(map, name));
        }
        Object distance = field(map, "distanceManager");
        say(" distance.chunksToUpdateFutures " + size(field(distance, "chunksToUpdateFutures"))
                + " ticketsToRelease " + size(field(distance, "ticketsToRelease")) + " tick " + field(distance, "ticketTickCounter"));
        if (field(distance, "tickets") instanceof Map<?, ?> tickets) {
            int shown = 0;
            for (Map.Entry<?, ?> e : tickets.entrySet()) {
                if (shown++ < 20) say("  ticket " + pos(e.getKey()) + " " + e.getValue());
            }
        }
        Object sorter = field(map, "queueSorter");
        say(" sorter.sleeping " + size(field(sorter, "sleeping")) + " mailbox " + field(sorter, "mailbox"));
        if (field(sorter, "queues") instanceof Map<?, ?> queues) {
            queues.forEach((k, v) -> {
                say("  queue " + k + " hasWork=" + call(v, "hasWork") + " acquired=" + field(v, "acquired")
                        + " firstLevel=" + field(v, "firstQueue"));
                if (field(v, "taskQueue") instanceof Collection<?> levels) {
                    int n = 0;
                    for (Object at : levels) {
                        if (at instanceof Map<?, ?> m && !m.isEmpty()) {
                            StringBuilder where = new StringBuilder();
                            int c = 0;
                            for (Map.Entry<?, ?> t : m.entrySet()) if (c++ < 8) where.append(pos(t.getKey())).append(size(t.getValue())).append(' ');
                            say("   level " + n + ": " + m.size() + " " + where);
                        }
                        n++;
                    }
                }
            });
        }
        if (field(map, "pendingGenerationTasks") instanceof Collection<?> tasks) {
            int shown = 0;
            for (Object task : tasks) if (shown++ < 20) say("  pending task " + task(task));
        }
        if (field(map, "updatingChunkMap") instanceof Map<?, ?> holders) holders("updating", holders);
        if (field(map, "pendingUnloads") instanceof Map<?, ?> holders) holders("unloading", holders);
    }

    private static String pos(Object key) {
        long l = ((Number) key).longValue();
        return "[" + (int) l + "," + (int) (l >> 32) + "]";
    }

    private static void holders(String name, Map<?, ?> holders) {
        Map<String, Integer> kinds = new TreeMap<>();
        int shown = 0;
        for (Map.Entry<?, ?> e : holders.entrySet()) {
            Object h = e.getValue();
            Object refs = field(h, "generationRefCount");
            Object task = field(h, "task") instanceof java.util.concurrent.atomic.AtomicReference<?> r ? r.get() : null;
            Object sync = field(h, "saveSync");
            boolean synced = !(sync instanceof CompletableFuture<?> f) || f.isDone();
            kinds.merge("ticketLevel=" + field(h, "ticketLevel") + " refs=" + refs + " saveSyncDone=" + synced
                    + " task=" + (task != null), 1, Integer::sum);
            if (shown < 40 && (task != null || !synced || !"0".equals(String.valueOf(refs)))) {
                shown++;
                say("  " + name + " " + pos(e.getKey()) + " ticketLevel=" + field(h, "ticketLevel") + " refs=" + refs
                        + " saveSyncDone=" + synced + " started=" + field(h, "startedWork") + " allowed=" + field(h, "highestAllowedStatus")
                        + " futures=" + futures(field(h, "futures")) + " task=" + (task == null ? "none" : task(task)));
            }
        }
        kinds.forEach((k, v) -> say("  " + name + " " + v + " x " + k));
    }

    private static String futures(Object array) {
        if (!(array instanceof AtomicReferenceArray<?> a)) return String.valueOf(array);
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < a.length(); i++) {
            Object f = a.get(i);
            out.append(f == null ? '-' : ((CompletableFuture<?>) f).isDone() ? 'D' : 'w');
        }
        return out.toString();
    }

    private static String task(Object task) {
        Object layer = field(task, "scheduledLayer");
        int waiting = 0;
        if (layer instanceof Collection<?> c) for (Object f : c) if (f instanceof CompletableFuture<?> x && !x.isDone()) waiting++;
        return "{" + field(task, "pos") + " target=" + field(task, "targetStatus") + " scheduled=" + field(task, "scheduledStatus")
                + " cancelled=" + field(task, "markedForCancellation") + " layer=" + size(layer) + " waiting=" + waiting
                + " needsGeneration=" + field(task, "needsGeneration") + "}";
    }
}
