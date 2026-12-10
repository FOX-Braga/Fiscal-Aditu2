package com.fiscalaudit.api.access;

import java.net.URI;
import java.util.HashSet;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

import org.flywaydb.core.Flyway;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestCustomizers;
import org.springframework.security.oauth2.client.oidc.web.logout.OidcClientInitiatedLogoutSuccessHandler;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

@Profile("identity")
@Configuration(proxyBeanMethods = false)
class IdentityConfiguration {
    @Bean
    PasswordEncoder localPasswordEncoder() {
        return Pbkdf2PasswordEncoder.defaultsForSpringSecurity_v5_8();
    }

    @Bean
    AccessStore accessStore(@Value("${FA_ACCESS_DB_URL}") String url,
                            @Value("${FA_ACCESS_DB_USER}") String username,
                            @Value("${FA_ACCESS_DB_PASSWORD}") String password,
                            @Value("${FA_ACCESS_ADMIN_SUBJECT}") UUID administrator,
                            @Value("${FA_ACCESS_ADDITIONAL_ADMIN_SUBJECT:}") Optional<UUID> additionalAdministrator) {
        var dataSource = new DriverManagerDataSource(url, username, password);
        Flyway.configure().dataSource(dataSource).locations("classpath:db/access")
                .table("flyway_access_history").load().migrate();
        var administrators = new HashSet<UUID>();
        administrators.add(administrator);
        additionalAdministrator.ifPresent(administrators::add);
        return new AccessStore(dataSource, administrators);
    }

    /**
     * Cursor e documentos da fila do ADN (ADR-016), no mesmo banco de acesso (depois da migração do Flyway).
     */
    @Bean
    AdnQueueStore adnQueueStore(AccessStore store) {
        return new AdnQueueStore(store.dataSource());
    }

    /** Agenda e lotes da auditoria automática, no mesmo banco de acesso. */
    @Bean
    AutomationStore automationStore(AccessStore store) {
        return new AutomationStore(store.jdbc());
    }

    @Bean
    SecurityFilterChain identitySecurity(HttpSecurity http, ClientRegistrationRepository registrations,
                                        AccessStore store, PasswordEncoder passwords,
                                        @Value("${FA_ACCESS_ORIGIN}") URI origin,
                                        @Value("${FA_SESSION_SECURE:true}") boolean secure) throws Exception {
        boolean local = "http".equals(origin.getScheme()) && "127.0.0.1".equals(origin.getHost());
        if ((!local && !"https".equals(origin.getScheme())) || (!secure && !local)
                || origin.getHost() == null || origin.getUserInfo() != null
                || !origin.getPath().isEmpty() || origin.getQuery() != null || origin.getFragment() != null) {
            throw new IllegalArgumentException("FA_ACCESS_ORIGIN deve ser uma origem HTTPS ou loopback local.");
        }
        var logoutHandler = new OidcClientInitiatedLogoutSuccessHandler(registrations);
        logoutHandler.setPostLogoutRedirectUri(origin + "/acesso");
        logoutHandler.setDefaultTargetUrl(origin + "/");
        var localAccounts = new DaoAuthenticationProvider(username -> store.credential(username.toLowerCase(Locale.ROOT))
                .map(LocalAccount::new).orElseThrow(() -> new UsernameNotFoundException("Credenciais inválidas.")));
        localAccounts.setPasswordEncoder(passwords);
        var authorization = new DefaultOAuth2AuthorizationRequestResolver(registrations, "/oauth2/authorization");
        authorization.setAuthorizationRequestCustomizer(OAuth2AuthorizationRequestCustomizers.withPkce());
        return http
                .authenticationProvider(localAccounts)
                .addFilterBefore(new LocalLoginThrottle(), UsernamePasswordAuthenticationFilter.class)
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/actuator/health", "/actuator/health/liveness", "/actuator/health/readiness",
                                "/oauth2/authorization/keycloak", "/login/oauth2/code/keycloak", "/api/v1/access/login").permitAll()
                        .requestMatchers("/api/v1/access/**").authenticated()
                        .anyRequest().denyAll())
                .oauth2Login(login -> login.authorizationEndpoint(endpoint -> endpoint.authorizationRequestResolver(authorization))
                        .defaultSuccessUrl(origin + "/", true)
                        .failureUrl(origin + "/?login=erro"))
                .exceptionHandling(errors -> errors.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
                .logout(logout -> logout.logoutUrl("/api/v1/access/logout").logoutSuccessHandler(logoutHandler))
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(login -> login.loginPage("/").loginProcessingUrl("/api/v1/access/login")
                        .defaultSuccessUrl(origin + "/", true).failureUrl(origin + "/?login=erro"))
                .requestCache(AbstractHttpConfigurer::disable)
                .build();
    }
}
