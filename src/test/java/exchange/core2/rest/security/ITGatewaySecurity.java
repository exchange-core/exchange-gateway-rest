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
package exchange.core2.rest.security;

import exchange.core2.rest.WebSocketConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.messaging.converter.JacksonJsonMessageConverter;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;
import org.springframework.web.socket.sockjs.client.SockJsClient;
import org.springframework.web.socket.sockjs.client.WebSocketTransport;

import java.lang.reflect.Type;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "exchange.gateway.security.enabled=true",
        "exchange.gateway.security.api-keys[0].key=" + ITGatewaySecurity.ADMIN_KEY,
        "exchange.gateway.security.api-keys[0].role=ADMIN",
        "exchange.gateway.security.api-keys[1].key=" + ITGatewaySecurity.TRADER_KEY,
        "exchange.gateway.security.api-keys[1].role=TRADER",
        "exchange.gateway.security.api-keys[1].uid=" + ITGatewaySecurity.TRADER_UID
})
@DirtiesContext
class ITGatewaySecurity {

    static final String ADMIN_KEY = "admin-key";
    static final String TRADER_KEY = "trader-key";
    static final String WRONG_KEY = "wrong-key";

    static final String TRADER_UID = "11111111-1111-1111-1111-111111111111";
    static final String OTHER_UID = "22222222-2222-2222-2222-222222222222";

    @LocalServerPort
    private int port;

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private SimpMessagingTemplate messagingTemplate;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() throws Exception {
        // without springSecurity() MockMvc would skip the security filters
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();

        // the context is shared, so the user can already exist: the result is not checked
        mockMvc.perform(withToken(createUser(TRADER_UID), ADMIN_KEY));
    }

    // ---------- HTTP: public ----------

    @ParameterizedTest
    @ValueSource(strings = {"/api/v1/ping", "/api/v1/time", "/api/v1/info",
            "/actuator/health", "/actuator/health/liveness", "/actuator/health/readiness"})
    void publicEndpointsNeedNoToken(String url) throws Exception {
        mockMvc.perform(get(url)).andExpect(status().isOk());
    }

    @ParameterizedTest
    @ValueSource(strings = {"/actuator/metrics", "/actuator/info"})
    void otherActuatorEndpointsNeedToken(String url) throws Exception {
        mockMvc.perform(get(url)).andExpect(status().isUnauthorized());
        mockMvc.perform(withToken(get(url), TRADER_KEY)).andExpect(status().isOk());
    }

    @Test
    void wrongTokenIsUnauthorized() throws Exception {
        mockMvc.perform(withToken(get(stateUrl(TRADER_UID)), WRONG_KEY)).andExpect(status().isUnauthorized());
    }

    // ---------- HTTP: admin ----------

    @Test
    void adminEndpointWithoutTokenIsUnauthorized() throws Exception {
        mockMvc.perform(createUser(randomUid())).andExpect(status().isUnauthorized());
    }

    @Test
    void adminEndpointIsForbiddenForTrader() throws Exception {
        mockMvc.perform(withToken(createUser(randomUid()), TRADER_KEY)).andExpect(status().isForbidden());
    }

    @Test
    void adminEndpointIsAllowedForAdmin() throws Exception {
        mockMvc.perform(withToken(createUser(randomUid()), ADMIN_KEY)).andExpect(status().isCreated());
    }

    // ---------- HTTP: user ----------

    @Test
    void userEndpointWithoutTokenIsUnauthorized() throws Exception {
        mockMvc.perform(get(stateUrl(TRADER_UID))).andExpect(status().isUnauthorized());
    }

    @Test
    void userEndpointIsAllowedForSameUser() throws Exception {
        mockMvc.perform(withToken(get(stateUrl(TRADER_UID)), TRADER_KEY)).andExpect(status().isOk());
    }

    @Test
    void userEndpointIsForbiddenForOtherUser() throws Exception {
        mockMvc.perform(withToken(get(stateUrl(OTHER_UID)), TRADER_KEY)).andExpect(status().isForbidden());
    }

    @Test
    void userEndpointIsAllowedForAdmin() throws Exception {
        mockMvc.perform(withToken(get(stateUrl(TRADER_UID)), ADMIN_KEY)).andExpect(status().isOk());
    }

