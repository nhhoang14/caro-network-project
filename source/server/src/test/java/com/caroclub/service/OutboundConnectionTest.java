package com.caroclub.service;

import static org.junit.jupiter.api.Assertions.*;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class OutboundConnectionTest {
    @Test void preservesOrderAndClosesOverflowWithoutWaitingForTheBlockedWriter() throws Exception {
        CountDownLatch started = new CountDownLatch(1), closed = new CountDownLatch(1), release = new CountDownLatch(1);
        var executor = Executors.newVirtualThreadPerTaskExecutor();
        try {
            var connection = new OutboundConnection(value -> {
                started.countDown();
                try { release.await(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            }, () -> { closed.countDown(); release.countDown(); });
            connection.enqueue(0);
            connection.dispatch(executor);
            assertTrue(started.await(2, TimeUnit.SECONDS));
            for (int i = 1; i <= 129; i++) connection.enqueue(i);
            connection.dispatch(executor);
            assertTrue(closed.await(2, TimeUnit.SECONDS));
        } finally {
            release.countDown();
            executor.shutdownNow();
        }
        List<Object> sent = new ArrayList<>();
        var ordered = new OutboundConnection(sent::add, () -> {});
        ordered.enqueue(1); ordered.enqueue(2); ordered.enqueue(3);
        ordered.dispatch(Runnable::run);
        assertEquals(List.of(1, 2, 3), sent);
    }
}
