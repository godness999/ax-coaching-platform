package com.axcoaching.backend.onboarding.service;

import com.axcoaching.backend.onboarding.dto.OnboardingProgressResponse;
import com.axcoaching.backend.onboarding.dto.ProgressUpdateCommand;
import com.axcoaching.backend.onboarding.entity.OnboardingProgress;
import com.axcoaching.backend.onboarding.repository.OnboardingProgressRepository;
import com.axcoaching.backend.onboarding.repository.StoryAnswerRepository;
import java.time.Clock;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * D-ON-02 (API 6.1) and the onboarding part of server-start initialization (API 9.1 unit 4).
 *
 * <p>Progress is a resume hint, not business data: no version, last write wins (API 3.5 exception),
 * the server neither interprets the path nor uses it for completion. Format rules are applied by
 * {@code ProgressUpdateRequest} before this service is called.
 */
@Service
public class OnboardingProgressService {
    private final OnboardingProgressRepository progress;
    private final StoryAnswerRepository answers;
    private final Clock clock;

    public OnboardingProgressService(OnboardingProgressRepository progress, StoryAnswerRepository answers,
                                     Clock clock) {
        this.progress = progress;
        this.answers = answers;
        this.clock = clock;
    }

    /**
     * D-ON-02. Order: root lock (503 if missing) → merge (omitted keys kept, intro only FALSE→TRUE)
     * → no-op check (nothing written, timestamps kept) → flush → response. The response is built
     * before commit and must be sent only after this method returns.
     */
    @Transactional
    public OnboardingProgressResponse update(long profileId, ProgressUpdateCommand command) {
        OnboardingProgress root = OnboardingRoot.lock(profileId, progress);
        var positions = command.positions();
        boolean changed = root.recordProgress(
                command.lastQuestionPath().present() ? command.lastQuestionPath().value() : null,
                positions.get("ABOUT"), positions.get("START"), positions.get("BRAND"), positions.get("DESIGN"),
                command.brandIntroSeen().present() && Boolean.TRUE.equals(command.brandIntroSeen().value()),
                clock.instant());
        if (changed) progress.flush();
        return OnboardingProgressResponse.from(root);
    }

    /**
     * Server-start only: adds the missing root (ID=1) and five story answers in one transaction;
     * existing rows and input are never overwritten. creator_profile ID=1 must already exist (FK),
     * see {@link OnboardingInitializer}.
     */
    @Transactional
    public void ensureInitialRows() {
        var now = clock.instant();
        progress.insertInitialRowIfAbsent(now);
        answers.insertInitialRowsIfAbsent(now);
    }
}
