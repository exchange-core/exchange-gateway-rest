package exchange.core2.rest.security;

import java.util.Set;
import java.util.UUID;

public record GatewayPrincipal(UUID uid, Set<String> roles) {
}
