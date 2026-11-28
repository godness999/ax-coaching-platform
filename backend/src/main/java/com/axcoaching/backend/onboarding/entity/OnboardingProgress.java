package com.axcoaching.backend.onboarding.entity;

import com.axcoaching.backend.profile.entity.CreatorProfile;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.Id;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import org.hibernate.annotations.ColumnDefault;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * ERD 4.22, Flyway V2: resume hints and the singleton lock root for onboarding writes.
 * No version: progress uses last-write-wins and is not a completion flag.
 * The unique profile FK enforces one progress row per profile, without a reverse association.
 *
 * <p>Startup initialization adds only the missing row; APIs never create it. Every onboarding write
 * locks this row before profile/story/choice rows (API 8.9). Path/query format is validated by the
 * DTO; {@link #recordProgress} applies the merge, the monotonic intro flag and no-op handling
 * explicitly (no lifecycle callbacks).
 */
@Entity
@Table(name = "onboarding_progress", uniqueConstraints =
        @UniqueConstraint(name = "uq_onboarding_progress_profile", columnNames = "creator_profile_id"))
public class OnboardingProgress {
    public static final long SINGLETON_ID = 1L;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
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

    @JdbcTypeCode(SqlTypes.BOOLEAN)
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
        // JPA only; the row is inserted by server-start initialization (repository native insert).
    }

    /**
     * D-ON-02 merge. {@code null} arguments keep the stored value (the API cannot clear a path or
     * position). The intro confirmation only moves FALSE → TRUE (ERD 4.22).
     * {@code positionUpdatedAt} changes only when the path or a position changed; {@code updatedAt}
     * on any change. Nothing is touched for a no-op.
     *
     * @return false for a no-op
     */
    public boolean recordProgress(String nextPath, String nextAbout, String nextStart, String nextBrand,
                                  String nextDesign, boolean markBrandIntroSeen, Instant changedAt) {
        String path = nextPath == null ? lastQuestionPath : nextPath;
        String about = nextAbout == null ? aboutPosition : nextAbout;
        String start = nextStart == null ? startPosition : nextStart;
        String brand = nextBrand == null ? brandPosition : nextBrand;
        String design = nextDesign == null ? designPosition : nextDesign;
        boolean positionChanged = !Objects.equals(path, lastQuestionPath) || !Objects.equals(about, aboutPosition)
                || !Objects.equals(start, startPosition) || !Objects.equals(brand, brandPosition)
                || !Objects.equals(design, designPosition);
        boolean introChanged = markBrandIntroSeen && !brandIntroSeen;
        if (!positionChanged && !introChanged) return false;
        Instant stamp = Objects.requireNonNull(changedAt, "changedAt").truncatedTo(ChronoUnit.MICROS);
        if (positionChanged) {
            lastQuestionPath = path;
            aboutPosition = about;
            startPosition = start;
            brandPosition = brand;
            designPosition = design;
            positionUpdatedAt = stamp;
        }
        if (introChanged) brandIntroSeen = true;
        updatedAt = stamp;
        return true;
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
