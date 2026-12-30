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

import exchange.core2.core.common.CoreWaitStrategy;
import exchange.core2.core.common.config.OrdersProcessingConfiguration.MarginTradingMode;
import exchange.core2.core.common.config.PipelineType;
import exchange.core2.core.utils.AffinityThreadFactory.ThreadAffinityMode;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties(prefix = "exchange.core")
public record ExchangeCoreProperties(
        PipelineType pipeline,
        @DefaultValue("1") int matchingEnginesNum,
        @DefaultValue("1") int riskEnginesNum,
        @DefaultValue("16384") int ringBufferSize,
        @DefaultValue("256") int msgsInGroupLimit,
        @DefaultValue("BLOCKING") CoreWaitStrategy waitStrategy,
        @DefaultValue("THREAD_AFFINITY_DISABLE") ThreadAffinityMode threadAffinityMode,
        @DefaultValue("false") boolean sendL2ForEveryCmd,
        @DefaultValue("8") int l2RefreshDepth,
        @DefaultValue("DISABLED") SelfTradeProtection selfTradeProtection,
        @DefaultValue("MARGIN_TRADING_ENABLED") MarginTradingMode marginTradingMode,
        @DefaultValue Journaling journaling) {

    public ExchangeCoreProperties {
        // Retain the core's existing exchange.pipeline system property fallback.
        if (pipeline == null) {
            pipeline = PipelineType.defaultFromSystemProperty();
        }
    }

    public enum SelfTradeProtection {
        DISABLED,
        CANCEL_NEWEST
    }

    public record Journaling(
            @DefaultValue("false") boolean enabled,
            @DefaultValue("./dumps") String baseFolder,
            @DefaultValue("EC0") String exchangeId,
            @DefaultValue("0") long snapshotId,
            @DefaultValue("0") long snapshotBaseSeq) {
    }
}
