/*
 * Copyright 2019-2026 Maksim Zheravin
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package exchange.core2.rest.monitoring;

import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Remembers how the gateway talks to the core, so a health check can answer without sending a
 * command to the core.
 * <p>
 * A command counts as in flight from the moment the gateway submits it until the caller has the
 * answer. A core that stops answering therefore shows up as a command that stays in flight, which
 * is the one failure a probe can see without asking the core anything.
 * <p>
 * The oldest start time is a single value that is set by the first command and cleared when the
 * last one finishes. Under a race between those two the value can be a little younger than the
 * real oldest command, which only makes the check later, never earlier.
 */
@Component
public class CoreActivity {

    private final AtomicInteger commandsInFlight = new AtomicInteger();
    private final AtomicLong eventsProcessed = new AtomicLong();

    private volatile long oldestInFlightNanos;
    private volatile long lastEventNanos;
    private volatile long lastEventSequence = -1;

    public void commandStarted() {
        if (commandsInFlight.getAndIncrement() == 0) {
            oldestInFlightNanos = System.nanoTime();
        }
    }

    public void commandFinished() {
        if (commandsInFlight.decrementAndGet() == 0) {
            oldestInFlightNanos = 0L;
        }
    }

    public void eventReceived(long sequence) {
        eventsProcessed.incrementAndGet();
        lastEventSequence = sequence;
        lastEventNanos = System.nanoTime();
    }

    public int commandsInFlight() {
        return Math.max(commandsInFlight.get(), 0);
    }

    public long oldestInFlightMillis() {
        final long startedNanos = oldestInFlightNanos;
        return startedNanos == 0L ? 0L : (System.nanoTime() - startedNanos) / 1_000_000L;
    }

    public long eventsProcessed() {
        return eventsProcessed.get();
    }

    public long lastEventSequence() {
        return lastEventSequence;
    }

    /**
     * @return milliseconds since the last event the core sent, or -1 when it has sent none yet
     */
    public long lastEventAgeMillis() {
        final long eventNanos = lastEventNanos;
        return eventNanos == 0L ? -1L : (System.nanoTime() - eventNanos) / 1_000_000L;
    }
}
