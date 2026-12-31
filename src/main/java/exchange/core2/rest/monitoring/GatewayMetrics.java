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

import exchange.core2.core.common.cmd.CommandResultCode;
import exchange.core2.core.common.cmd.OrderCommandType;
import exchange.core2.rest.GatewayState;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Micrometer meters for the activity of the gateway.
 * <p>
 * The counters and the gauges are registered at startup, so a dashboard shows a zero before the
 * first order arrives instead of a gap.
 */
@Component
public class GatewayMetrics {

    public static final String ORDERS_PLACED = "exchange.gateway.orders.placed";
    public static final String ORDERS_MOVED = "exchange.gateway.orders.moved";
    public static final String ORDERS_CANCELLED = "exchange.gateway.orders.cancelled";
    public static final String TRADES_ROUTED = "exchange.gateway.trades.routed";
    public static final String CORE_LATENCY = "exchange.gateway.core.latency";
    public static final String SYMBOLS_ACTIVE = "exchange.gateway.symbols.active";
    public static final String ASSETS_ACTIVE = "exchange.gateway.assets.active";

    private static final String RESULT_TAG = "result";
    private static final String COMMAND_TAG = "command";

    private final MeterRegistry meterRegistry;
    private final Map<String, Counter> counters = new ConcurrentHashMap<>();
    private final Map<String, Timer> timers = new ConcurrentHashMap<>();

    public GatewayMetrics(MeterRegistry meterRegistry, GatewayState gatewayState) {
        this.meterRegistry = meterRegistry;

        ordersCounter(ORDERS_PLACED, CommandResultCode.SUCCESS);
        ordersCounter(ORDERS_MOVED, CommandResultCode.SUCCESS);
        ordersCounter(ORDERS_CANCELLED, CommandResultCode.SUCCESS);
        counter(TRADES_ROUTED);

        Gauge.builder(SYMBOLS_ACTIVE, gatewayState, state -> state.getActiveSymbols(spec -> spec).size())
                .description("Symbols that are registered and active")
                .register(meterRegistry);

        Gauge.builder(ASSETS_ACTIVE, gatewayState, state -> state.getActiveAssets(spec -> spec).size())
                .description("Assets that are registered and active")
                .register(meterRegistry);
    }

    /**
     * Counts a command the core answered, by the command type and the result code, so a refused
     * order is visible as such and not only as missing traffic.
     */
    public void commandResult(OrderCommandType type, CommandResultCode result) {
        if (type == null || result == null) {
            return;
        }

        final String name = switch (type) {
            case PLACE_ORDER -> ORDERS_PLACED;
            case MOVE_ORDER -> ORDERS_MOVED;
            case CANCEL_ORDER -> ORDERS_CANCELLED;
            default -> null;
        };

        if (name != null) {
            ordersCounter(name, result).increment();
        }
    }

    public void tradeRouted() {
        counter(TRADES_ROUTED).increment();
    }

    public Timer.Sample startCoreCall() {
        return Timer.start(meterRegistry);
    }

    /**
     * @param command short name of the command, for example "place"
     */
    public void finishCoreCall(Timer.Sample sample, String command) {
        final Timer timer = timers.computeIfAbsent(command, name -> Timer.builder(CORE_LATENCY)
                .description("Time from submitting a command to the gateway to the answer of the core")
                .tag(COMMAND_TAG, name)
                .register(meterRegistry));

        sample.stop(timer);
    }

    private Counter ordersCounter(String name, CommandResultCode result) {
        return counters.computeIfAbsent(name + '|' + result.name(),
                key -> meterRegistry.counter(name, RESULT_TAG, result.name()));
    }

    private Counter counter(String name) {
        return counters.computeIfAbsent(name, key -> meterRegistry.counter(name));
    }
}
