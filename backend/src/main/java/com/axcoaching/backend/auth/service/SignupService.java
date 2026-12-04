package com.axcoaching.backend.auth.service;

import com.axcoaching.backend.auth.dto.AccountResponse;
import com.axcoaching.backend.auth.dto.SignupRequest;
import com.axcoaching.backend.auth.entity.UserAccount;
import com.axcoaching.backend.auth.repository.UserAccountRepository;
import com.axcoaching.backend.global.error.ApiException;
import com.axcoaching.backend.global.error.ErrorCode;
import com.axcoaching.backend.onboarding.service.SignupOnboardingInitializer;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import com.axcoaching.backend.profile.repository.CreatorProfileRepository;
import java.time.Clock;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SignupService {
    private static final String LOGIN_ID_UNIQUE = "uq_user_account_login_id";

    private final UserAccountRepository accounts;
    private final CreatorProfileRepository profiles;
    private final SignupOnboardingInitializer onboarding;
    private final PasswordEncoder passwords;
    private final Clock clock;

    public SignupService(UserAccountRepository accounts, CreatorProfileRepository profiles,
                         SignupOnboardingInitializer onboarding, PasswordEncoder passwords, Clock clock) {
        this.accounts = accounts;
        this.profiles = profiles;
        this.onboarding = onboarding;
        this.passwords = passwords;
        this.clock = clock;
    }

    @Transactional
    public AccountResponse signup(SignupRequest request) {
        String loginId = AuthInputs.validateSignup(request);
        if (accounts.existsByLoginId(loginId)) throw new ApiException(ErrorCode.LOGIN_ID_TAKEN);

        String passwordHash = passwords.encode(request.password());
        var now = CreatorProfile.storagePrecision(clock.instant());
        CreatorProfile profile = profiles.save(CreatorProfile.empty(now));
        UserAccount account;
        try {
            // IDENTITY inserts immediately. Let the runtime exception escape the transactional boundary.
            account = accounts.save(new UserAccount(loginId, passwordHash, profile, now));
        } catch (RuntimeException failure) {
            if (isDuplicateLoginId(failure)) throw new ApiException(ErrorCode.LOGIN_ID_TAKEN);
            throw failure;
        }
        AccountResponse response = AccountResponse.from(account);
        onboarding.initialize(profile.getCreatorProfileId(), now);
        return response;
    }

    private static boolean isDuplicateLoginId(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation && violation.getErrorCode() == 1062) {
                String name = violation.getConstraintName();
                return name != null && (name.equals(LOGIN_ID_UNIQUE) || name.endsWith("." + LOGIN_ID_UNIQUE));
            }
        }
        return false;
    }
}
