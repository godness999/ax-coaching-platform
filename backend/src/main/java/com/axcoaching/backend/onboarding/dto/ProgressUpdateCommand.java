package com.axcoaching.backend.onboarding.dto;

import com.axcoaching.backend.global.json.PatchValue;
import java.util.Map;

/** Only supplied position keys occur in the immutable map; omitted keys must keep stored values. */
public record ProgressUpdateCommand(PatchValue<String> lastQuestionPath,
        Map<String, String> positions, PatchValue<Boolean> brandIntroSeen) {
    public ProgressUpdateCommand { positions = Map.copyOf(positions); }
}
