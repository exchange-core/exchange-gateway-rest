package exchange.core2.rest.security;

import java.util.Optional;

public interface TokenResolver {
    Optional<GatewayPrincipal> resolve(String token);
}
