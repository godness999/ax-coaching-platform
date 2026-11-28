package com.axcoaching.backend.auth.entity;

import com.axcoaching.backend.profile.entity.CreatorProfile;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

@Entity
@Table(name = "user_account", uniqueConstraints = {
        @UniqueConstraint(name = "uq_user_account_login_id", columnNames = "login_id"),
        @UniqueConstraint(name = "uq_user_account_creator_profile", columnNames = "creator_profile_id")
})
public class UserAccount {
    private static final Pattern LOGIN_ID = Pattern.compile("[A-Za-z0-9_-]{4,32}");
    private static final Pattern ARGON2ID_HASH = Pattern.compile(
            "\\$argon2id\\$v=19\\$m=[1-9][0-9]*,t=[1-9][0-9]*,p=[1-9][0-9]*\\$[A-Za-z0-9+/]+\\$[A-Za-z0-9+/]+");

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "user_account_id", nullable = false, updatable = false)
    private Long userAccountId;

    @Column(name = "login_id", nullable = false, updatable = false, length = 32)
    private String loginId;

    @Column(name = "password_hash", nullable = false, length = 255)
    private String passwordHash;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "creator_profile_id", nullable = false, updatable = false)
    private CreatorProfile creatorProfile;

    @Column(name = "created_at", nullable = false, updatable = false, columnDefinition = "DATETIME(6)")
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false, columnDefinition = "DATETIME(6)")
    private Instant updatedAt;

    protected UserAccount() {}

    public UserAccount(String loginId, String passwordHash, CreatorProfile creatorProfile, Instant createdAt) {
        this.loginId = normalizeLoginId(loginId);
        if (passwordHash == null || passwordHash.length() > 255 || !ARGON2ID_HASH.matcher(passwordHash).matches()) {
            throw new IllegalArgumentException("passwordHash must be an encoded Argon2id hash");
        }
        this.passwordHash = passwordHash;
        this.creatorProfile = Objects.requireNonNull(creatorProfile, "creatorProfile");
        this.createdAt = CreatorProfile.storagePrecision(createdAt);
        this.updatedAt = this.createdAt;
    }

    public static String normalizeLoginId(String loginId) {
        String trimmed = Objects.requireNonNull(loginId, "loginId").strip();
        if (!LOGIN_ID.matcher(trimmed).matches()) {
            throw new IllegalArgumentException("loginId must be 4 to 32 ASCII letters, digits, underscores or hyphens");
        }
        return trimmed.toLowerCase(Locale.ROOT);
    }

    public Long getUserAccountId() { return userAccountId; }
    public String getLoginId() { return loginId; }
    public String getPasswordHash() { return passwordHash; }
    public CreatorProfile getCreatorProfile() { return creatorProfile; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
