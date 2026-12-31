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

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ApiKeyTokenResolverTest {

    private static final UUID UID = UUID.fromString("11111111-1111-1111-1111-111111111111");

    @ParameterizedTest
    @ValueSource(strings = {"ADMIN", "ROLE_ADMIN", " ROLE_ADMIN "})
    void rolePrefixIsRemoved(String role) {
        assertEquals(Set.of("ADMIN"), resolver(role, null).resolve("key").orElseThrow().roles());
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", " ", "ROLE_"})
    void blankRoleIsRejected(String role) {
        assertThrows(IllegalStateException.class, () -> resolver(role, UID));
    }

    @ParameterizedTest
    @ValueSource(strings = {"TRADER", "ROLE_TRADER"})
    void traderWithoutUidIsRejected(String role) {
        assertThrows(IllegalStateException.class, () -> resolver(role, null));
    }

    @Test
    void traderWithUidIsAccepted() {
        assertEquals(new GatewayPrincipal(UID, Set.of("TRADER")),
                resolver("ROLE_TRADER", UID).resolve("key").orElseThrow());
    }

    private static ApiKeyTokenResolver resolver(String role, UUID uid) {
        return new ApiKeyTokenResolver(new ApiKeyProperties(
                List.of(new ApiKeyProperties.ApiKey("key", role, uid))));
    }
}
