package com.axcoaching.backend.auth.entity;

import com.axcoaching.backend.profile.entity.CreatorProfile;
import java.time.Instant;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.mockito.Mockito.mock;

class UserAccountTest {
    private static final String ENCODED = "$argon2id$v=19$m=16384,t=2,p=1$c2FsdA$aGFzaA";
    private static final Instant CREATED_AT = Instant.parse("2026-11-28T00:00:00.123456789Z");

    @Test
    void storesNormalizedIdAndEncodedHashWithIndependentProfile() {
        CreatorProfile profile = mock(CreatorProfile.class);
        UserAccount account = new UserAccount("  Artist_01-A  ", ENCODED, profile, CREATED_AT);

        assertThat(account.getUserAccountId()).isNull();
        assertThat(account.getLoginId()).isEqualTo("artist_01-a");
        assertThat(account.getPasswordHash()).isEqualTo(ENCODED);
        assertThat(account.getCreatorProfile()).isSameAs(profile);
        assertThat(account.getCreatedAt()).isEqualTo(Instant.parse("2026-11-28T00:00:00.123456Z"));
        assertThat(account.getUpdatedAt()).isEqualTo(account.getCreatedAt());
    }

    @Test
    void enforcesAsciiAndLengthBeforeNormalizing() {
        assertThat(UserAccount.normalizeLoginId("A".repeat(32))).isEqualTo("a".repeat(32));
        for (String invalid : new String[]{"abc", "a".repeat(33), "작가1234", "abc def", "ABCİ"}) {
            assertThatIllegalArgumentException().isThrownBy(() -> UserAccount.normalizeLoginId(invalid));
        }
    }

    @Test
    void rejectsRawPasswordsAndOtherHashFormats() {
        CreatorProfile profile = mock(CreatorProfile.class);
        for (String invalid : new String[]{"plain-password-value", ENCODED.replace("argon2id", "argon2i")}) {
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> new UserAccount("artist", invalid, profile, CREATED_AT));
        }
    }
}
