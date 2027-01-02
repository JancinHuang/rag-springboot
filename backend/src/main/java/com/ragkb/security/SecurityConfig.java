package com.ragkb.security;

import java.time.Clock;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

import jakarta.servlet.DispatcherType;

/**
 * Stateless JWT security configuration (Spring Security 6.x SecurityFilterChain bean).
 *
 * Public routes: POST /api/v1/auth/register, POST /api/v1/auth/login, GET /api/v1/health,
 * /error. ADMIN-only routes cover admin APIs and all knowledge-base/document/sample-question
 * writes; USER+ADMIN routes cover chat, own conversations, message feedback and read-only
 * knowledge-base/document access. Everything else requires authentication.
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http,
                                            JwtService jwtService,
                                            RestAuthenticationEntryPoint authenticationEntryPoint,
                                            RestAccessDeniedHandler accessDeniedHandler) throws Exception {
        http
                // No cookies or server sessions are used, so there is no CSRF surface.
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                // No CORS configuration on purpose: the browser calls /api through the
                // same-origin Vite/nginx proxy (frontend/vite.config.ts, frontend/nginx.conf).
                .authorizeHttpRequests(auth -> auth
                        // The initial REQUEST dispatch is authorized by the rules below. ASYNC/ERROR
                        // dispatches are internal container dispatches (e.g. SseEmitter completion)
                        // whose threads carry no SecurityContext; permit them so SSE streams finish
                        // cleanly instead of failing with AccessDeniedException after commit.
                        .dispatcherTypeMatchers(DispatcherType.ASYNC, DispatcherType.ERROR).permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/register", "/api/v1/auth/login").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/health").permitAll()
                        .requestMatchers("/error").permitAll()
                        // ADMIN-only endpoints
                        .requestMatchers("/api/v1/admin/**").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.GET, "/api/v1/dashboard/**").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.GET, "/api/v1/retrieval-logs", "/api/v1/retrieval-logs/**").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.GET, "/api/v1/feedback").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.GET, "/api/v1/audit-logs").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.GET, "/api/v1/system/**").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.POST, "/api/v1/retrieval/search").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.GET, "/api/v1/sample-questions").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.POST, "/api/v1/sample-questions", "/api/v1/sample-questions/**").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.PUT, "/api/v1/sample-questions/**").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.DELETE, "/api/v1/sample-questions/**").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.POST, "/api/v1/knowledge-bases", "/api/v1/knowledge-bases/**").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.PUT, "/api/v1/knowledge-bases/**").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.DELETE, "/api/v1/knowledge-bases/**").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.DELETE, "/api/v1/documents/**").hasRole("ADMIN")
                        // Authenticated endpoints (USER and ADMIN)
                        .requestMatchers(HttpMethod.GET, "/api/v1/knowledge-bases", "/api/v1/knowledge-bases/**").authenticated()
                        .requestMatchers(HttpMethod.GET, "/api/v1/documents/**").authenticated()
                        .requestMatchers("/api/v1/chat/**").authenticated()
                        .requestMatchers("/api/v1/conversations", "/api/v1/conversations/**").authenticated()
                        .requestMatchers("/api/v1/messages/**").authenticated()
                        .anyRequest().authenticated())
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(authenticationEntryPoint)
                        .accessDeniedHandler(accessDeniedHandler))
                .addFilterBefore(new JwtAuthenticationFilter(jwtService), UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(10);
    }

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    /**
     * Login is handled by AuthService (BCrypt + JWT), not by Spring Security's form/basic login.
     * Declaring this bean stops Boot from auto-configuring a default in-memory user with a
     * generated password at startup.
     */
    @Bean
    UserDetailsService userDetailsService() {
        return username -> {
            throw new UsernameNotFoundException("Not used: authentication is token based");
        };
    }
}
