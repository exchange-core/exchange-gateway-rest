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

import exchange.core2.rest.model.api.TimeFrame;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BarsDataTest {

    // 2023-11-14T22:13:20Z in epoch milliseconds and nanoseconds
    private static final long BASE_MS = 1_700_000_000_000L;
    private static final long BASE_NS = BASE_MS * 1_000_000L;

    private static BigDecimal price(String value) {
        return new BigDecimal(value);
    }

    @Test
    void shouldAggregateTicksAndConvertNanosecondsToMilliseconds() {
        BarsData bars = new BarsData(TimeFrame.M1);
        bars.addTick(price("10"), 2, BASE_NS);
        bars.addTick(price("12"), 3, BASE_NS + 5_000_000_000L);
        bars.addTick(price("11"), 1, BASE_NS + 15_000_000_000L);
        bars.addTick(price("9"), 4, BASE_NS + 65_000_000_000L);

        List<GatewayBarStatic> result = bars.getRecentBars(10);
        assertEquals(2, result.size());

        GatewayBarStatic first = result.get(0);
        assertEquals(1_699_999_980_000L, first.timestamp()); // 22:13:00Z, epoch milliseconds
        assertEquals(price("10"), first.open());
        assertEquals(price("12"), first.high());
        assertEquals(price("10"), first.low());
        assertEquals(price("11"), first.close());
        assertEquals(6L, first.volume());

        GatewayBarStatic second = result.get(1);
        assertEquals(1_700_000_040_000L, second.timestamp()); // 22:14:00Z
        assertEquals(price("9"), second.open());
        assertEquals(4L, second.volume());
    }

    @Test
    void shouldBucketTicksForEveryTimeFrame() {
        long ts = BASE_NS; // 2023-11-14T22:13:20Z, a Tuesday

        assertEquals(1_699_999_980_000L, onlyBarStart(TimeFrame.M1, ts));   // 22:13:00Z
        assertEquals(1_699_999_800_000L, onlyBarStart(TimeFrame.M5, ts));   // 22:10:00Z
        assertEquals(1_699_999_200_000L, onlyBarStart(TimeFrame.M15, ts));  // 22:00:00Z
        assertEquals(1_699_999_200_000L, onlyBarStart(TimeFrame.H1, ts));   // 22:00:00Z
        assertEquals(1_699_992_000_000L, onlyBarStart(TimeFrame.H4, ts));   // 20:00:00Z
        assertEquals(1_699_920_000_000L, onlyBarStart(TimeFrame.D1, ts));   // 2023-11-14T00:00:00Z
        assertEquals(1_699_833_600_000L, onlyBarStart(TimeFrame.W1, ts));   // Monday 2023-11-13T00:00:00Z

        BarsData weekly = new BarsData(TimeFrame.W1);
        weekly.addTick(price("10"), 1, ts);
        weekly.addTick(price("11"), 1, ts + 5L * 86_400_000_000_000L); // Sunday
        weekly.addTick(price("12"), 1, ts + 6L * 86_400_000_000_000L); // Monday next week
        assertEquals(2, weekly.getRecentBars(10).size());
    }

    private static long onlyBarStart(TimeFrame timeFrame, long timestampNs) {
        BarsData bars = new BarsData(timeFrame);
        bars.addTick(price("1"), 1, timestampNs);
        List<GatewayBarStatic> result = bars.getRecentBars(1);
        assertEquals(1, result.size());
        return result.get(0).timestamp();
    }

    @Test
    void shouldReturnAtMostRequestedBarsIncludingOpenBar() {
        BarsData bars = new BarsData(TimeFrame.M1);
        bars.addTick(price("10"), 1, BASE_NS);
        bars.addTick(price("11"), 1, BASE_NS + 60_000_000_000L);
        bars.addTick(price("12"), 1, BASE_NS + 120_000_000_000L);

        List<GatewayBarStatic> two = bars.getRecentBars(2);
        assertEquals(2, two.size());
        assertEquals(price("11"), two.get(0).open());
        assertEquals(price("12"), two.get(1).open());

        List<GatewayBarStatic> one = bars.getRecentBars(1);
        assertEquals(1, one.size());
        assertEquals(price("12"), one.get(0).open());

        List<GatewayBarStatic> many = bars.getRecentBars(100);
        assertEquals(3, many.size());

        assertTrue(bars.getRecentBars(0).isEmpty());
        assertTrue(bars.getRecentBars(-5).isEmpty());
    }

    @Test
    void shouldReturnNoBarsBeforeAnyTick() {
        assertTrue(new BarsData(TimeFrame.M1).getRecentBars(10).isEmpty());
    }
}
