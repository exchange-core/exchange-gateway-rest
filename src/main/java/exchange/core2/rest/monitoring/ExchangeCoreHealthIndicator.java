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

import exchange.core2.rest.GatewayState;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Reports the state of the core and of the gateway without sending a command to the core: a probe
 * that submits a command would put load on the matching engine for every health check.
 * <p>
 * The core counts as healthy while the commands the gateway submitted are answered. A command that
 * stays in flight longer than {@code exchange.health.command-timeout} means the core stopped
 * answering, and that is reported as DOWN.
 * <p>
 * Silence of the core is not a failure: a gateway without traffic receives no events for hours.
 */
@Component
public class ExchangeCoreHealthIndicator implements HealthIndicator {

    private final CoreActivity coreActivity;
    private final GatewayState gatewayState;
    private final Duration commandTimeout;

    public ExchangeCoreHealthIndicator(
            CoreActivity coreActivity,
            GatewayState gatewayState,
            @Value("${exchange.health.command-timeout:30s}") Duration commandTimeout) {
        this.coreActivity = coreActivity;
        this.gatewayState = gatewayState;
        this.commandTimeout = commandTimeout;
    }

    @Override
    public Health health() {
        final int commandsInFlight = coreActivity.commandsInFlight();
        final long oldestInFlightMillis = coreActivity.oldestInFlightMillis();
        final boolean stuck = commandsInFlight > 0 && oldestInFlightMillis > commandTimeout.toMillis();

        final Health.Builder builder = stuck
                ? Health.down()
                        .withDetail("reason", "the core has not answered a command for " + oldestInFlightMillis + " ms")
                : Health.up();

        return builder
                .withDetail("eventsProcessed", coreActivity.eventsProcessed())
                .withDetail("lastEventSequence", coreActivity.lastEventSequence())
                .withDetail("lastEventAgeMillis", coreActivity.lastEventAgeMillis())
                .withDetail("commandsInFlight", commandsInFlight)
                .withDetail("oldestInFlightMillis", oldestInFlightMillis)
                .withDetail("activeSymbols", gatewayState.getActiveSymbols(spec -> spec).size())
                .withDetail("activeAssets", gatewayState.getActiveAssets(spec -> spec).size())
                .build();
    }
}
