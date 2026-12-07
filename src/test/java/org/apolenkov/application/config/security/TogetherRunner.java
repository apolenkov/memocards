package org.apolenkov.application.config.security;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Runs one task on many threads that are released at the same moment, and waits for all of them.
 */
final class TogetherRunner {

    private static final int WAIT_SECONDS = 60;

    private TogetherRunner() {}

    /**
     * Starts the task on the given number of threads at once and waits until every one has finished.
     *
     * @param threads number of threads
     * @param task the work of each thread
     * @throws InterruptedException if the waiting thread is interrupted
     * @throws ExecutionException if a thread failed
     * @throws TimeoutException if a thread did not finish in time
     */
    static void runTogether(final int threads, final Runnable task)
            throws InterruptedException, ExecutionException, TimeoutException {
        final CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            final List<Future<?>> done = new ArrayList<>();
            for (int thread = 0; thread < threads; thread++) {
                done.add(pool.submit(() -> {
                    start.await();
                    task.run();
                    return null;
                }));
            }
            start.countDown();
            for (final Future<?> result : done) {
                result.get(WAIT_SECONDS, TimeUnit.SECONDS);
            }
        }
    }
}
