package com.adri.morphing.util;

import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * Centralized scheduler manager to avoid creating multiple thread pools.
 * Uses a shared thread pool for all potion effect timers.
 * This reduces memory usage and improves performance.
 */
public final class SchedulerManager {
    
    // Single shared thread pool for all interactions
    // Using 2 threads is enough for most timing operations
    private static final ScheduledExecutorService SHARED_SCHEDULER = Executors.newScheduledThreadPool(2, r -> {
        Thread t = new Thread(r, "NEP-Scheduler");
        t.setDaemon(true);  // Daemon thread - won't prevent JVM shutdown
        return t;
    });
    
    private static volatile boolean isShutdown = false;
    
    private SchedulerManager() {
        // Utility class - no instantiation
    }
    
    /**
     * Schedule a task to run after a delay.
     */
    public static ScheduledFuture<?> schedule(Runnable task, long delay, TimeUnit unit) {
        if (isShutdown) {
            return null;
        }
        try {
            return SHARED_SCHEDULER.schedule(task, delay, unit);
        } catch (RejectedExecutionException e) {
            return null;
        }
    }
    
    /**
     * Schedule a task to run repeatedly at a fixed rate.
     */
    public static ScheduledFuture<?> scheduleAtFixedRate(Runnable task, long initialDelay, long period, TimeUnit unit) {
        if (isShutdown) {
            return null;
        }
        try {
            return SHARED_SCHEDULER.scheduleAtFixedRate(task, initialDelay, period, unit);
        } catch (RejectedExecutionException e) {
            return null;
        }
    }
    
    /**
     * Shutdown the scheduler gracefully.
     * Should be called when the plugin is disabled.
     */
    public static void shutdown() {
        if (isShutdown) {
            return;
        }
        isShutdown = true;
        
        SHARED_SCHEDULER.shutdown();
        try {
            // Wait up to 2 seconds for tasks to complete
            if (!SHARED_SCHEDULER.awaitTermination(2, TimeUnit.SECONDS)) {
                SHARED_SCHEDULER.shutdownNow();
            }
        } catch (InterruptedException e) {
            SHARED_SCHEDULER.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
    
    /**
     * Check if the scheduler is still running.
     */
    public static boolean isRunning() {
        return !isShutdown && !SHARED_SCHEDULER.isShutdown();
    }
}
