package com.axcoaching.backend.onboarding.entity;

import com.axcoaching.backend.profile.entity.CreatorProfile;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import org.hibernate.annotations.ColumnDefault;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * ERD 4.22, Flyway V2: resume hints and the singleton lock root for onboarding writes.
 * No version: progress uses last-write-wins and is not a completion flag.
 * The unique profile FK enforces one progress row per profile, without a reverse association.
 *
 * <p>Mapping only at this stage. Startup initialization must add only missing rows; APIs must
 * never create them. Later writes must lock this row before profile/story/choice rows, including
 * existing profile writes. Path/query validation, monotonic intro confirmation and no-op timestamp
 * handling belong to the subsequent DTO/service integration, not automatic lifecycle callbacks.
 */
@Entity
@Table(name = "onboarding_progress", uniqueConstraints =
        @UniqueConstraint(name = "uq_onboarding_progress_profile", columnNames = "creator_profile_id"))
public class OnboardingProgress {
    public static final long SINGLETON_ID = 1L;

    @Id
    @Column(name = "onboarding_progress_id", nullable = false, updatable = false)
    private Long onboardingProgressId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "creator_profile_id", nullable = false, updatable = false,
            foreignKey = @ForeignKey(name = "fk_onboarding_progress_profile"))
    private CreatorProfile creatorProfile;

    @Column(name = "last_question_path", length = 300)
    private String lastQuestionPath;

    @Column(name = "about_position", length = 100)
    private String aboutPosition;

    @Column(name = "start_position", length = 100)
    private String startPosition;

    @Column(name = "brand_position", length = 100)
    private String brandPosition;

    @Column(name = "design_position", length = 100)
    private String designPosition;

    @JdbcTypeCode(SqlTypes.TINYINT)
    @ColumnDefault("FALSE")
    @Column(name = "brand_intro_seen", nullable = false, columnDefinition = "BOOLEAN")
    private boolean brandIntroSeen;

    @JdbcTypeCode(SqlTypes.TIMESTAMP)
    @Column(name = "position_updated_at", columnDefinition = "DATETIME(6)")
    private Instant positionUpdatedAt;

    @JdbcTypeCode(SqlTypes.TIMESTAMP)
    @Column(name = "created_at", nullable = false, updatable = false, columnDefinition = "DATETIME(6)")
    private Instant createdAt;

    @JdbcTypeCode(SqlTypes.TIMESTAMP)
    @Column(name = "updated_at", nullable = false, columnDefinition = "DATETIME(6)")
    private Instant updatedAt;

    protected OnboardingProgress() {
        // JPA only; initialization is implemented in a later repository/service stage.
    }

    public Long getOnboardingProgressId() { return onboardingProgressId; }
    public CreatorProfile getCreatorProfile() { return creatorProfile; }
    public String getLastQuestionPath() { return lastQuestionPath; }
    public String getAboutPosition() { return aboutPosition; }
    public String getStartPosition() { return startPosition; }
    public String getBrandPosition() { return brandPosition; }
    public String getDesignPosition() { return designPosition; }
    public boolean isBrandIntroSeen() { return brandIntroSeen; }
    public Instant getPositionUpdatedAt() { return positionUpdatedAt; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
