package com.axcoaching.backend.profile.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * ERD 4.1 creator_profile: the single creator/workshop profile (fixed ID 1), not a user account.
 * Schema is owned by Flyway V1; this mapping must pass ddl-auto=validate against it.
 *
 * <p>No public constructor: the ID=1 row is inserted only by the server-start initializer
 * (API 9.1), never by read/write APIs. {@code version} is the optimistic-lock version; Hibernate
 * increments it on flush only when a column actually changed, so a no-op leaves it untouched.
 * The service must compare {@code expectedVersion} before calling {@link #changeContent}
 * (API 3.5: version check precedes no-op).
 *
 * <p>Timestamps are stored at microsecond precision (DATETIME(6)); values are truncated here so
 * the in-memory value equals what the column can hold. Wire formatting is a DTO concern.
 */
@Entity
@Table(name = "creator_profile")
public class CreatorProfile {

    public static final long SINGLETON_ID = 1L;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "creator_profile_id", nullable = false, updatable = false)
    private Long creatorProfileId;

    @Column(name = "creator_name", length = 100)
    private String creatorName;

    @Column(name = "work_field", length = 200)
    private String workField;

    @Column(name = "representative_works", columnDefinition = "TEXT")
    private String representativeWorks;

    @Column(name = "production_method", columnDefinition = "TEXT")
    private String productionMethod;

    @Column(name = "workshop_name", length = 150)
    private String workshopName;

    @JdbcTypeCode(SqlTypes.SMALLINT)
    @Column(name = "activity_years")
    private Integer activityYears;

    @Column(name = "region", length = 150)
    private String region;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "region_code", length = 1)
    private String regionCode;

    @Column(name = "reference_link", length = 500)
    private String referenceLink;

    @Column(name = "career_description", columnDefinition = "TEXT")
    private String careerDescription;

    @Column(name = "introduction", columnDefinition = "TEXT")
    private String introduction;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    @JdbcTypeCode(SqlTypes.TIMESTAMP)
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @JdbcTypeCode(SqlTypes.TIMESTAMP)
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected CreatorProfile() {
        // JPA only.
    }

    public static CreatorProfile empty(Instant now) {
        CreatorProfile profile = new CreatorProfile();
        profile.createdAt = storagePrecision(now);
        profile.updatedAt = profile.createdAt;
        return profile;
    }

    /** Truncates to the DATETIME(6) precision so stored and re-read values are identical. */
    public static Instant storagePrecision(Instant instant) {
        return Objects.requireNonNull(instant, "instant").truncatedTo(ChronoUnit.MICROS);
    }

    public CreatorProfileContent content() {
        return new CreatorProfileContent(creatorName, workField, representativeWorks, productionMethod,
                workshopName, activityYears, region, regionCode, referenceLink, careerDescription, introduction);
    }

    /**
     * Replaces all editable values with the already-merged, validated content.
     *
     * @return false for a no-op (nothing written, updatedAt and version unchanged); true otherwise
     */
    public boolean changeContent(CreatorProfileContent next, Instant changedAt) {
        Objects.requireNonNull(next, "next");
        if (next.equals(content())) {
            return false;
        }
        Instant stamp = storagePrecision(changedAt);
        creatorName = next.creatorName();
        workField = next.workField();
        representativeWorks = next.representativeWorks();
        productionMethod = next.productionMethod();
        workshopName = next.workshopName();
        activityYears = next.activityYears();
        region = next.region();
        regionCode = next.regionCode();
        referenceLink = next.referenceLink();
        careerDescription = next.careerDescription();
        introduction = next.introduction();
        updatedAt = stamp;
        return true;
    }

    public Long getCreatorProfileId() { return creatorProfileId; }
    public String getCreatorName() { return creatorName; }
    public String getWorkField() { return workField; }
    public String getRepresentativeWorks() { return representativeWorks; }
    public String getProductionMethod() { return productionMethod; }
    public String getWorkshopName() { return workshopName; }
    public Integer getActivityYears() { return activityYears; }
    public String getRegion() { return region; }
    public String getRegionCode() { return regionCode; }
    public String getReferenceLink() { return referenceLink; }
    public String getCareerDescription() { return careerDescription; }
    public String getIntroduction() { return introduction; }
    public Long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
