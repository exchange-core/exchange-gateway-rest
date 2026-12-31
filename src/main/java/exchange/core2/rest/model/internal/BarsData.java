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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;

/**
 * Aggregates ticks into OHLCV bars for a single {@link TimeFrame}.
 * <p>
 * Tick timestamps are epoch nanoseconds, the unit of {@code TickRecord.timestamp} and
 * {@code OrderCommand.timestamp}. Bar timestamps are epoch milliseconds (UTC) and mark the start
 * of the bar bucket. Buckets are aligned to the epoch for intraday time frames, to UTC midnight
 * for {@link TimeFrame#D1} and to Monday 00:00 UTC for {@link TimeFrame#W1}.
 * <p>
 * Not thread safe: callers must synchronize.
 */
public class BarsData {

    private static final Logger log = LoggerFactory.getLogger(BarsData.class);

    private static final long NANOS_PER_MILLI = 1_000_000L;
    private static final long MILLIS_PER_DAY = 86_400_000L;

    private final TimeFrame timeFrame;
    private final List<GatewayBarStatic> bars = new ArrayList<>();

    private long volume = 0;

    private BigDecimal open;
    private BigDecimal high;
    private BigDecimal low;
    private BigDecimal close;

    private long startTimestamp;
    private long endTimestamp;

    public BarsData(TimeFrame timeFrame) {
        this.timeFrame = timeFrame;
    }

    public void addTick(BigDecimal price, long size, long timestampNs) {
        final long timestampMs = Math.floorDiv(timestampNs, NANOS_PER_MILLI);
        log.debug("{} < {}", timestampMs, endTimestamp);
        if (volume > 0 && timestampMs < endTimestamp) {
            if (price.compareTo(high) > 0) {
                high = price;
            }
            if (price.compareTo(low) < 0) {
                low = price;
            }
            close = price;
            volume += size;
        } else {
            if (volume > 0) {
                bars.add(new GatewayBarStatic(open, high, low, close, volume, startTimestamp));
            }

            startTimestamp = bucketStart(timestampMs);
            endTimestamp = startTimestamp + timeFrame.getDuration().toMillis();

            open = price;
            high = price;
            low = price;
            close = price;
            volume = size;
        }
    }

    private long bucketStart(long timestampMs) {
        final ChronoUnit unit = (ChronoUnit) timeFrame.getTruncateUnit();
        if (unit == ChronoUnit.WEEKS) {
            return LocalDate.ofEpochDay(Math.floorDiv(timestampMs, MILLIS_PER_DAY))
                    .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                    .atStartOfDay(ZoneOffset.UTC)
                    .toInstant()
                    .toEpochMilli();
        }
        if (unit == ChronoUnit.DAYS) {
            return Math.floorDiv(timestampMs, MILLIS_PER_DAY) * MILLIS_PER_DAY;
        }
        final long dur = timeFrame.getDuration().toMillis();
        return Math.floorDiv(timestampMs, dur) * dur;
    }

    /**
     * Returns at most {@code numBars} bars, oldest first, including the current open bar.
     */
    public List<GatewayBarStatic> getRecentBars(int numBars) {
        if (numBars <= 0) {
            return List.of();
        }
        final boolean hasOpenBar = volume > 0;
        final int closedToTake = hasOpenBar ? numBars - 1 : numBars;
        final int size = bars.size();
        final int startFrom = Math.max(0, size - closedToTake);
        final List<GatewayBarStatic> result = new ArrayList<>(Math.min(size, closedToTake) + (hasOpenBar ? 1 : 0));
        for (int i = startFrom; i < size; i++) {
            result.add(bars.get(i));
        }
        if (hasOpenBar) {
            result.add(new GatewayBarStatic(open, high, low, close, volume, startTimestamp));
        }
        return result;
    }
}
