package exchange.core2.rest.security;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Fallback;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

@Configuration
@EnableWebSecurity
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
                        .requestMatchers("/api/v1/ping", "/api/v1/time", "/api/v1/info", "/api/v1/symbols/**", "/actuator/health").permitAll()
                        .requestMatchers("/admin/v1/**").hasRole("ADMIN")
                        .requestMatchers("/api/v1/users/{uid}/**").hasRole("ADMIN")
                        .anyRequest().authenticated()
                )
                .addFilterBefore(new TokenAuthenticationFilter(tokenResolver), UsernamePasswordAuthenticationFilter.class)
                .build();
    }

    @Bean
    @Fallback
    @ConditionalOnProperty(name = "exchange.gateway.security.enabled", havingValue = "true")
    public TokenResolver tokenResolver(ApiKeyProperties properties){
        return new ApiKeyTokenResolver(properties);
    }
}
