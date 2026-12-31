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

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

public class ApiKeyTokenResolver implements TokenResolver{

    private static final String ROLE = "ROLE_";
    private static final String ADMIN = "ADMIN";

    private final Map<String, GatewayPrincipal> principalsByKey = new HashMap<>();

    public ApiKeyTokenResolver(ApiKeyProperties properties){
        for (ApiKeyProperties.ApiKey apiKey : properties.apiKeys()){
            if (apiKey.key() == null || apiKey.key().isBlank() || apiKey.role() == null) {
                throw new IllegalStateException("API key and role must be set");
            }

            String role = normalizeRole(apiKey.role());
            if (!ADMIN.equals(role) && apiKey.uid() == null){
                throw new IllegalStateException("API key with role " + role + " must have a uid");
            }

            var principal = new GatewayPrincipal(apiKey.uid(), Set.of(role));
            if (principalsByKey.put(apiKey.key(), principal) != null) {
                throw new IllegalStateException("Duplicate API key");
            }
        }
    }

    @Override
    public Optional<GatewayPrincipal> resolve(String token) {
        return Optional.ofNullable(principalsByKey.get(token));
    }

    private static String normalizeRole(String role){
        String normalized = role == null ? "" : role.strip();
        if (normalized.startsWith(ROLE)){
            normalized = normalized.substring(ROLE.length());
        }
        if (normalized.isBlank()){
            throw new IllegalStateException("API key role must be set");
        }
        return normalized;
    }
}
