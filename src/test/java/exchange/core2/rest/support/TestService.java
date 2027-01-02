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
package exchange.core2.rest.support;

import com.jayway.jsonpath.JsonPath;
import org.springframework.http.HttpStatus;
import exchange.core2.core.common.OrderAction;
import exchange.core2.core.common.OrderType;
import exchange.core2.rest.commands.RestApiMoveOrder;
import exchange.core2.rest.commands.RestApiPlaceOrder;
import exchange.core2.rest.commands.admin.RestApiAccountBalanceAdjustment;
import exchange.core2.rest.commands.admin.RestApiAddSymbol;
import exchange.core2.rest.commands.admin.RestApiAddUser;
import exchange.core2.rest.commands.admin.RestApiAdminAsset;
import exchange.core2.rest.events.RestGenericResponse;
import exchange.core2.rest.model.api.RestApiBar;
import exchange.core2.rest.model.api.RestApiExchangeInfo;
import exchange.core2.rest.model.api.RestApiOrderBook;
import exchange.core2.rest.model.api.RestApiTime;
import exchange.core2.rest.model.api.RestApiUserState;
import exchange.core2.rest.model.api.RestApiUserTradesHistory;
import exchange.core2.rest.model.api.TimeFrame;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.CoreMatchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Service
public class TestService extends TestSupport {

    private static final Logger log = LoggerFactory.getLogger(TestService.class);

    public static final String ADMIN_API_V1 = "/admin/v1";
    public static final String TRADE_API_V1 = "/api/v1";

    public static final String STOMP_TOPIC_TICKS_PREFIX = "/topic/ticks/";
    public static final String STOMP_TOPIC_ORDERS_PREFIX = "/topic/orders/";

    public TestService(WebApplicationContext webApplicationContext, ObjectMapper objectMapper) {
        super(webApplicationContext, objectMapper);
    }

    public void addAsset(RestApiAdminAsset newAsset) throws Exception {
        String url = ADMIN_API_V1 + "/assets";
        String rawRequest = json(newAsset);
        log.debug("request: \n{}", rawRequest);

        MvcResult result = mockMvc.perform(post(url).content(rawRequest).contentType(APPLICATION_JSON))
                .andExpect(status().isCreated())
                .andExpect(content().contentType(APPLICATION_JSON))
                .andExpect(jsonPath("$.data.assetCode", is(newAsset.assetCode())))
                .andExpect(jsonPath("$.data.assetId", is(newAsset.assetId())))
                .andExpect(jsonPath("$.data.scale", is(newAsset.scale())))
                .andExpect(jsonPath("$.gatewayResultCode", is(0)))
                .andExpect(jsonPath("$.coreResultCode", is(0)))
                .andReturn();

        log.debug("contentAsString={}", result.getResponse().getContentAsString());
    }

    public void addSymbol(RestApiAddSymbol newSymbol) throws Exception {
        String url = ADMIN_API_V1 + "/symbols";
        String rawRequest = json(newSymbol);
        log.debug("request: \n{}", rawRequest);

        MvcResult result = mockMvc.perform(post(url).content(rawRequest).contentType(APPLICATION_JSON))
                .andExpect(status().isCreated())
                .andExpect(content().contentType(APPLICATION_JSON))
                .andExpect(jsonPath("$.gatewayResultCode", is(0)))
                .andExpect(jsonPath("$.coreResultCode", is(100)))
                .andReturn();

        log.debug("contentAsString={}", result.getResponse().getContentAsString());
    }

    public void createUser(UUID uid) throws Exception {
        String url = ADMIN_API_V1 + "/users";
        RestApiAddUser request = new RestApiAddUser(uid);
        String rawRequest = json(request);
        log.debug("request: \n{}", rawRequest);

        MvcResult result = mockMvc.perform(post(url).content(rawRequest).contentType(APPLICATION_JSON))
                .andExpect(status().isCreated())
                .andExpect(content().contentType(APPLICATION_JSON))
                .andExpect(jsonPath("$.data", is(uid.toString())))
                .andExpect(jsonPath("$.gatewayResultCode", is(0)))
                .andExpect(jsonPath("$.coreResultCode", is(100)))
                .andReturn();

        log.debug("contentAsString={}", result.getResponse().getContentAsString());
    }

