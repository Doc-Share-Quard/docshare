package com.docshare.guard.auth;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.WebUtils;

@Configuration(proxyBeanMethods = false)
@EnableWebSecurity
class WebSecurity {
    @Bean
    SecurityFilterChain api(HttpSecurity http, AccessTokens access, Sessions sessions,
            @Value("${DOCSHARE_SECURITY_ADMINS:}") Set<UUID> admins) throws Exception {
        var csrf = new CookieCsrfTokenRepository();
        csrf.setCookieCustomizer(cookie -> cookie.sameSite("Strict").httpOnly(true));
        return http.sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(c -> c.disable())
                .logout(c -> c.disable())
                .csrf(c -> c.csrfTokenRepository(csrf).ignoringRequestMatchers(TelegramController.WEBHOOK))
                .exceptionHandling(e -> e.authenticationEntryPoint((req, res, ex) -> res.setStatus(401)))
                .authorizeHttpRequests(a -> a
                        .requestMatchers(HttpMethod.GET, "/health/live", "/health/ready", "/api/v1/auth/csrf").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/register", "/api/v1/auth/login",
                                "/api/v1/auth/challenge",
                                TelegramController.LINK, TelegramController.WEBHOOK,
                                "/api/v1/auth/refresh", "/api/v1/auth/logout").permitAll()
                        .anyRequest().authenticated())
                .addFilterBefore(new OncePerRequestFilter() {
                    @Override
                    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                            FilterChain chain) throws IOException, ServletException {
                        var cookie = WebUtils.getCookie(request, SessionController.ACCESS);
                        if (cookie != null && !cookie.getValue().isBlank()) {
                            try {
                                var identity = access.verify(cookie.getValue());
                                if (sessions.active(identity)) {
                                    var authorities = admins.contains(identity.user())
                                            ? List.of(new SimpleGrantedAuthority("ROLE_SECURITY_ADMIN"))
                                            : List.<SimpleGrantedAuthority>of();
                                    var context = SecurityContextHolder.createEmptyContext();
                                    context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                                            identity.user().toString(), null, authorities));
                                    SecurityContextHolder.setContext(context);
                                }
                            } catch (JwtException invalid) {
                                // Expired access must leave refresh available to anonymous requests.
                                SecurityContextHolder.clearContext();
                            }
                        }
                        chain.doFilter(request, response);
                    }
                }, AnonymousAuthenticationFilter.class)
                .build();
    }
}
