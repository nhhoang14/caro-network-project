package com.caroclub.service;

import java.util.ArrayDeque;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Bounded FIFO for one connection. Transport callbacks never run under the game-state lock. */
final class OutboundConnection {
    private static final int MAX_PENDING = 128;
    private final ArrayDeque<Supplier<byte[]>> pending = new ArrayDeque<>();
    private final Consumer<byte[]> send;
    private final Runnable close;
    private boolean draining, stopped, closeRequested, closeStarted;

    OutboundConnection(Consumer<byte[]> send, Runnable close) {
        this.send = send;
        this.close = close;
    }

    synchronized void enqueue(Supplier<byte[]> payload) {
        if (stopped) return;
        if (pending.size() >= MAX_PENDING) {
            stopped = true;
            closeRequested = true;
            pending.clear();
        } else {
            pending.addLast(payload);
        }
    }

    void dispatch(Executor executor) {
        boolean startDrain = false, startClose = false;
        synchronized (this) {
            if (closeRequested && !closeStarted) {
                closeStarted = true;
                startClose = true;
            }
            if (!stopped && !draining && !pending.isEmpty()) {
                draining = true;
                startDrain = true;
            }
        }
        if (startClose) executor.execute(this::closeTransport);
        if (startDrain) executor.execute(this::drain);
    }

    private void drain() {
        while (true) {
            Supplier<byte[]> next;
            synchronized (this) {
                next = stopped ? null : pending.pollFirst();
                if (next == null) {
                    draining = false;
                    return;
                }
            }
            try {
                send.accept(next.get());
            } catch (RuntimeException e) {
                boolean shouldClose;
                synchronized (this) {
                    stopped = true;
                    pending.clear();
                    draining = false;
                    shouldClose = !closeStarted;
                    closeStarted = true;
                }
                if (shouldClose) closeTransport();
                return;
            }
        }
    }

    synchronized void discard() {
        stopped = true;
        pending.clear();
    }

    private void closeTransport() {
        try { close.run(); } catch (RuntimeException ignored) { }
    }
}
