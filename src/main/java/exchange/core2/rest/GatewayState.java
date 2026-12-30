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

import exchange.core2.rest.model.api.TimeFrame;
import exchange.core2.rest.model.internal.ChartData;
import exchange.core2.rest.model.internal.GatewayAssetSpec;
import exchange.core2.rest.model.internal.GatewayBarStatic;
import exchange.core2.rest.model.internal.GatewaySymbolSpec;
import exchange.core2.rest.model.internal.GatewayUserProfile;
import exchange.core2.rest.model.internal.TickRecord;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

@Service
public class GatewayState {

    private final Map<String, GatewaySymbolSpec> symbolsByCode = new ConcurrentHashMap<>();
    private final Map<Integer, GatewaySymbolSpec> symbolsById = new ConcurrentHashMap<>();

    private final Map<String, GatewayAssetSpec> assetsByCode = new ConcurrentHashMap<>();
    private final Map<Integer, GatewayAssetSpec> assetsById = new ConcurrentHashMap<>();

    private final Map<UUID, GatewayUserProfile> userProfiles = new ConcurrentHashMap<>();

    private final Map<String, ChartData> charts = new ConcurrentHashMap<>();

    public GatewaySymbolSpec getSymbolSpec(String symbolCode) {
        return symbolsByCode.get(symbolCode);
    }

    public GatewaySymbolSpec getSymbolSpec(int symbolId) {
        return symbolsById.get(symbolId);
    }

    public boolean registerNewSymbol(GatewaySymbolSpec spec) {
        if (symbolsById.putIfAbsent(spec.symbolId(), spec) == null) {
            symbolsByCode.put(spec.symbolCode(), spec);
            charts.put(spec.symbolCode(), new ChartData());
            return true;
        }
        return false;
    }

    public <T> List<T> getActiveAssets(Function<GatewayAssetSpec, T> mapper) {
        return assetsById.values().stream()
                .filter(GatewayAssetSpec::active)
                .map(mapper)
                .toList();
    }

    public <T> List<T> getActiveSymbols(Function<GatewaySymbolSpec, T> mapper) {
        return symbolsById.values().stream()
                .filter(s -> s.status() == GatewaySymbolSpec.GatewaySymbolLifecycle.ACTIVE)
                .map(mapper)
                .toList();
    }

    public boolean registerNewAsset(GatewayAssetSpec spec) {
        if (assetsByCode.putIfAbsent(spec.assetCode(), spec) == null) {
            assetsById.put(spec.assetId(), spec);
            return true;
        }
        return false;
    }

    public GatewayAssetSpec getAssetSpec(String assetCode) {
        return assetsByCode.get(assetCode);
    }

    public GatewayAssetSpec getAssetSpec(int assetId) {
        return assetsById.get(assetId);
    }

    public GatewaySymbolSpec activateSymbol(final int symbolId) {
        final GatewaySymbolSpec newSpec = symbolsById.compute(symbolId, (k, v) ->
                (v != null && v.status() == GatewaySymbolSpec.GatewaySymbolLifecycle.NEW)
                        ? v.withStatus(GatewaySymbolSpec.GatewaySymbolLifecycle.ACTIVE)
                        : null);

        if (newSpec != null) {
            symbolsByCode.put(newSpec.symbolCode(), newSpec);
        }

        return newSpec;
    }

    public Optional<GatewayUserProfile> getUserProfile(UUID uid) {
        return Optional.ofNullable(userProfiles.get(uid));
    }

    public GatewayUserProfile getOrCreateUserProfile(UUID uid) {
        return userProfiles.computeIfAbsent(uid, k -> new GatewayUserProfile());
    }

    public void addTicks(String symbol, List<TickRecord> records) {
        charts.compute(symbol, (s, chart) -> chart == null ? new ChartData() : chart).addTicks(records);
    }

    public Optional<List<GatewayBarStatic>> getBars(String symbolCode, int barsNum, TimeFrame timeFrame) {
        return Optional.ofNullable(charts.get(symbolCode)).map(chartData -> chartData.getBarsData(barsNum, timeFrame));
    }
}
