package com.axcoaching.backend.auth.security;

import com.axcoaching.backend.global.json.DecimalStrings;
import java.io.Serializable;
import java.security.Principal;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import org.springframework.security.core.Authentication;

public record AuthPrincipal(long accountId, String loginId, long creatorProfileId,
                            String sessionContext) implements Principal, Serializable {
    public static final String CONTEXT_HEADER = "X-Session-Context";

    public static long requireProfileId(Principal principal) {
        if (principal instanceof Authentication authentication && authentication.isAuthenticated()
                && authentication.getPrincipal() instanceof AuthPrincipal account) {
            return account.creatorProfileId();
        }
        throw new ApiException(ErrorCode.AUTHENTICATION_REQUIRED);
    }

    @Override
    public String getName() { return loginId; }

    public SessionResponse toResponse() {
        return new SessionResponse(DecimalStrings.id(accountId), loginId,
                DecimalStrings.id(creatorProfileId), sessionContext);
    }

    public record SessionResponse(String accountId, String loginId, String creatorProfileId, String sessionContext) {}
}
