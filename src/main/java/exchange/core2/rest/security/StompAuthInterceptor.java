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

import org.jspecify.annotations.Nullable;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

public class StompAuthInterceptor implements ChannelInterceptor {

    private static final String TICKS = "/topic/ticks/";
    private static final String ORDERS = "/topic/orders/";
    private static final String ACCOUNTS = "/topic/accounts/";

    private final TokenResolver tokenResolver;

    public StompAuthInterceptor(TokenResolver tokenResolver) {
        this.tokenResolver = tokenResolver;
    }

    @Override
    public @Nullable Message<?> preSend(Message<?> message, MessageChannel channel) {
        var accessor = MessageHeaderAccessor.getAccessor(message, SimpMessageHeaderAccessor.class);
        if (accessor == null || accessor.getMessageType() == null){
            return message;
        }

        switch (accessor.getMessageType()){
            case CONNECT -> authenticate(accessor);
            case SUBSCRIBE -> checkSubscription(accessor);
            case MESSAGE -> throw new AccessDeniedException("Sending is not allowed");
            default -> {}
        }
        return message;
    }

    private void authenticate(SimpMessageHeaderAccessor accessor){
        String header = accessor.getFirstNativeHeader("Authorization");
        if (header == null){
            return;
        }
        if (!header.startsWith("Bearer ")){
            throw new AccessDeniedException("Invalid token");
        }

        GatewayPrincipal principal = tokenResolver.resolve(header.substring(7))
                .orElseThrow(() -> new AccessDeniedException("Invalid token"));
        var authorities = principal.roles().stream()
                .map(r -> new SimpleGrantedAuthority("ROLE_" + r))
                .toList();
        accessor.setUser(UsernamePasswordAuthenticationToken.authenticated(principal, null, authorities));
    }

    private void checkSubscription(SimpMessageHeaderAccessor accessor){
        String destination = accessor.getDestination();
        if (destination != null){
            if (destination.startsWith(TICKS)){
                return;
            }
            if (destination.startsWith(ORDERS) && isAllowed(accessor, destination.substring(ORDERS.length()))){
                return;
            }
            if (destination.startsWith(ACCOUNTS) && isAllowed(accessor, destination.substring(ACCOUNTS.length()))){
                return;
            }
        }
        throw new AccessDeniedException("Subscription is not allowed");
    }

    private boolean isAllowed(SimpMessageHeaderAccessor accessor, String uid) {
        return accessor.getUser() instanceof Authentication auth
                && SecurityConfig.isAdminOrOwner(auth, uid);
    }
}
