package com.axcoaching.backend.onboarding.service;

import com.axcoaching.backend.onboarding.repository.ChoiceItemRepository;
import com.axcoaching.backend.onboarding.repository.OnboardingCheckpointRepository;
import com.axcoaching.backend.onboarding.repository.OnboardingProgressRepository;
import com.axcoaching.backend.onboarding.repository.StoryAnswerRepository;
import java.time.Instant;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SignupOnboardingInitializer {
    private final OnboardingProgressRepository progress;
    private final StoryAnswerRepository answers;
    private final ChoiceItemRepository choices;
    private final OnboardingCheckpointRepository checkpoints;

    public SignupOnboardingInitializer(OnboardingProgressRepository progress, StoryAnswerRepository answers,
                                       ChoiceItemRepository choices, OnboardingCheckpointRepository checkpoints) {
        this.progress = progress;
        this.answers = answers;
        this.choices = choices;
        this.checkpoints = checkpoints;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void initialize(long profileId, Instant now) {
        if (progress.insertForSignup(profileId, now) != 1
                || answers.insertInitialRowsIfAbsentAt(profileId, now) != 5
                || choices.insertInitialRowsIfAbsentAt(profileId, now) != 13
                || checkpoints.insertInitialRowsIfAbsentAt(profileId, now) != 5) {
            throw new IllegalStateException("Incomplete onboarding initialization");
        }
    }
}
