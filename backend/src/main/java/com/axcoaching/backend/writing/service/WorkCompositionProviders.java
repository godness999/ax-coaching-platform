package com.axcoaching.backend.writing.service;

import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobErrorCode;
import com.axcoaching.backend.ai.service.AiJobFailure;
import com.axcoaching.backend.ai.service.AiProperties;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * 구성 제안 제공자 선택(API B15.5, 4.1): 접수 때는 설정된 제공자({@code ai.provider}, 설정이 완전할 때만), 실행 때는 작업에
 * 기록된 제공자와 프롬프트 버전. 대체 제공자는 없다(접수 503 AI_NOT_CONFIGURED, 실행 PROVIDER_UNAVAILABLE).
 */
@Component
class WorkCompositionProviders {
    private final List<WorkCompositionProvider> providers;
    private final AiProperties properties;

    WorkCompositionProviders(List<WorkCompositionProvider> providers, AiProperties properties) {
        this.providers = List.copyOf(providers);
        this.properties = properties;
    }

    Optional<WorkCompositionProvider> current() {
        if (!properties.providerConfigured()) return Optional.empty();
        return byName(properties.getProvider());
    }

    WorkCompositionProvider forJob(AiJob job) {
        WorkCompositionProvider provider = byName(job.getProvider()).orElseThrow(() ->
                new AiJobFailure(AiJobErrorCode.PROVIDER_UNAVAILABLE, "구성 제안 기능이 설정되지 않았어요."));
        if (!provider.promptVersion().equals(job.getPromptVersion())) {
            throw new AiJobFailure(AiJobErrorCode.PROVIDER_UNAVAILABLE, "구성 제안 방식이 바뀌었어요. 다시 시도해 주세요.");
        }
        return provider;
    }

    private Optional<WorkCompositionProvider> byName(String name) {
        if (name == null) return Optional.empty();
        return providers.stream().filter(p -> p.provider().equals(name)).findFirst();
    }
}
