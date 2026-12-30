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
package exchange.core2.rest.model.internal;

import exchange.core2.core.common.OrderAction;
import exchange.core2.rest.model.api.TimeFrame;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChartDataTest {

    // 2023-11-14T22:13:20Z in epoch nanoseconds
    private static final long BASE_NS = 1_700_000_000_000_000_000L;

    private static TickRecord tick(String price, long size, long timestampNs) {
        return new TickRecord(new BigDecimal(price), size, timestampNs, OrderAction.BID);
    }

    @Test
    void shouldDrainQueuedTicksOnceSoRepeatedReadsAreIdempotent() {
        ChartData chart = new ChartData();
        chart.addTicks(List.of(tick("10", 2, BASE_NS), tick("12", 3, BASE_NS + 1_000_000_000L)));

        List<GatewayBarStatic> first = chart.getBarsData(10, TimeFrame.M1);
        assertEquals(1, first.size());
        assertEquals(5L, first.get(0).volume());

        List<GatewayBarStatic> second = chart.getBarsData(10, TimeFrame.M1);
        assertEquals(1, second.size());
        assertEquals(5L, second.get(0).volume());

        List<GatewayBarStatic> third = chart.getBarsData(10, TimeFrame.M1);
        assertEquals(5L, third.get(0).volume());
    }

    @Test
    void shouldMaintainSeparateBarsForEachTimeFrame() {
        ChartData chart = new ChartData();
        chart.addTicks(List.of(
                tick("10", 2, BASE_NS),
                tick("12", 3, BASE_NS + 65_000_000_000L),
                tick("11", 5, BASE_NS + 130_000_000_000L)));

        List<GatewayBarStatic> m1 = chart.getBarsData(10, TimeFrame.M1);
        assertEquals(3, m1.size());
        assertEquals(2L, m1.get(0).volume());
        assertEquals(3L, m1.get(1).volume());
        assertEquals(5L, m1.get(2).volume());

        List<GatewayBarStatic> m5 = chart.getBarsData(10, TimeFrame.M5);
        assertEquals(2, m5.size());
        assertEquals(5L, m5.get(0).volume());
        assertEquals(1_699_999_800_000L, m5.get(0).timestamp());
        assertEquals(5L, m5.get(1).volume());
        assertEquals(1_700_000_100_000L, m5.get(1).timestamp());

        List<GatewayBarStatic> h1 = chart.getBarsData(10, TimeFrame.H1);
        assertEquals(1, h1.size());
        assertEquals(10L, h1.get(0).volume());

        List<GatewayBarStatic> d1 = chart.getBarsData(10, TimeFrame.D1);
        assertEquals(1, d1.size());
        assertEquals(10L, d1.get(0).volume());
        assertEquals(1_699_920_000_000L, d1.get(0).timestamp());
    }

    @Test
    void shouldCapBarsAcrossTimeFrames() {
        ChartData chart = new ChartData();
        List<TickRecord> ticks = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            ticks.add(tick("10", 1, BASE_NS + i * 60_000_000_000L));
        }
        chart.addTicks(ticks);

        assertEquals(5, chart.getBarsData(10, TimeFrame.M1).size());
        assertEquals(3, chart.getBarsData(3, TimeFrame.M1).size());
        assertEquals(1, chart.getBarsData(1, TimeFrame.M1).size());
        assertTrue(chart.getBarsData(0, TimeFrame.M1).isEmpty());
    }

    @Test
    void shouldBeSafeForConcurrentProducersAndReaders() throws Exception {
        ChartData chart = new ChartData();
        int producers = 4;
        int ticksPerProducer = 250;
        int readers = 3;

        ExecutorService pool = Executors.newFixedThreadPool(producers + readers);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();

        for (int p = 0; p < producers; p++) {
            final int producer = p;
            futures.add(pool.submit(() -> {
                start.await();
                for (int i = 0; i < ticksPerProducer; i++) {
                    long ts = BASE_NS + (producer * ticksPerProducer + i) * 1_000_000_000L;
                    chart.addTicks(List.of(tick("10", 1, ts)));
                }
                return null;
            }));
        }
        for (int r = 0; r < readers; r++) {
            futures.add(pool.submit(() -> {
                start.await();
                for (int i = 0; i < 500; i++) {
                    chart.getBarsData(100, TimeFrame.M1);
                    chart.getBarsData(100, TimeFrame.M5);
                    chart.getBarsData(100, TimeFrame.W1);
                }
                return null;
            }));
        }

        start.countDown();
        for (Future<?> future : futures) {
            future.get(30, TimeUnit.SECONDS);
        }
        pool.shutdown();
        assertTrue(pool.awaitTermination(10, TimeUnit.SECONDS));

        long totalVolume = chart.getBarsData(1000, TimeFrame.M1).stream().mapToLong(GatewayBarStatic::volume).sum();
        assertEquals((long) producers * ticksPerProducer, totalVolume);
        long weeklyVolume = chart.getBarsData(1000, TimeFrame.W1).stream().mapToLong(GatewayBarStatic::volume).sum();
        assertEquals((long) producers * ticksPerProducer, weeklyVolume);
    }
}
