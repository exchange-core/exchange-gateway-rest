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

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Fallback;
import org.springframework.http.HttpStatus;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

import java.util.UUID;

@Configuration
@EnableWebSecurity
@EnableConfigurationProperties(ApiKeyProperties.class)
public class SecurityConfig {

    @Bean
    @ConditionalOnProperty(name = "exchange.gateway.security.enabled", havingValue = "false", matchIfMissing = true)
    public SecurityFilterChain openFilterChain(HttpSecurity http){
        return http
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session
                        .sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .anyRequest().permitAll())
                .build();
    }

    @Bean
    @ConditionalOnProperty(name = "exchange.gateway.security.enabled", havingValue = "true")
    public SecurityFilterChain securedFilterChain(HttpSecurity http, TokenResolver tokenResolver){
        return http
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session
                        .sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/api/v1/ping", "/api/v1/time", "/api/v1/info", "/api/v1/symbols/**", "/actuator/health/**", "/ws/**").permitAll()
                        .requestMatchers("/admin/v1/**").hasRole("ADMIN")
                        .requestMatchers("/api/v1/users/{uid}/**").access((authentication, ctx) -> {
                            String uidFromUrl = ctx.getVariables().get("uid");
                            boolean allowed = isAdminOrOwner(authentication.get(), uidFromUrl);
                            return new AuthorizationDecision(allowed);
                        })
                        .anyRequest().authenticated()
                )
                .exceptionHandling(e -> e.authenticationEntryPoint(
                        new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)
                ))
                .addFilterBefore(new TokenAuthenticationFilter(tokenResolver), UsernamePasswordAuthenticationFilter.class)
                .build();
    }

    @Bean
    @Fallback
    @ConditionalOnProperty(name = "exchange.gateway.security.enabled", havingValue = "true")
    public TokenResolver tokenResolver(ApiKeyProperties properties){
        return new ApiKeyTokenResolver(properties);
    }

    static boolean isAdminOrOwner(Authentication auth, String uid){
        if (auth == null || !auth.isAuthenticated()){
            return false;
        }

        boolean admin = auth.getAuthorities().stream()
                .anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
        if (admin){
            return true;
        }

        if (!(auth.getPrincipal() instanceof GatewayPrincipal principal)){
            return false;
        }

        try {
            return UUID.fromString(uid).equals(principal.uid());
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
