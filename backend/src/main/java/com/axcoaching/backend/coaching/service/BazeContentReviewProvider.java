package com.axcoaching.backend.coaching.service;

import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobErrorCode;
import com.axcoaching.backend.ai.service.AiJobFailure;
import com.axcoaching.backend.ai.service.AiProperties;
import com.axcoaching.backend.ai.service.BazeChatClient;
import org.springframework.stereotype.Component;

/** 접수 때 고정한 모델과 원문으로 BAZE에 한 번 요청하고 공통 검증을 통과한 검토와 사용량을 반환한다. */
@Component
class BazeContentReviewProvider implements ContentReviewProvider {
    private final BazeChatClient client;
    private final AiProperties properties;

    /** W1과 공통으로 쓰는 통신 클라이언트와 서버 설정을 주입한다. */
    BazeContentReviewProvider(BazeChatClient client, AiProperties properties) {
        this.client = client;
        this.properties = properties;
    }

    /** 신규 작업에 저장할 BAZE 제공자 식별자. */
    @Override
    public String provider() { return AiJob.BAZE_PROVIDER; }

    /** 신규 작업에 저장하고, 실행 전 다시 대조할 검토 프롬프트 버전. */
    @Override
    public String promptVersion() { return BazeContentReviewPrompts.PROMPT_VERSION; }

    /** 새 검토 작업의 접수용 모델을 현재 설정에서 읽는다. */
    @Override
    public String currentModelName() { return properties.getBaze().getModel(); }

    /** W2는 엄격 구조화 출력을 필수로 하며 모델 이름은 접수 때 전달한 값을 그대로 사용한다. */
    @Override
    public Result review(ContentReviewSnapshot snapshot, String modelName) {
        if (!properties.getBaze().isStructuredOutput() || modelName == null || modelName.isBlank()) {
            throw new AiJobFailure(AiJobErrorCode.PROVIDER_UNAVAILABLE, "소개글 검토 기능이 설정되지 않았어요.");
        }
        var request = new BazeChatClient.Request(modelName, BazeContentReviewPrompts.SYSTEM,
                BazeContentReviewPrompts.user(snapshot), BazeContentReviewPrompts.SCHEMA_NAME,
                BazeContentReviewPrompts.SCHEMA);
        var response = client.complete(request);
        return new Result(ValidatedContentReview.validateJson(snapshot, response.content()), response.usage());
    }
}
