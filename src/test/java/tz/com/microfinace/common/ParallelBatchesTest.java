package tz.com.microfinace.common;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ParallelBatchesTest {

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void everyItemIsWorkedOnceOnSeveralThreadsAsTheCaller() {
        List<Integer> items = IntStream.range(0, 1037).boxed().toList();
        List<Integer> seen = new CopyOnWriteArrayList<>();
        Set<String> threads = ConcurrentHashMap.newKeySet();
        Set<Object> callers = ConcurrentHashMap.newKeySet();
        SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken("ops", null));

        ParallelBatches.run(items, 50, 4, batch -> {
            seen.addAll(batch);
            threads.add(Thread.currentThread().getName());
            callers.add(SecurityContextHolder.getContext().getAuthentication().getPrincipal());
        });

        assertThat(seen).hasSize(1037).containsExactlyInAnyOrderElementsOf(items);
        assertThat(threads).allMatch("eod-batch"::equals);
        assertThat(callers).containsExactly("ops"); // the records written name the person who ran the day
    }

    @Test
    void oneThreadRunsTheBatchesInOrderOnTheCallersThread() {
        List<Integer> seen = new CopyOnWriteArrayList<>();
        ParallelBatches.run(IntStream.range(0, 120).boxed().toList(), 50, 1, seen::addAll);
        assertThat(seen).isEqualTo(IntStream.range(0, 120).boxed().toList());
    }

    @Test
    void aFailedBatchIsReportedAfterTheOthersFinish() {
        List<Integer> seen = new CopyOnWriteArrayList<>();
        assertThatThrownBy(() -> ParallelBatches.run(IntStream.range(0, 200).boxed().toList(), 50, 4, batch -> {
            if (batch.contains(60)) throw new IllegalStateException("bad batch");
            seen.addAll(batch);
        })).hasMessage("bad batch");
        assertThat(seen).hasSize(150);
    }
}
