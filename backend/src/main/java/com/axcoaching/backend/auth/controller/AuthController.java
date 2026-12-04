package com.axcoaching.backend.auth.controller;

import com.axcoaching.backend.auth.dto.AccountResponse;
import com.axcoaching.backend.auth.dto.LoginRequest;
import com.axcoaching.backend.auth.dto.SignupRequest;
import com.axcoaching.backend.auth.security.AuthPrincipal;
import com.axcoaching.backend.auth.service.AuthRequestLimits;
import com.axcoaching.backend.auth.service.LoginService;
import com.axcoaching.backend.auth.service.SignupService;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.global.response.ApiSuccess;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.logout.CookieClearingLogoutHandler;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(path = "/api/auth", produces = MediaType.APPLICATION_JSON_VALUE)
public class AuthController {
    private final SignupService signup;
    private final LoginService login;
    private final AuthRequestLimits limits;
    private final SecurityContextRepository contexts;
    private final CsrfTokenRepository csrf;
    private final SessionAuthenticationStrategy rotation;
    private final SecurityContextLogoutHandler logout = new SecurityContextLogoutHandler();
    private final CookieClearingLogoutHandler cookies = new CookieClearingLogoutHandler("JSESSIONID");

    public AuthController(SignupService signup, LoginService login, AuthRequestLimits limits,
                          SecurityContextRepository contexts, CsrfTokenRepository csrf,
                          SessionAuthenticationStrategy rotation) {
        this.signup = signup;
        this.login = login;
        this.limits = limits;
        this.contexts = contexts;
        this.csrf = csrf;
        this.rotation = rotation;
        logout.setSecurityContextRepository(contexts);
    }

    @GetMapping("/csrf")
    public ApiSuccess<CsrfResponse> csrf(CsrfToken token) {
        return ApiSuccess.of(new CsrfResponse(token.getHeaderName(), token.getToken()));
    }

    @PostMapping(path = "/signup", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public ApiSuccess<AccountResponse> signup(@RequestBody SignupRequest input,
                                               @AuthenticationPrincipal AuthPrincipal current,
                                               HttpServletRequest request) {
        requireAnonymous(current);
        limits.signup(request.getRemoteAddr());
        return ApiSuccess.of(signup.signup(input));
    }

    @PostMapping(path = "/login", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ApiSuccess<AuthPrincipal.SessionResponse> login(@RequestBody LoginRequest input,
                                                            @AuthenticationPrincipal AuthPrincipal current,
                                                            HttpServletRequest request, HttpServletResponse response) {
        requireAnonymous(current);
        AuthPrincipal principal = login.authenticate(input, request.getRemoteAddr());
        var authentication = UsernamePasswordAuthenticationToken.authenticated(principal, null, List.of());
        rotation.onAuthentication(authentication, request, response);
        csrf.saveToken(null, request, response);
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        contexts.saveContext(context, request, response);
        SecurityContextHolder.setContext(context);
        return ApiSuccess.of(principal.toResponse());
    }

    @GetMapping("/me")
    public ApiSuccess<AuthPrincipal.SessionResponse> me(@AuthenticationPrincipal AuthPrincipal current) {
        return ApiSuccess.of(current.toResponse());
    }

    @PostMapping("/logout")
    public ApiSuccess<LogoutResponse> logout(HttpServletRequest request, HttpServletResponse response) {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        csrf.saveToken(null, request, response);
        logout.logout(request, response, authentication);
        cookies.logout(request, response, authentication);
        return ApiSuccess.of(new LogoutResponse(true));
    }

    private static void requireAnonymous(AuthPrincipal current) {
        if (current != null) throw new ApiException(ErrorCode.ALREADY_AUTHENTICATED);
    }

    public record CsrfResponse(String headerName, String token) {}
    public record LogoutResponse(boolean loggedOut) {}
}