    public void addAssetRefused(RestApiAdminAsset newAsset, int gatewayCode) throws Exception {
        String url = ADMIN_API_V1 + "/assets";
        mockMvc.perform(post(url).content(json(newAsset)).contentType(APPLICATION_JSON))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.gatewayResultCode", is(gatewayCode)));
    }

    public void addSymbolRefused(RestApiAddSymbol newSymbol, int gatewayCode) throws Exception {
        String url = ADMIN_API_V1 + "/symbols";
        mockMvc.perform(post(url).content(json(newSymbol)).contentType(APPLICATION_JSON))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.gatewayResultCode", is(gatewayCode)));
    }

    public void adjustUserBalanceRefused(UUID uid, String currency, BigDecimal amount, long transactionId,
                                         int gatewayCode) throws Exception {
        String url = ADMIN_API_V1 + "/users/" + uid + "/accounts";
        RestApiAccountBalanceAdjustment request = new RestApiAccountBalanceAdjustment(transactionId, amount, currency);
        mockMvc.perform(post(url).content(json(request)).contentType(APPLICATION_JSON))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.gatewayResultCode", is(gatewayCode)));
    }

    public void createUserRefused(UUID uid, int coreCode) throws Exception {
        String url = ADMIN_API_V1 + "/users";
        mockMvc.perform(post(url).content(json(new RestApiAddUser(uid))).contentType(APPLICATION_JSON))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.gatewayResultCode", is(0)))
                .andExpect(jsonPath("$.coreResultCode", is(coreCode)));
    }

    public void adjustUserBalance(UUID uid, String currency, BigDecimal amount, long transactionId) throws Exception {
        String url = ADMIN_API_V1 + "/users/" + uid + "/accounts";
        RestApiAccountBalanceAdjustment request = new RestApiAccountBalanceAdjustment(transactionId, amount, currency);
        String rawRequest = json(request);
        log.debug("request: \n{}", rawRequest);

        MvcResult result = mockMvc.perform(post(url).content(rawRequest).contentType(APPLICATION_JSON))
                .andExpect(status().isCreated())
                .andExpect(content().contentType(APPLICATION_JSON))
                .andExpect(jsonPath("$.gatewayResultCode", is(0)))
                .andExpect(jsonPath("$.coreResultCode", is(100)))
                .andReturn();

        log.debug("contentAsString={}", result.getResponse().getContentAsString());
    }

    public UUID placeOrder(
            String symbol,
            UUID uid,
            BigDecimal price,
            long size,
            int userCookie,
            OrderAction action,
            OrderType type) throws Exception {

        return placeOrder(symbol, uid, new RestApiPlaceOrder(price, size, userCookie, action, type));
    }

    public UUID placeOrder(String symbol, UUID uid, RestApiPlaceOrder request) throws Exception {
        String url = TRADE_API_V1 + String.format("/users/%s/symbols/%s/orders", uid, symbol);
        String rawRequest = json(request);
        log.debug("request: \n{}", rawRequest);

        MvcResult result = mockMvc.perform(post(url).content(rawRequest).contentType(APPLICATION_JSON))
                .andExpect(status().isCreated())
                .andExpect(content().contentType(APPLICATION_JSON))
                .andExpect(jsonPath("$.gatewayResultCode", is(0)))
                .andExpect(jsonPath("$.coreResultCode", is(100)))
                .andReturn();

        String contentAsString = result.getResponse().getContentAsString();
        log.debug("contentAsString={}", contentAsString);

        String orderId = JsonPath.parse(contentAsString).read("$.data.orderId", String.class);
        return UUID.fromString(orderId);
    }

    public void placeOrderRefused(String symbol, UUID uid, RestApiPlaceOrder request, int gatewayCode, int coreCode)
            throws Exception {
        placeOrderRefused(symbol, uid, request, gatewayCode, coreCode, HttpStatus.BAD_REQUEST);
    }

