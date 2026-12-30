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
package exchange.core2.rest;

import exchange.core2.core.ExchangeCore;
import exchange.core2.core.common.CoreWaitStrategy;
import exchange.core2.core.common.api.ApiNop;
import exchange.core2.core.common.cmd.CommandResultCode;
import exchange.core2.core.common.config.ExchangeConfiguration;
import exchange.core2.core.common.config.OrdersProcessingConfiguration.MarginTradingMode;
import exchange.core2.core.common.config.OrdersProcessingConfiguration.SelfTradeProtectionMode;
import exchange.core2.core.common.config.PerformanceConfiguration;
import exchange.core2.core.common.config.PipelineType;
import exchange.core2.core.processors.journaling.DiskSerializationProcessor;
import exchange.core2.core.utils.AffinityThreadFactory;
import exchange.core2.core.utils.AffinityThreadFactory.ThreadAffinityMode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

class ExchangeCoreConfigurationTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(Config.class)
            .withBean(CommandEventsRouter.class, () -> mock(CommandEventsRouter.class));

    @Test
    void defaultConfigurationMatchesStandaloneStartup() {
        var properties = bind(Map.of());
        var config = new Config().exchangeConfiguration(properties);
        var performance = config.getPerformanceCfg();
        var defaults = PerformanceConfiguration.baseBuilder().build();

        assertEquals(defaults.getPipelineType(), performance.getPipelineType());
        assertEquals(defaults.getMatchingEnginesNum(), performance.getMatchingEnginesNum());
        assertEquals(defaults.getRiskEnginesNum(), performance.getRiskEnginesNum());
        assertEquals(defaults.getRingBufferSize(), performance.getRingBufferSize());
        assertEquals(defaults.getMsgsInGroupLimit(), performance.getMsgsInGroupLimit());
        assertEquals(defaults.getWaitStrategy(), performance.getWaitStrategy());
        assertEquals(defaults.isSendL2ForEveryCmd(), performance.isSendL2ForEveryCmd());
        assertEquals(defaults.getL2RefreshDepth(), performance.getL2RefreshDepth());
        assertEquals(ThreadAffinityMode.THREAD_AFFINITY_DISABLE, properties.threadAffinityMode());
        assertEquals(SelfTradeProtectionMode.IGNORE, config.getOrdersProcessingCfg().getSelfTradeProtectionMode());
        assertEquals(MarginTradingMode.MARGIN_TRADING_ENABLED, config.getOrdersProcessingCfg().getMarginTradingMode());
        assertEquals("EC0", config.getInitStateCfg().getExchangeId());
        assertFalse(config.getInitStateCfg().fromSnapshot());
        assertFalse(config.getSerializationCfg().isEnableJournaling());
    }

    @Test
    void bindsAndAppliesPerformanceAndOrderProperties() {
        var properties = bind(Map.ofEntries(
                Map.entry("exchange.core.pipeline", "REVELATOR"),
                Map.entry("exchange.core.matching-engines-num", "2"),
                Map.entry("exchange.core.risk-engines-num", "2"),
                Map.entry("exchange.core.ring-buffer-size", "4096"),
                Map.entry("exchange.core.msgs-in-group-limit", "128"),
                Map.entry("exchange.core.wait-strategy", "YIELDING"),
                Map.entry("exchange.core.thread-affinity-mode", "THREAD_AFFINITY_ENABLE_PER_PHYSICAL_CORE"),
                Map.entry("exchange.core.send-l2-for-every-cmd", "true"),
                Map.entry("exchange.core.l2-refresh-depth", "16"),
                Map.entry("exchange.core.self-trade-protection", "CANCEL_NEWEST"),
                Map.entry("exchange.core.margin-trading-mode", "MARGIN_TRADING_DISABLED")));

        var config = new Config().exchangeConfiguration(properties);
        var performance = config.getPerformanceCfg();
        assertEquals(PipelineType.REVELATOR, performance.getPipelineType());
        assertEquals(2, performance.getMatchingEnginesNum());
        assertEquals(2, performance.getRiskEnginesNum());
        assertEquals(4096, performance.getRingBufferSize());
        assertEquals(128, performance.getMsgsInGroupLimit());
        assertEquals(CoreWaitStrategy.YIELDING, performance.getWaitStrategy());
        assertInstanceOf(AffinityThreadFactory.class, performance.getThreadFactory());
        assertTrue(performance.isSendL2ForEveryCmd());
        assertEquals(16, performance.getL2RefreshDepth());
        assertEquals(SelfTradeProtectionMode.CANCEL_NEWEST, config.getOrdersProcessingCfg().getSelfTradeProtectionMode());
        assertEquals(MarginTradingMode.MARGIN_TRADING_DISABLED, config.getOrdersProcessingCfg().getMarginTradingMode());
    }

    @Test
    void configuresDiskJournalingAndSnapshotRecovery(@TempDir Path tempDir) {
        Path folder = tempDir.resolve("journal");
        var properties = bind(Map.of(
                "exchange.core.journaling.enabled", "true",
                "exchange.core.journaling.base-folder", folder.toString(),
                "exchange.core.journaling.exchange-id", "TEST",
                "exchange.core.journaling.snapshot-id", "42",
                "exchange.core.journaling.snapshot-base-seq", "100"));
        var config = new Config().exchangeConfiguration(properties);

        assertTrue(Files.isDirectory(folder));
        assertTrue(config.getSerializationCfg().isEnableJournaling());
        assertInstanceOf(DiskSerializationProcessor.class,
                config.getSerializationCfg().getSerializationProcessorFactory().apply(config));
        var initialState = config.getInitStateCfg();
        assertEquals("TEST", initialState.getExchangeId());
        assertEquals(42L, initialState.getSnapshotId());
        assertEquals(100L, initialState.getSnapshotBaseSeq());
        assertEquals(Long.MAX_VALUE, initialState.getJournalTimestampNs());
        assertTrue(initialState.isThrowIfSnapshotNotFound());
    }

    @Test
    void startsDisruptor() {
        assertStarts(PipelineType.DISRUPTOR, SelfTradeProtectionMode.IGNORE, "DISABLED");
    }

    @Test
    void startsRevelatorWithSelfTradeProtection() {
        assertStarts(PipelineType.REVELATOR, SelfTradeProtectionMode.CANCEL_NEWEST, "CANCEL_NEWEST");
    }

    private void assertStarts(PipelineType pipeline, SelfTradeProtectionMode mode, String stp) {
        contextRunner.withPropertyValues(
                "exchange.core.pipeline=" + pipeline.name(),
                "exchange.core.self-trade-protection=" + stp)
                .run(context -> {
                    assertNull(context.getStartupFailure());
                    var config = context.getBean(ExchangeConfiguration.class);
                    assertEquals(pipeline, config.getPerformanceCfg().getPipelineType());
                    assertEquals(mode, config.getOrdersProcessingCfg().getSelfTradeProtectionMode());
                    assertEquals(CommandResultCode.SUCCESS, context.getBean(ExchangeCore.class)
                            .getApi().submitCommandAsync(ApiNop.builder().build()).get(5, TimeUnit.SECONDS));
                });
    }

    private static ExchangeCoreProperties bind(Map<String, Object> values) {
        return new Binder(new MapConfigurationPropertySource(values))
                .bindOrCreate("exchange.core", Bindable.of(ExchangeCoreProperties.class));
    }
}
