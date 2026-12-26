package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Requests released at the same moment, for a race test: every call waits until all of them are
 * running, then all go at once.
 *
 * <p>A start line, not an order. A test that needs one request to reach a lock before another holds
 * the row on a connection of its own instead ({@link ApiTestBase#holdRow}).
 */
final class Concurrently {

    private Concurrently() {}

    /** Runs every call at once and returns their answers, in the order given. */
    @SafeVarargs
    static List<ApiResponse> together(Callable<ApiResponse>... calls) throws Exception {
        return together(List.of(calls));
    }

    /** Runs every call at once and returns their answers, in the order given. */
    static List<ApiResponse> together(List<Callable<ApiResponse>> calls) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(calls.size());
        try {
            CountDownLatch ready = new CountDownLatch(calls.size());
            CountDownLatch go = new CountDownLatch(1);
            List<Future<ApiResponse>> running = new ArrayList<>();
            for (Callable<ApiResponse> call : calls) {
                running.add(
                        pool.submit(
                                () -> {
                                    ready.countDown();
                                    go.await();
                                    return call.call();
                                }));
            }
            assertThat(ready.await(10, TimeUnit.SECONDS)).as("every call started").isTrue();
            go.countDown();
            List<ApiResponse> answers = new ArrayList<>();
            for (Future<ApiResponse> future : running) {
                answers.add(future.get(60, TimeUnit.SECONDS));
            }
            return answers;
        } finally {
            pool.shutdownNow();
        }
    }
}
