package com.axcoaching.backend.ai.service;

import com.axcoaching.backend.ai.entity.AiJobPurpose;
import java.util.List;
import org.springframework.stereotype.Component;

/** Finds the single {@link AiJobTarget} that owns a purpose. A purpose without exactly one owner is a bug. */
@Component
public class AiJobTargets {
    private final List<AiJobTarget<?>> targets;

    public AiJobTargets(List<AiJobTarget<?>> targets) {
        this.targets = List.copyOf(targets);
    }

    @SuppressWarnings("unchecked")
    public AiJobTarget<Object> forPurpose(AiJobPurpose purpose) {
        List<AiJobTarget<?>> matches = targets.stream().filter(t -> t.supports(purpose)).toList();
        if (matches.size() != 1) {
            throw new IllegalStateException(matches.size() + " AI job targets support " + purpose);
        }
        return (AiJobTarget<Object>) matches.getFirst();
    }
}
