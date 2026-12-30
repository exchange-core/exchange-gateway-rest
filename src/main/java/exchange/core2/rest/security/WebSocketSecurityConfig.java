package exchange.core2.rest.security;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

@Configuration
@ConditionalOnProperty(name = "exchange.gateway.security.enabled", havingValue = "true")
public class WebSocketSecurityConfig implements WebSocketMessageBrokerConfigurer {

    private final TokenResolver tokenResolver;

    public WebSocketSecurityConfig(TokenResolver tokenResolver) {
        this.tokenResolver = tokenResolver;
    }

    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        registration.interceptors(new StompAuthInterceptor(tokenResolver));
    }
}
