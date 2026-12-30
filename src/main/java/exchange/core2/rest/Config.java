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
import exchange.core2.core.common.config.ExchangeConfiguration;
import exchange.core2.core.common.config.InitialStateConfiguration;
import exchange.core2.core.common.config.LoggingConfiguration;
import exchange.core2.core.common.config.OrdersProcessingConfiguration;
import exchange.core2.core.common.config.OrdersProcessingConfiguration.SelfTradeProtectionMode;
import exchange.core2.core.common.config.PerformanceConfiguration;
import exchange.core2.core.common.config.ReportsQueriesConfiguration;
import exchange.core2.core.common.config.SerializationConfiguration;
import exchange.core2.core.processors.journaling.DiskSerializationProcessor;
import exchange.core2.core.processors.journaling.DiskSerializationProcessorConfiguration;
import exchange.core2.core.utils.AffinityThreadFactory;
import exchange.core2.core.utils.AffinityThreadFactory.ThreadAffinityMode;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

@Configuration
@EnableConfigurationProperties(ExchangeCoreProperties.class)
public class Config {

    @Bean
    public ExchangeConfiguration exchangeConfiguration(ExchangeCoreProperties properties) {
        var performance = PerformanceConfiguration.baseBuilder()
                .pipelineType(properties.pipeline())
                .matchingEnginesNum(properties.matchingEnginesNum())
                .riskEnginesNum(properties.riskEnginesNum())
                .ringBufferSize(properties.ringBufferSize())
                .msgsInGroupLimit(properties.msgsInGroupLimit())
                .waitStrategy(properties.waitStrategy())
                .sendL2ForEveryCmd(properties.sendL2ForEveryCmd())
                .l2RefreshDepth(properties.l2RefreshDepth());

        if (properties.threadAffinityMode() != ThreadAffinityMode.THREAD_AFFINITY_DISABLE) {
            performance.threadFactory(new AffinityThreadFactory(properties.threadAffinityMode()));
        }

        var ordersProcessing = OrdersProcessingConfiguration.builder()
                .riskProcessingMode(OrdersProcessingConfiguration.DEFAULT.getRiskProcessingMode())
                .marginTradingMode(properties.marginTradingMode())
                .selfTradeProtectionMode(switch (properties.selfTradeProtection()) {
                    case DISABLED -> SelfTradeProtectionMode.IGNORE;
                    case CANCEL_NEWEST -> SelfTradeProtectionMode.CANCEL_NEWEST;
                })
                .build();

        var journaling = properties.journaling();
        var initialState = InitialStateConfiguration.CLEAN_TEST;
        var serialization = SerializationConfiguration.DEFAULT;

        if (journaling.enabled()) {
            if (journaling.exchangeId().isBlank() || !journaling.exchangeId().matches("[A-Za-z0-9_-]+")) {
                throw new IllegalArgumentException("exchange.core.journaling.exchange-id must contain only letters, digits, underscores or hyphens");
            }
            if (journaling.snapshotId() < 0 || journaling.snapshotBaseSeq() < 0
                    || (journaling.snapshotId() == 0 && journaling.snapshotBaseSeq() != 0)) {
                throw new IllegalArgumentException("Invalid exchange.core.journaling snapshot ID or base sequence");
            }
            Path folder = Path.of(journaling.baseFolder());
            try {
                Files.createDirectories(folder);
            } catch (IOException e) {
                throw new UncheckedIOException("Cannot create exchange journal folder " + folder, e);
            }

            // Snapshot ID zero starts without a snapshot, replaying any existing journal.
            // An empty directory therefore starts a clean exchange.
            initialState = InitialStateConfiguration.lastKnownStateFromJournal(
                    journaling.exchangeId(), journaling.snapshotId(), journaling.snapshotBaseSeq());

            var defaults = DiskSerializationProcessorConfiguration.createDefaultConfig();
            var diskConfig = new DiskSerializationProcessorConfiguration(
                    folder.toString(),
                    defaults.getSnapshotLz4CompressorFactory(),
                    defaults.getJournalFileMaxSize(),
                    defaults.getJournalBufferSize(),
                    defaults.getJournalBatchCompressThreshold(),
                    defaults.getJournalLz4CompressorFactory());
            serialization = SerializationConfiguration.builder()
                    .enableJournaling(true)
                    .serializationProcessorFactory(cfg -> new DiskSerializationProcessor(cfg, diskConfig))
                    .build();
        }

        return ExchangeConfiguration.defaultBuilder()
                .initStateCfg(initialState)
                .performanceCfg(performance.build())
                .reportsQueriesCfg(ReportsQueriesConfiguration.createStandardConfig())
                .ordersProcessingCfg(ordersProcessing)
                .loggingCfg(LoggingConfiguration.DEFAULT)
                .serializationCfg(serialization)
                .build();
    }

    @Bean(destroyMethod = "shutdown")
    public ExchangeCore exchangeCore(CommandEventsRouter eventsRouter, ExchangeConfiguration exchangeConfiguration) {
        ExchangeCore core = ExchangeCore.builder()
                .resultsConsumer(eventsRouter)
                .exchangeConfiguration(exchangeConfiguration)
                .build();

        core.startup();
        return core;
    }
}
