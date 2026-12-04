package com.axcoaching.backend.auth.service;

import com.axcoaching.backend.auth.dto.LoginRequest;
import com.axcoaching.backend.auth.security.AuthPrincipal;
import com.axcoaching.backend.auth.security.AuthSecurityConfiguration.LoginAccount;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import java.util.UUID;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.InternalAuthenticationServiceException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.stereotype.Service;

@Service
public class LoginService {
    private final AuthenticationManager manager;
    private final AuthRequestLimits limits;

    public LoginService(AuthenticationManager manager, AuthRequestLimits limits) {
        this.manager = manager;
        this.limits = limits;
    }

    public AuthPrincipal authenticate(LoginRequest request, String remoteAddress) {
        limits.login(remoteAddress);
        String loginId = AuthInputs.normalize(request.loginId());
        if (loginId == null || !AuthInputs.validPassword(request.password())) {
            throw new ApiException(ErrorCode.INVALID_CREDENTIALS);
        }
        limits.account(loginId);
        try {
            var authenticated = manager.authenticate(
                    UsernamePasswordAuthenticationToken.unauthenticated(loginId, request.password()));
            var account = (LoginAccount) authenticated.getPrincipal();
            return new AuthPrincipal(account.accountId(), account.getUsername(), account.creatorProfileId(),
                    UUID.randomUUID().toString());
        } catch (BadCredentialsException failure) {
            throw new ApiException(ErrorCode.INVALID_CREDENTIALS);
        } catch (InternalAuthenticationServiceException failure) {
            throw new ApiException(ErrorCode.SERVICE_UNAVAILABLE);
        }
    }
}