    public void placeOrderRefused(String symbol, UUID uid, RestApiPlaceOrder request, int gatewayCode, int coreCode,
                                  HttpStatus expectedStatus)
            throws Exception {

        String url = TRADE_API_V1 + String.format("/users/%s/symbols/%s/orders", uid, symbol);
        mockMvc.perform(post(url).content(json(request)).contentType(APPLICATION_JSON))
                .andExpect(status().is(expectedStatus.value()))
                .andExpect(jsonPath("$.gatewayResultCode", is(gatewayCode)))
                .andExpect(jsonPath("$.coreResultCode", is(coreCode)));
    }

    public void moveOrder(UUID orderId, String symbol, UUID uid, BigDecimal price) throws Exception {
        String url = TRADE_API_V1 + String.format("/users/%s/symbols/%s/orders/%s", uid, symbol, orderId);
        RestApiMoveOrder request = new RestApiMoveOrder(price);
        String rawRequest = json(request);
        log.debug("request: \n{}", rawRequest);

        MvcResult result = mockMvc.perform(put(url).content(rawRequest).contentType(APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(content().contentType(APPLICATION_JSON))
                .andExpect(jsonPath("$.gatewayResultCode", is(0)))
                .andExpect(jsonPath("$.coreResultCode", is(100)))
                .andReturn();

        log.debug("contentAsString={}", result.getResponse().getContentAsString());
    }

    public void cancelOrder(UUID orderId, String symbol, UUID uid) throws Exception {
        String url = TRADE_API_V1 + String.format("/users/%s/symbols/%s/orders/%s", uid, symbol, orderId);

        MvcResult result = mockMvc.perform(delete(url))
                .andExpect(status().isOk())
                .andExpect(content().contentType(APPLICATION_JSON))
                .andExpect(jsonPath("$.gatewayResultCode", is(0)))
                .andExpect(jsonPath("$.coreResultCode", is(100)))
                .andReturn();

        log.debug("contentAsString={}", result.getResponse().getContentAsString());
    }

    public void cancelOrderRefused(UUID orderId, String symbol, UUID uid, int coreCode) throws Exception {
        String url = TRADE_API_V1 + String.format("/users/%s/symbols/%s/orders/%s", uid, symbol, orderId);
        mockMvc.perform(delete(url))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.coreResultCode", is(coreCode)));
    }

    public void moveOrderRefused(UUID orderId, String symbol, UUID uid, BigDecimal price, int coreCode)
            throws Exception {
        String url = TRADE_API_V1 + String.format("/users/%s/symbols/%s/orders/%s", uid, symbol, orderId);
        mockMvc.perform(put(url).content(json(new RestApiMoveOrder(price))).contentType(APPLICATION_JSON))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.coreResultCode", is(coreCode)));
    }

    public RestApiOrderBook getOrderBook(String symbol) throws Exception {
        String url = TRADE_API_V1 + String.format("/symbols/%s/orderbook", symbol);

        MvcResult result = mockMvc.perform(get(url).param("depth", "-1"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(APPLICATION_JSON))
                .andExpect(jsonPath("$.data.symbol", is(symbol)))
                .andExpect(jsonPath("$.gatewayResultCode", is(0)))
                .andExpect(jsonPath("$.coreResultCode", is(100)))
                .andReturn();

        String contentAsString = result.getResponse().getContentAsString();
        log.debug("contentAsString={}", contentAsString);
        TypeReference<RestGenericResponse<RestApiOrderBook>> typeReference = new TypeReference<>() {};
        RestGenericResponse<RestApiOrderBook> response = objectMapper.readValue(contentAsString, typeReference);
        return response.data();
    }

    public RestApiUserState getUserState(UUID uid) throws Exception {
        String url = TRADE_API_V1 + String.format("/users/%s/state", uid);

        MvcResult result = mockMvc.perform(get(url))
                .andExpect(status().isOk())
                .andExpect(content().contentType(APPLICATION_JSON))
                .andExpect(jsonPath("$.data.uid", is(uid.toString())))
                .andExpect(jsonPath("$.gatewayResultCode", is(0)))
                .andReturn();

        String contentAsString = result.getResponse().getContentAsString();
        TypeReference<RestGenericResponse<RestApiUserState>> typeReference = new TypeReference<>() {};
        RestGenericResponse<RestApiUserState> response = objectMapper.readValue(contentAsString, typeReference);
        return response.data();
    }

    public void getUserStateRefused(UUID uid, int gatewayCode) throws Exception {
        String url = TRADE_API_V1 + String.format("/users/%s/state", uid);
        mockMvc.perform(get(url))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.gatewayResultCode", is(gatewayCode)));
    }

    public void getOrderBookRefused(String symbol, int gatewayCode) throws Exception {
        String url = TRADE_API_V1 + String.format("/symbols/%s/orderbook", symbol);
        mockMvc.perform(get(url).param("depth", "-1"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.gatewayResultCode", is(gatewayCode)));
    }

    public void getBarsRefused(String symbolCode, int limit, int gatewayCode) throws Exception {
        String url = TRADE_API_V1 + String.format("/symbols/%s/bars/%s", symbolCode, TimeFrame.M1);
        mockMvc.perform(get(url).param("limit", String.valueOf(limit)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.gatewayResultCode", is(gatewayCode)));
    }

    public RestApiUserTradesHistory getUserTradesHistory(UUID uid) throws Exception {
        String url = TRADE_API_V1 + String.format("/users/%s/history", uid);

        MvcResult result = mockMvc.perform(get(url))
                .andExpect(status().isOk())
                .andExpect(content().contentType(APPLICATION_JSON))
                .andExpect(jsonPath("$.data.uid", is(uid.toString())))
                .andExpect(jsonPath("$.gatewayResultCode", is(0)))
                .andReturn();

        String contentAsString = result.getResponse().getContentAsString();
        TypeReference<RestGenericResponse<RestApiUserTradesHistory>> typeReference = new TypeReference<>() {};
        RestGenericResponse<RestApiUserTradesHistory> response = objectMapper.readValue(contentAsString, typeReference);
        return response.data();
    }

    public void getUserTradesHistoryRefused(UUID uid, int gatewayCode) throws Exception {
        String url = TRADE_API_V1 + String.format("/users/%s/history", uid);
        mockMvc.perform(get(url))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.gatewayResultCode", is(gatewayCode)));
    }

    public List<RestApiBar> getBars(String symbolCode, TimeFrame timeFrame) throws Exception {
        String url = TRADE_API_V1 + String.format("/symbols/%s/bars/%s", symbolCode, timeFrame);

        MvcResult result = mockMvc.perform(get(url))
                .andExpect(status().isOk())
                .andExpect(content().contentType(APPLICATION_JSON))
                .andExpect(jsonPath("$.gatewayResultCode", is(0)))
                .andReturn();

        String contentAsString = result.getResponse().getContentAsString();
        TypeReference<RestGenericResponse<List<RestApiBar>>> typeReference = new TypeReference<>() {};
        RestGenericResponse<List<RestApiBar>> response = objectMapper.readValue(contentAsString, typeReference);
        return response.data();
    }

    public void ping() throws Exception {
        mockMvc.perform(get(TRADE_API_V1 + "/ping"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(APPLICATION_JSON))
                .andExpect(jsonPath("$.gatewayResultCode", is(0)));
    }

    public RestApiTime getTime() throws Exception {
        MvcResult result = mockMvc.perform(get(TRADE_API_V1 + "/time"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(APPLICATION_JSON))
                .andExpect(jsonPath("$.gatewayResultCode", is(0)))
                .andReturn();

        TypeReference<RestGenericResponse<RestApiTime>> typeReference = new TypeReference<>() {};
        RestGenericResponse<RestApiTime> response = objectMapper.readValue(
                result.getResponse().getContentAsString(), typeReference);
        return response.data();
    }

    public RestApiExchangeInfo getExchangeInfo() throws Exception {
        String url = TRADE_API_V1 + "/info";

        MvcResult result = mockMvc.perform(get(url))
                .andExpect(status().isOk())
                .andExpect(content().contentType(APPLICATION_JSON))
                .andExpect(jsonPath("$.gatewayResultCode", is(0)))
                .andReturn();

        String contentAsString = result.getResponse().getContentAsString();
        TypeReference<RestGenericResponse<RestApiExchangeInfo>> typeReference = new TypeReference<>() {};
        RestGenericResponse<RestApiExchangeInfo> response = objectMapper.readValue(contentAsString, typeReference);
        return response.data();
    }
}
