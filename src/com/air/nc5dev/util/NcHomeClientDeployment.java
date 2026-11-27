package com.air.nc5dev.util;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/**
 * 同一 NC HOME 的部署和重命名共用互斥范围。 Coordinate deployment and renaming for each NC HOME.
 */
public final class NcHomeClientDeployment {
    private static final Map<Path, State> ACTIVE = new HashMap<>();

    private NcHomeClientDeployment() {
    }

    public static Lease tryDeploy(File home) throws IOException {
        Path key = home.getCanonicalFile().toPath();
        synchronized (ACTIVE) {
            State state = ACTIVE.computeIfAbsent(key, ignored -> new State());
            if (state.maintenance) return null;
            state.deployments++;
            return () -> release(key, false);
        }
    }

    public static Lease pause(File home, Runnable checkCanceled) throws IOException {
        Path key = home.getCanonicalFile().toPath();
        synchronized (ACTIVE) {
            State state = ACTIVE.computeIfAbsent(key, ignored -> new State());
            if (state.maintenance) throw new IOException("该 NC HOME 已有重命名或回滚任务");
            state.maintenance = true;
            // 标记暂停后再等在途复制完成，新的监听事件直接跳过。 Drain in-flight copies after pausing new deployments.
            boolean paused = false;
            try {
                while (state.deployments > 0) {
                    checkCanceled.run();
                    ACTIVE.wait(100);
                }
                checkCanceled.run();
                paused = true;
                return () -> release(key, true);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("等待客户端部署结束时被中断", e);
            } finally {
                if (!paused) release(key, true);
            }
        }
    }

    private static void release(Path key, boolean maintenance) {
        synchronized (ACTIVE) {
            State state = ACTIVE.get(key);
            if (maintenance) state.maintenance = false;
            else state.deployments--;
            if (!state.maintenance && state.deployments == 0) ACTIVE.remove(key);
            ACTIVE.notifyAll();
        }
    }

    public interface Lease extends AutoCloseable {
        @Override
        void close();
    }

    private static final class State {
        boolean maintenance;
        int deployments;
    }
}
