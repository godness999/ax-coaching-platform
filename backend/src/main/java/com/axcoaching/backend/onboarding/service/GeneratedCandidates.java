package com.axcoaching.backend.onboarding.service;

import com.axcoaching.backend.ai.service.AiJobUsage;
import java.util.List;
import java.util.Objects;

/** A provider's candidates for one job (validated before {@code apply}) and its reported token counts. */
public record GeneratedCandidates(List<GeneratedCandidate> candidates, AiJobUsage usage) {
    public GeneratedCandidates {
        candidates = List.copyOf(candidates);
        usage = Objects.requireNonNullElse(usage, AiJobUsage.NONE);
    }
}
