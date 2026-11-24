package tz.com.microfinace.common;

import tz.com.microfinace.audit.services.AuditContext;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Consumer;

/**
 * Splits a list into batches and works through them on a few threads at a time (end-of-day steps over every loan or
 * account). Each batch runs in its own transaction in the work given, so batches must not depend on each other.
 * Returns when every batch is done; the first failure is rethrown after the others finish.
 */
public final class ParallelBatches {
    private ParallelBatches() {
    }

    public static <T> void run(List<T> items, int batchSize, int threads, Consumer<List<T>> work) {
        List<List<T>> batches = new ArrayList<>();
        for (int from = 0; from < items.size(); from += batchSize) batches.add(items.subList(from, Math.min(from + batchSize, items.size())));
        if (threads <= 1 || batches.size() <= 1) {
            batches.forEach(work);
            return;
        }
        ExecutorService pool = Executors.newFixedThreadPool(Math.min(threads, batches.size()), r -> {
            Thread t = new Thread(r, "eod-batch");
            t.setDaemon(true);
            return t;
        });
        try {
            List<Future<?>> done = new ArrayList<>();
            for (List<T> batch : batches) done.add(pool.submit(AuditContext.carry(() -> work.accept(batch))));
            RuntimeException first = null;
            for (Future<?> f : done) {
                try {
                    f.get();
                } catch (ExecutionException e) {
                    if (first == null) first = e.getCause() instanceof RuntimeException r ? r : new IllegalStateException(e.getCause());
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("Interrupted while waiting for the batches", e);
                }
            }
            if (first != null) throw first;
        } finally {
            pool.shutdown();
        }
    }
}
