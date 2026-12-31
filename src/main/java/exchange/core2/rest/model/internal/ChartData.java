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

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.LinkedBlockingQueue;

public class ChartData {

    private static final Logger log = LoggerFactory.getLogger(ChartData.class);

    private final Map<TimeFrame, BarsData> barsByTimeFrame = new EnumMap<>(TimeFrame.class);

    private final LinkedBlockingQueue<TickRecord> ticksQueue = new LinkedBlockingQueue<>();

    private final Object lock = new Object();

    public ChartData() {
        for (TimeFrame timeFrame : TimeFrame.values()) {
            barsByTimeFrame.put(timeFrame, new BarsData(timeFrame));
        }
    }

    public void addTicks(List<TickRecord> ticksToAdd) {
        ticksQueue.addAll(ticksToAdd);
    }

    public List<GatewayBarStatic> getBarsData(int barsNum, TimeFrame timeFrame) {
        synchronized (lock) {
            flushQueuedTicks();
            final BarsData bars = barsByTimeFrame.get(timeFrame);
            return bars == null ? List.of() : bars.getRecentBars(barsNum);
        }
    }

    private void flushQueuedTicks() {
        final List<TickRecord> batch = new ArrayList<>();
        if (ticksQueue.drainTo(batch) == 0) {
            return;
        }
        log.debug("Flushing {} ticks...", batch.size());
        for (TickRecord tick : batch) {
            log.debug("Tick: {}", tick);
            for (BarsData bars : barsByTimeFrame.values()) {
                bars.addTick(tick.price(), tick.size(), tick.timestamp());
            }
        }
    }
}
