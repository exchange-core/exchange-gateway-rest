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
> There is no authentication yet, including the Admin API, and the state is kept in memory only. Do not expose the gateway to an untrusted network.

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

## Contributing

See [CONTRIBUTING.md](CONTRIBUTING.md) and open issues labeled `help wanted` or `good first issue`.
