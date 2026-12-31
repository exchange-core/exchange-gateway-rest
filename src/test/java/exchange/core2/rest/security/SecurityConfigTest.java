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
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SecurityConfigTest {

    private static final UUID UID = UUID.fromString("11111111-1111-1111-1111-111111111111");

    @Test
    void missingAuthenticationIsRefused() {
        assertFalse(SecurityConfig.isAdminOrOwner(null, UID.toString()));
    }

    @Test
    void notAuthenticatedAdminIsRefused() {
        var auth = UsernamePasswordAuthenticationToken.authenticated(
                new GatewayPrincipal(null, Set.of("ADMIN")), null,
                List.of(new SimpleGrantedAuthority("ROLE_ADMIN")));
        assertTrue(SecurityConfig.isAdminOrOwner(auth, UID.toString()));

        auth.setAuthenticated(false);
        assertFalse(SecurityConfig.isAdminOrOwner(auth, UID.toString()));
    }
}
