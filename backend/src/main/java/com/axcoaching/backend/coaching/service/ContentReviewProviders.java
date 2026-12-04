package com.axcoaching.backend.coaching.service;

import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobErrorCode;
import com.axcoaching.backend.ai.service.AiJobFailure;
import com.axcoaching.backend.ai.service.AiProperties;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** 새 검토의 설정 선택과 이미 접수된 검토의 제공자·버전 선택을 담당한다. */
@Component
public class ContentReviewProviders {
    private final List<ContentReviewProvider> providers;
    private final AiProperties properties;

    /** 상품 소개글 검토에 등록된 제공자와 서버의 AI 설정을 받는다. */
    ContentReviewProviders(List<ContentReviewProvider> providers, AiProperties properties) {
        this.providers = List.copyOf(providers);
        this.properties = properties;
    }

    /** 신규 접수 후보. 빈 값이면 접수에서 AI_NOT_CONFIGURED로 처리할 수 있다. */
    public Optional<ContentReviewProvider> current() {
        String configured = properties.getProvider();
        if (!properties.providerConfigured()
                || (AiJob.BAZE_PROVIDER.equals(configured) && !properties.getBaze().isStructuredOutput())) {
            return Optional.empty();
        }
        return byName(configured);
    }

    /** 접수에 기록한 제공자와 프롬프트 버전으로 실행할 구현을 찾는다. 해당 제공자가 실행 설정을 확인한다. */
    public ContentReviewProvider forJob(String provider, String promptVersion) {
        ContentReviewProvider selected = byName(provider).orElseThrow(() ->
                new AiJobFailure(AiJobErrorCode.PROVIDER_UNAVAILABLE, "소개글 검토 기능이 설정되지 않았어요."));
        if (!selected.promptVersion().equals(promptVersion)) {
            throw new AiJobFailure(AiJobErrorCode.PROVIDER_UNAVAILABLE, "소개글 검토 방식이 바뀌었어요. 다시 시도해 주세요.");
        }
        return selected;
    }

    /** 요청한 이름이 실제 검토 제공자와 정확히 일치하는 경우에만 선택한다. */
    private Optional<ContentReviewProvider> byName(String name) {
        return providers.stream().filter(candidate -> candidate.provider().equals(name)).findFirst();
    }
}