    // ---------- WebSocket ----------

    @Test
    void ticksArePublic() throws Exception {
        assertTrue(canSubscribe(null, "/topic/ticks/XBTC_USDT"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/topic/orders/", "/topic/accounts/"})
    void userTopicsAreAllowedForSameUserAndAdmin(String topic) throws Exception {
        assertTrue(canSubscribe(TRADER_KEY, topic + TRADER_UID));
        assertTrue(canSubscribe(ADMIN_KEY, topic + TRADER_UID));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/topic/orders/", "/topic/accounts/"})
    void userTopicsAreRefusedForOtherUserAndAnonymous(String topic) throws Exception {
        assertFalse(canSubscribe(TRADER_KEY, topic + OTHER_UID));
        assertFalse(canSubscribe(null, topic + TRADER_UID));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/topic/orders/*", "/topic/**"})
    void wildcardSubscriptionIsRefusedForTrader(String destination) throws Exception {
        assertFalse(canSubscribe(TRADER_KEY, destination));
    }

    @Test
    void connectWithWrongTokenIsRefused() throws Exception {
        assertFalse(canSubscribe(WRONG_KEY, "/topic/ticks/XBTC_USDT"));
    }

    @Test
    void clientCannotSendToTopic() throws Exception {
        String topic = "/topic/ticks/XBTC_USDT";
        // true would mean that the client received its own fake message
        assertFalse(runStomp(TRADER_KEY, topic, session -> session.send(topic, Map.of("fake", "tick")), () -> { }));
    }

    // ---------- helpers ----------

    private static String randomUid() {
        return UUID.randomUUID().toString();
    }

    private static String stateUrl(String uid) {
        return "/api/v1/users/" + uid + "/state";
    }

    private static MockHttpServletRequestBuilder createUser(String uid) {
        return post("/admin/v1/users")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"uid\": \"" + uid + "\"}");
    }

    private static MockHttpServletRequestBuilder withToken(MockHttpServletRequestBuilder request, String token) {
        return request.header("Authorization", "Bearer " + token);
    }

    private boolean canSubscribe(String token, String destination) throws Exception {
        return runStomp(token, destination, session -> { },
                () -> messagingTemplate.convertAndSend(destination, (Object) Map.of("test", "message")));
    }

    /**
     * Subscribes to the destination and waits for the first event.
     *
     * @return true if a message arrived, false if the server refused the client
     */
    private boolean runStomp(
            String token,
            String destination,
            Consumer<StompSession> afterSubscribe,
            Runnable serverAction) throws Exception {

        final CompletableFuture<Boolean> result = new CompletableFuture<>();

        final StompSessionHandlerAdapter handler = new StompSessionHandlerAdapter() {
            @Override
            public void afterConnected(StompSession session, StompHeaders connectedHeaders) {
                session.subscribe(destination, new StompSessionHandlerAdapter() {
                    @Override
                    public Type getPayloadType(StompHeaders headers) {
                        return Map.class;
                    }

                    @Override
                    public void handleFrame(StompHeaders headers, Object payload) {
                        result.complete(true);
                    }
                });
                afterSubscribe.accept(session);
            }

            // the server closes the connection after it refuses a STOMP message
            @Override
            public void handleTransportError(StompSession session, Throwable exception) {
                result.complete(false);
            }
        };

        final StompHeaders connectHeaders = new StompHeaders();
        if (token != null) {
            connectHeaders.add("Authorization", "Bearer " + token);
        }

        final WebSocketStompClient client = new WebSocketStompClient(
                new SockJsClient(List.of(new WebSocketTransport(new StandardWebSocketClient()))));
        client.setMessageConverter(new JacksonJsonMessageConverter());
        try {
            client.connectAsync("ws://localhost:" + port + WebSocketConfig.WS_ENDPOINT,
                    new WebSocketHttpHeaders(), connectHeaders, handler);

            // the server handles a subscription asynchronously, so the message is repeated
            for (int i = 0; i < 50; i++) {
                serverAction.run();
                try {
                    return result.get(100, TimeUnit.MILLISECONDS);
                } catch (TimeoutException e) {
                    // no event yet
                }
            }
            throw new AssertionError("No message and no refusal from " + destination);
        } finally {
            client.stop();
        }
    }
}
