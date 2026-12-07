package com.axcoaching.backend.auth.security;

import com.axcoaching.backend.auth.repository.UserAccountRepository;
import com.axcoaching.backend.global.error.ErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import java.util.function.Supplier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.authentication.session.ChangeSessionIdAuthenticationStrategy;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRequestHandler;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;
import org.springframework.security.web.csrf.XorCsrfTokenRequestAttributeHandler;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import tools.jackson.databind.json.JsonMapper;

@Configuration(proxyBeanMethods = false)
@EnableWebSecurity
public class AuthSecurityConfiguration {
    @Bean
    PasswordEncoder passwordEncoder() {
        return new Argon2PasswordEncoder(16, 32, 1, 19 * 1024, 2);
    }

    @Bean
    AuthenticationManager authenticationManager(UserAccountRepository accounts, PasswordEncoder passwords) {
        var provider = new DaoAuthenticationProvider(loginId -> accounts.findByLoginId(loginId)
                .map(account -> new LoginAccount(account.getUserAccountId(), account.getLoginId(),
                        account.getCreatorProfile().getCreatorProfileId(), account.getPasswordHash()))
                .orElseThrow(() -> new UsernameNotFoundException("Account unavailable")));
        provider.setPasswordEncoder(passwords);
        return new ProviderManager(provider);
    }

    @Bean
    SecurityContextRepository securityContexts() { return new HttpSessionSecurityContextRepository(); }

    @Bean
    CsrfTokenRepository csrfTokens() { return new HttpSessionCsrfTokenRepository(); }

    @Bean
    SessionAuthenticationStrategy rotateSessionId() { return new ChangeSessionIdAuthenticationStrategy(); }

    @Bean
    SecurityFilterChain authChain(HttpSecurity http, JsonMapper mapper, SecurityContextRepository contexts,
                                  CsrfTokenRepository tokens) {
        var paths = PathPatternRequestMatcher.withDefaults();
        // DEPLOY-1: the platform health check (Railway) calls GET /actuator/health without a session. Only this exact
        // path is public (no /actuator/health/** groups); management.endpoint.health.show-details=never keeps the body
        // to {"status":...}. The front proxy forwards only /api/, so it is not reachable from outside the private network.
        var publicEndpoints = new OrRequestMatcher(
                paths.matcher(HttpMethod.GET, "/actuator/health"),
                paths.matcher(HttpMethod.GET, "/api/auth/csrf"),
                paths.matcher(HttpMethod.POST, "/api/auth/signup"),
                paths.matcher(HttpMethod.POST, "/api/auth/login"));
        var me = paths.matcher(HttpMethod.GET, "/api/auth/me");
        var logout = paths.matcher(HttpMethod.POST, "/api/auth/logout");
        var errors = new AuthErrorWriter(mapper);
        AccessDeniedHandler denied = (request, response, exception) ->
                errors.write(response, exception instanceof CsrfException
                        ? ErrorCode.CSRF_INVALID : ErrorCode.OWNERSHIP_CHECK_REQUIRED);

        return http
                .securityContext(context -> context.securityContextRepository(contexts).requireExplicitSave(true))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED))
                .requestCache(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint((request, response, exception) ->
                                errors.write(response, ErrorCode.AUTHENTICATION_REQUIRED))
                        .accessDeniedHandler(denied))
                .csrf(csrf -> csrf.csrfTokenRepository(tokens).csrfTokenRequestHandler(new HeaderCsrfHandler()))
                .addFilterBefore(new AuthRequestFilter(publicEndpoints, me, errors), CsrfFilter.class)
                .authorizeHttpRequests(authorize -> authorize
                        .requestMatchers(publicEndpoints).permitAll()
                        .requestMatchers(me, logout).authenticated()
                        .requestMatchers(OwnedApiRoutes.matchers(paths)).authenticated()
                        .anyRequest().denyAll())
                .build();
    }

    private static final class HeaderCsrfHandler implements CsrfTokenRequestHandler {
        private final XorCsrfTokenRequestAttributeHandler masked = new XorCsrfTokenRequestAttributeHandler();

        @Override
        public void handle(HttpServletRequest request, HttpServletResponse response, Supplier<CsrfToken> token) {
            masked.handle(request, response, token);
        }

        @Override
        public String resolveCsrfTokenValue(HttpServletRequest request, CsrfToken token) {
            return request.getHeader(token.getHeaderName()) == null ? null : masked.resolveCsrfTokenValue(request, token);
        }
    }

    public static final class LoginAccount extends User {
        private final long accountId;
        private final long creatorProfileId;

        LoginAccount(long accountId, String loginId, long creatorProfileId, String passwordHash) {
            super(loginId, passwordHash, List.of());
            this.accountId = accountId;
            this.creatorProfileId = creatorProfileId;
        }

        public long accountId() { return accountId; }
        public long creatorProfileId() { return creatorProfileId; }
    }
}
