package com.axcoaching.backend.auth.security;

import com.axcoaching.backend.global.error.ErrorCode;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

final class AuthRequestFilter extends OncePerRequestFilter {
    private final RequestMatcher publicEndpoints;
    private final RequestMatcher currentAccount;
    private final AuthErrorWriter errors;

    AuthRequestFilter(RequestMatcher publicEndpoints, RequestMatcher currentAccount, AuthErrorWriter errors) {
        this.publicEndpoints = publicEndpoints;
        this.currentAccount = currentAccount;
        this.errors = errors;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        response.setHeader("Cache-Control", "no-store");
        if (!publicEndpoints.matches(request)) {
            Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
            if (authentication == null || !authentication.isAuthenticated()
                    || !(authentication.getPrincipal() instanceof AuthPrincipal principal)) {
                errors.write(response, ErrorCode.AUTHENTICATION_REQUIRED);
                return;
            }
            if (!currentAccount.matches(request) && !sameContext(principal, request.getHeader(AuthPrincipal.CONTEXT_HEADER))) {
                errors.write(response, ErrorCode.SESSION_CONTEXT_CHANGED);
                return;
            }
        }
        chain.doFilter(request, response);
    }

    private boolean sameContext(AuthPrincipal principal, String sent) {
        String expected = principal.sessionContext();
        return sent != null && sent.length() == expected.length()
                && MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), sent.getBytes(StandardCharsets.UTF_8));
    }
}
