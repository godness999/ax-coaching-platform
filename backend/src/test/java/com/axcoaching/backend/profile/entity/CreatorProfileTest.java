package com.axcoaching.backend.profile.entity;

import java.time.Instant;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

/** DB-free entity rules only. Persistence, CHECK, validate and locking need the isolated MySQL tests. */
class CreatorProfileTest {
    private static final CreatorProfileContent EMPTY =
            new CreatorProfileContent(null, null, null, null, null, null, null, null, null, null, null);

    private static CreatorProfileContent named(String name) {
        return new CreatorProfileContent(name, null, null, null, null, null, null, null, null, null, null);
    }

    @Test void identicalContentIsNoOpAndKeepsUpdatedAt() {
        var profile = new CreatorProfile();
        assertThat(profile.changeContent(EMPTY, Instant.parse("2026-11-23T00:00:00Z"))).isFalse();
        assertThat(profile.getUpdatedAt()).isNull();

        Instant first = Instant.parse("2026-11-23T01:02:03.123456Z");
        assertThat(profile.changeContent(named(" 유기 "), first)).isTrue();
        assertThat(profile.changeContent(named(" 유기 "), Instant.parse("2026-11-24T00:00:00Z"))).isFalse();
        assertThat(profile.getUpdatedAt()).isEqualTo(first);
        assertThat(profile.getCreatorName()).as("entity does not trim").isEqualTo(" 유기 ");
    }

    @Test void nullClearsAndEmptyStringIsNotTreatedAsNull() {
        var profile = new CreatorProfile();
        profile.changeContent(named("유기"), Instant.parse("2026-11-23T00:00:00Z"));
        assertThat(profile.changeContent(EMPTY, Instant.parse("2026-11-23T00:00:01Z"))).isTrue();
        assertThat(profile.content()).isEqualTo(EMPTY);
        assertThat(profile.changeContent(named(""), Instant.parse("2026-11-23T00:00:02Z")))
                .as("blank-to-null is a service rule; the entity stores what it is given").isTrue();
    }

    @Test void updatedAtIsTruncatedToMicroseconds() {
        var profile = new CreatorProfile();
        profile.changeContent(named("유기"), Instant.parse("2026-11-23T01:02:03.123456789Z"));
        assertThat(profile.getUpdatedAt()).isEqualTo(Instant.parse("2026-11-23T01:02:03.123456Z"));
        assertThat(CreatorProfile.storagePrecision(Instant.parse("2026-11-23T01:02:03.999999999Z")))
                .as("truncation, not rounding").isEqualTo(Instant.parse("2026-11-23T01:02:03.999999Z"));
    }
}
