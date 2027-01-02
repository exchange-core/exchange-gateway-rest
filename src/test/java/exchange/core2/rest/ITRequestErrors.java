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

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.annotation.DirtiesContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.core.Is.is;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A refused request answers with the same body as the controllers, not with the default error page
 * of Spring, and it says which field was wrong.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ITRequestErrors {

    @LocalServerPort
    int randomServerPort;

    @Autowired
    private ObjectMapper objectMapper;

    private final HttpClient httpClient = HttpClient.newHttpClient();

    private HttpResponse<String> post(String path, String body) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + randomServerPort + path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        return httpClient.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> get(String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + randomServerPort + path))
                .GET()
                .build();
        return httpClient.send(request, HttpResponse.BodyHandlers.ofString());
    }

    // 1014 is ApiErrorCodes.INVALID_REQUEST. It is written as a number so this test also compiles
    // against the code before the change, where the constant does not exist yet, and fails there.
    private static final int INVALID_REQUEST_CODE = 1014;

    private void assertInvalidRequest(HttpResponse<String> response, String expectedInMessage) {
        assertEquals(400, response.statusCode());
        final JsonNode body = objectMapper.readTree(response.body());
        assertThat(body.get("gatewayResultCode").asInt(), is(INVALID_REQUEST_CODE));
        assertThat(body.get("description").asString(), containsString(expectedInMessage));
    }

    @Test
    @DirtiesContext
    void aBlankAssetCodeIsRefused() throws Exception {
        assertInvalidRequest(
                post("/admin/v1/assets", "{\"assetCode\":\"  \",\"assetId\":7,\"scale\":2}"),
                "assetCode");
    }

    @Test
    @DirtiesContext
    void anOrderWithoutASizeIsRefused() throws Exception {
        assertInvalidRequest(
                post("/api/v1/users/" + UUID.randomUUID() + "/symbols/XBTC_USDT/orders",
                        "{\"price\":10,\"size\":0,\"userCookie\":0,\"action\":\"BID\",\"orderType\":\"GTC\"}"),
                "size");
    }

    @Test
    @DirtiesContext
    void aBodyThatIsNotJsonIsRefused() throws Exception {
        assertInvalidRequest(post("/admin/v1/users", "{not json"), "could not be read");
    }

    @Test
    @DirtiesContext
    void anUnknownEnumValueIsRefused() throws Exception {
        assertInvalidRequest(
                post("/api/v1/users/" + UUID.randomUUID() + "/symbols/XBTC_USDT/orders",
                        "{\"price\":10,\"size\":1,\"userCookie\":0,\"action\":\"BID\",\"orderType\":\"NOPE\"}"),
                "could not be read");
    }

    @Test
    @DirtiesContext
    void aMalformedUuidIsRefused() throws Exception {
        assertInvalidRequest(get("/api/v1/users/not-a-uuid/state"), "uid");
    }

    @Test
    @DirtiesContext
    void anUnknownPathKeepsItsNotFoundStatus() throws Exception {
        final HttpResponse<String> response = get("/api/v1/this/path/does/not/exist");

        assertEquals(404, response.statusCode());
        final JsonNode body = objectMapper.readTree(response.body());
        assertThat(body.get("description").asString(), containsString("No static resource"));
    }

    @Test
    @DirtiesContext
    void aMethodThatIsNotAllowedKeepsItsStatus() throws Exception {
        final HttpResponse<String> response = get("/admin/v1/users");

        assertEquals(405, response.statusCode());
        final JsonNode body = objectMapper.readTree(response.body());
        assertThat(body.get("description").asString(), containsString("not supported"));
        final String allow = response.headers().firstValue("Allow").orElse("<missing>");
        assertEquals("POST", allow, "a 405 must keep the framework's Allow header, headers seen: " + response.headers().map());
    }
}
