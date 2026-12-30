package exchange.core2.rest.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;
import java.util.UUID;

@ConfigurationProperties("exchange.gateway.security")
public record ApiKeyProperties(List<ApiKey> apiKeys) {

    public ApiKeyProperties {
        apiKeys = apiKeys == null ? List.of() : apiKeys;
    }

    public record ApiKey(String key, String role, UUID uid){}
}
