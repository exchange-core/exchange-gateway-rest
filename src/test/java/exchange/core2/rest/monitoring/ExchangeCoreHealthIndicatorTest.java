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
import org.junit.jupiter.api.Test;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.Status;

import java.time.Duration;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.core.Is.is;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ExchangeCoreHealthIndicatorTest {

    private final CoreActivity coreActivity = new CoreActivity();
    private final GatewayState gatewayState = new GatewayState();

    private ExchangeCoreHealthIndicator indicator(Duration timeout) {
        return new ExchangeCoreHealthIndicator(coreActivity, gatewayState, timeout);
    }

    @Test
    void isUpWhenNoCommandIsWaiting() {
        final Health health = indicator(Duration.ofMillis(50)).health();

        assertThat(health.getStatus(), is(Status.UP));
        assertEquals(0, health.getDetails().get("commandsInFlight"));
        assertEquals(-1L, health.getDetails().get("lastEventAgeMillis"));
    }

    @Test
    void isDownWhenACommandWaitsLongerThanTheTimeout() throws Exception {
        coreActivity.commandStarted();

        Thread.sleep(80L);

        final Health health = indicator(Duration.ofMillis(50)).health();

        assertThat(health.getStatus(), is(Status.DOWN));
        assertEquals(1, health.getDetails().get("commandsInFlight"));
        assertTrue(health.getDetails().get("reason").toString().contains("has not answered"));
    }

    @Test
    void isUpAgainWhenTheCommandIsAnswered() throws Exception {
        coreActivity.commandStarted();
        Thread.sleep(80L);
        coreActivity.commandFinished();

        final Health health = indicator(Duration.ofMillis(50)).health();

        assertThat(health.getStatus(), is(Status.UP));
        assertEquals(0, health.getDetails().get("commandsInFlight"));
        assertEquals(0L, health.getDetails().get("oldestInFlightMillis"));
    }

    @Test
    void reportsTheEventsOfTheCore() {
        coreActivity.eventReceived(17L);

        final Health health = indicator(Duration.ofSeconds(30)).health();

        assertEquals(1L, health.getDetails().get("eventsProcessed"));
        assertEquals(17L, health.getDetails().get("lastEventSequence"));
        assertTrue((Long) health.getDetails().get("lastEventAgeMillis") >= 0L);
    }
}
