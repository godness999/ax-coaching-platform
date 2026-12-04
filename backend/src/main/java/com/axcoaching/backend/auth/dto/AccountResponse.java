package com.axcoaching.backend.auth.dto;

import com.axcoaching.backend.auth.entity.UserAccount;
import com.axcoaching.backend.global.json.DecimalStrings;

public record AccountResponse(String accountId, String loginId, String creatorProfileId) {
    public static AccountResponse from(UserAccount account) {
        return new AccountResponse(DecimalStrings.id(account.getUserAccountId()), account.getLoginId(),
                DecimalStrings.id(account.getCreatorProfile().getCreatorProfileId()));
    }
}
