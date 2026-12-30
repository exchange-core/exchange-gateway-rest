package exchange.core2.rest.security;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

public class ApiKeyTokenResolver implements TokenResolver{

    private final Map<String, GatewayPrincipal> principalsByKey = new HashMap<>();

    public ApiKeyTokenResolver(ApiKeyProperties properties){
        for (ApiKeyProperties.ApiKey apiKey : properties.apiKeys()){
            if (apiKey.key() == null || apiKey.key().isBlank() || apiKey.role() == null) {
                throw new IllegalStateException("API key and role must be set");
            }
            var principal = new GatewayPrincipal(apiKey.uid(), Set.of(apiKey.role()));
            if (principalsByKey.put(apiKey.key(), principal) != null) {
                throw new IllegalStateException("Duplicate API key");
            }
        }
    }

    @Override
    public Optional<GatewayPrincipal> resolve(String token) {
        return Optional.ofNullable(principalsByKey.get(token));
    }
}
