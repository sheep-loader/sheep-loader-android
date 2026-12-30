package sheep.api.core;

import sheep.api.SheepApi;

import java.util.concurrent.Callable;
import java.util.concurrent.Future;

/** Safe main/game-logic-thread task submission facade. */
public final class GameTasks {
    private GameTasks() {
    }

    public static boolean isMainThread() {
        try {
            return SheepApiRuntime.get() != null && SheepApi.isMainThread();
        } catch (Throwable t) {
            return false;
        }
    }

    public static void requireMainThread() {
        if (SheepApiRuntime.get() != null && !isMainThread()) {
            throw new IllegalStateException("must be called on the game main/logic thread");
        }
    }

    public static void runOnMainThread(Runnable task) {
        SheepApi.scheduler().runOnMainThread(task);
    }

    public static <T> Future<T> submit(Callable<T> task) {
        return SheepApi.scheduler().submit(task);
    }

    public static <T> Future<T> callOnMainThread(Callable<T> task) {
        return SheepApi.scheduler().callOnMainThread(task);
    }

    public static Scheduler.Cancellable runLaterSeconds(double delaySeconds, Runnable task) {
        return SheepApi.scheduler().runLaterSeconds(delaySeconds, task);
    }

    public static Scheduler.Cancellable repeatSeconds(double initialDelaySeconds, double intervalSeconds, Runnable task) {
        return SheepApi.scheduler().repeatSeconds(initialDelaySeconds, intervalSeconds, task);
    }
}
