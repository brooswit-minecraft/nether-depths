package ndprobe;

import java.util.List;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * QA only, with ndprobe.expire. Even with max.bg.threads=1 Minecraft's pool starts a spare worker whenever the one
 * waits for a FreeTerraForged tile and lets idle ones go, so what a worker remembers moves around by chance. This is
 * one worker for good, replaced by a fresh one, which remembers nothing, only when {@link #fresh} says so.
 */
public final class OneWorker extends AbstractExecutorService {
    public static volatile OneWorker active;

    private volatile ExecutorService worker = start();

    private static ExecutorService start() {
        return Executors.newSingleThreadExecutor(task -> {
            Thread thread = new Thread(task, "Worker-One");
            thread.setDaemon(true);
            return thread;
        });
    }

    /** The chunk storage hands a small file check to the pool and the worker waits for it: that stays on the pool. */
    public static boolean askedByStorage() {
        return StackWalker.getInstance().walk(frames -> frames.limit(6)
                .anyMatch(frame -> frame.getClassName().endsWith(".IOWorker")));
    }

    void fresh() throws InterruptedException {
        ExecutorService old = worker;
        worker = start();
        old.shutdown();
        if (!old.awaitTermination(60, TimeUnit.SECONDS)) {
            throw new IllegalStateException("the first worker did not finish");
        }
    }

    @Override public void execute(Runnable task) { worker.execute(task); }
    @Override public void shutdown() { worker.shutdown(); }
    @Override public List<Runnable> shutdownNow() { return worker.shutdownNow(); }
    @Override public boolean isShutdown() { return worker.isShutdown(); }
    @Override public boolean isTerminated() { return worker.isTerminated(); }
    @Override public boolean awaitTermination(long time, TimeUnit unit) throws InterruptedException {
        return worker.awaitTermination(time, unit);
    }
}
