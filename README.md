# exchange-gateway-rest

[![CI](https://github.com/exchange-core/exchange-gateway-rest/actions/workflows/verify.yml/badge.svg?branch=master)](https://github.com/exchange-core/exchange-gateway-rest/actions/workflows/verify.yml)
[![License](https://img.shields.io/badge/License-Apache%202-blue.svg)](LICENSE)

REST and WebSocket (STOMP) gateway for [exchange-core](https://github.com/exchange-core/exchange-core).

Built on **Java 25**, **Spring Boot 4.2**, and **`exchange-core` 0.6.0** (from Maven Central), with no external database required.

## Requirements

- JDK 25 or newer
- Maven 3.9+

## Quick start

Build and run unit and integration tests:

```sh
mvn verify
```

Start the gateway locally on port `8080`:

```sh
mvn spring-boot:run
```

To run the JAR from [Releases](https://github.com/exchange-core/exchange-gateway-rest/releases), pass the JVM flags required by `exchange-core` (see `exchange.jvm.args` in `pom.xml`):

```sh
java \
  --enable-native-access=ALL-UNNAMED \
  --add-exports=java.base/sun.nio.ch=ALL-UNNAMED \
  --add-exports=java.base/jdk.internal.ref=ALL-UNNAMED \
  --add-opens=java.base/java.lang=ALL-UNNAMED \
  --add-opens=java.base/java.lang.reflect=ALL-UNNAMED \
  --add-opens=java.base/java.nio=ALL-UNNAMED \
  --add-opens=java.base/java.io=ALL-UNNAMED \
  --add-opens=java.base/sun.nio.ch=ALL-UNNAMED \
  --add-opens=java.base/jdk.internal.ref=ALL-UNNAMED \
  -Dchronicle.analytics.disable=true \
  -jar exchange-gateway-rest-0.1.0.jar
```

> [!WARNING]
> Authentication is disabled by default, including for the Admin API and the Actuator endpoints, and gateway metadata is kept in memory only. Do not expose the gateway to an untrusted network without enabling [security](#security).

## Exchange core configuration

Set the following Spring Boot properties in `application.properties` or via command-line overrides.
For example, start with the Revelator pipeline and self-trade protection:

```sh
mvn spring-boot:run -Dspring-boot.run.arguments="--exchange.core.pipeline=REVELATOR --exchange.core.self-trade-protection=CANCEL_NEWEST"
```

All keys below have the prefix `exchange.core.`.

| Property | Default | Description |
| --- | --- | --- |
| `pipeline` | `DISRUPTOR` | `DISRUPTOR`, `DISRUPTOR_SINGLE` or `REVELATOR`; falls back to the existing `exchange.pipeline` JVM property. |
| `matching-engines-num` | `1` | Matching engine shards. |
| `risk-engines-num` | `1` | Risk engine shards. |
| `ring-buffer-size` | `16384` | Power-of-two command buffer size. |
| `msgs-in-group-limit` | `256` | Maximum commands per group; less than a quarter of the buffer. |
| `wait-strategy` | `BLOCKING` | `BLOCKING`, `YIELDING` or `BUSY_SPIN`. |
| `thread-affinity-mode` | `THREAD_AFFINITY_DISABLE` | Or `THREAD_AFFINITY_ENABLE_PER_LOGICAL_CORE` / `THREAD_AFFINITY_ENABLE_PER_PHYSICAL_CORE`. |
| `send-l2-for-every-cmd` | `false` | Publish L2 data for every successful command. |
| `l2-refresh-depth` | `8` | Depth of periodic L2 updates. |
| `self-trade-protection` | `DISABLED` | `DISABLED` permits self-matching; `CANCEL_NEWEST` cancels the incoming order. |
| `margin-trading-mode` | `MARGIN_TRADING_ENABLED` | Or `MARGIN_TRADING_DISABLED`. |
| `journaling.enabled` | `false` | Enable core disk journaling. |
| `journaling.base-folder` | `./dumps` | Directory for core snapshots and journals. Created on startup if needed. |
| `journaling.exchange-id` | `EC0` | File namespace (letters, digits, underscores and hyphens). |
| `journaling.snapshot-id` | `0` | Zero starts without a snapshot; nonzero loads that snapshot and replays its journal. |
| `journaling.snapshot-base-seq` | `0` | Journal sequence at the selected snapshot boundary. Set to the snapshot's recorded sequence when restoring. |

With journaling disabled, startup remains clean and in-memory. With journaling enabled, an empty
directory and snapshot ID zero start a new exchange; existing journals for the same exchange ID
and snapshot ID are replayed. Use a separate folder or exchange ID for a fresh instance, and
retain the same shard configuration when restoring snapshots.

**Recovery scope:** journaling persists the exchange core's state, not the gateway's own asset,
symbol, order-history or chart metadata. Enabling it does not provide complete REST gateway
recovery; do not treat it as a production durability guarantee.

## Security

Security is off by default. To turn it on, set the API keys and keep real keys out of the repository:

```properties
exchange.gateway.security.enabled=true

exchange.gateway.security.api-keys[0].key=<admin key>
exchange.gateway.security.api-keys[0].role=ADMIN

exchange.gateway.security.api-keys[1].key=<trader key>
exchange.gateway.security.api-keys[1].role=TRADER
exchange.gateway.security.api-keys[1].uid=<trader UUID>
```

All keys below have the prefix `exchange.gateway.security.`.

| Property | Default | Description |
| --- | --- | --- |
| `enabled` | `false` | Require authentication. |
| `api-keys[n].key` | | API key that the client sends as a token. |
| `api-keys[n].role` | | `ADMIN` or `TRADER`. |
| `api-keys[n].uid` | | User the key belongs to. Required for every role except `ADMIN`. |

Send the key as `Authorization: Bearer <token>`. For REST it is an HTTP header, for WebSocket it is a header of the STOMP `CONNECT` frame.

| Access | Endpoints and topics |
| --- | --- |
| Public | `/api/v1/ping`, `/api/v1/time`, `/api/v1/info`, `/api/v1/symbols/**`, `/actuator/health/**`, `/topic/ticks/**` |
| Any valid token | `/actuator/info`, `/actuator/metrics/**` |
| Same user or admin | `/api/v1/users/{uid}/**`, `/topic/orders/{uid}`, `/topic/accounts/{uid}` |
| Admin | `/admin/v1/**` |

To use JWT, OAuth2 or another key store, define a bean that implements `TokenResolver`. It replaces the default API key resolver.

## API overview

All user IDs (`uid`) and order IDs (`orderId`) are `UUID` strings. Order `size` is in lots, `price` is for one lot and must be a multiple of the symbol `stepSize`.

### Admin API (`/admin/v1`)

| Method | Path | Description |
| --- | --- | --- |
| `POST` | `/admin/v1/assets` | Register an asset (`assetCode`, `assetId`, `scale`) |
| `POST` | `/admin/v1/symbols` | Register and activate a trading symbol |
| `POST` | `/admin/v1/users` | Create a user (`uid`) |
| `POST` | `/admin/v1/users/{uid}/accounts` | Adjust a user's balance for a currency |

### Public & Market Data API (`/api/v1`)

| Method | Path | Description |
| --- | --- | --- |
| `GET` | `/api/v1/ping` | Liveness check |
| `GET` | `/api/v1/time` | Server time (`isoTime`, `epoch`) |
| `GET` | `/api/v1/info` | Active assets, symbols, and server time |
| `GET` | `/api/v1/symbols/{symbol}/orderbook?depth=-1` | L2 order book snapshot |
| `GET` | `/api/v1/symbols/{symbol}/bars/{timeFrame}` | OHLCV bars (`M1`, `M5`, `M15`, `H1`, `H4`, `D1`, `W1`) |

### Trading & Account API (`/api/v1`)

| Method | Path | Description |
| --- | --- | --- |
| `GET` | `/api/v1/users/{uid}/state` | User account balances and active orders |
| `GET` | `/api/v1/users/{uid}/history` | User completed/cancelled/rejected orders and deals |
| `POST` | `/api/v1/users/{uid}/symbols/{symbol}/orders` | Place a new order (`orderId` optional UUID) |
| `PUT` | `/api/v1/users/{uid}/symbols/{symbol}/orders/{orderId}` | Move an existing order to a new price |
| `DELETE` | `/api/v1/users/{uid}/symbols/{symbol}/orders/{orderId}` | Cancel an existing order |

### WebSocket / STOMP (`/ws`)

- STOMP endpoint (SockJS): `/ws`
- Trade ticks topic: `/topic/ticks/{symbol}`
- User order updates topic: `/topic/orders/{uid}`

## Monitoring

The gateway exposes Spring Boot Actuator endpoints. `health`, `info` and `metrics` are exposed, and nothing else.

| Endpoint | Description |
| --- | --- |
| `GET /actuator/health` | Overall status, with the state of the core in `components.exchangeCore` |
| `GET /actuator/health/liveness` | Liveness probe |
| `GET /actuator/health/readiness` | Readiness probe, which includes `exchangeCore` |
| `GET /actuator/info` | Application name, description and version |
| `GET /actuator/metrics` | Names of the meters below |
| `GET /actuator/metrics/{name}` | One meter, with its measurements and tags |

### Health

The core indicator is answered from what the gateway has seen, so a probe does not send a command to the matching engine:

```json
{
  "status": "UP",
  "components": {
    "exchangeCore": {
      "status": "UP",
      "details": {
        "eventsProcessed": 128,
        "lastEventSequence": 128,
        "lastEventAgeMillis": 41,
        "commandsInFlight": 0,
        "oldestInFlightMillis": 0,
        "activeSymbols": 2,
        "activeAssets": 3
      }
    }
  }
}
```

A core that stops answering leaves the submitted commands in flight, and the indicator turns `DOWN` when the oldest of them has waited longer than `exchange.health.command-timeout` (default `30s`). Silence of the core is not a failure: a gateway without traffic receives no events, and that stays `UP`.

The readiness group of the probes holds only `readinessState` by default, so `exchangeCore` is added to it in `application.properties`.

### Metrics

| Meter | Type | Tags | Description |
| --- | --- | --- | --- |
| `exchange.gateway.orders.placed` | counter | `result` | Orders the core answered, by result code |
| `exchange.gateway.orders.moved` | counter | `result` | Moves the core answered, by result code |
| `exchange.gateway.orders.cancelled` | counter | `result` | Cancellations the core answered, by result code |
| `exchange.gateway.trades.routed` | counter | | Trades routed to the two sides of the book |
| `exchange.gateway.core.latency` | timer | `command` (`place`, `move`, `cancel`) | Time from submitting a command to the answer of the core |
| `exchange.gateway.symbols.active` | gauge | | Symbols that are registered and active |
| `exchange.gateway.assets.active` | gauge | | Assets that are registered and active |

The counters and the gauges are registered at startup, so a dashboard shows a zero before the first order arrives.

## Contributing

See [CONTRIBUTING.md](CONTRIBUTING.md) and open issues labeled `help wanted` or `good first issue`.
