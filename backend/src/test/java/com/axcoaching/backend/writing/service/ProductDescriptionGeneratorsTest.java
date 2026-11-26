package com.axcoaching.backend.writing.service;

import static com.axcoaching.backend.writing.service.ProductDescriptionGenerationFixtures.inputs;
import static com.axcoaching.backend.writing.service.ProductDescriptionGenerationFixtures.job;
import static com.axcoaching.backend.writing.service.ProductDescriptionGenerationFixtures.minimal;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.axcoaching.backend.ai.entity.AiJob;
import com.axcoaching.backend.ai.entity.AiJobErrorCode;
import com.axcoaching.backend.ai.entity.AiJobPurpose;
import com.axcoaching.backend.ai.service.AiJobFailure;
import com.axcoaching.backend.ai.service.AiJobUsage;
import com.axcoaching.backend.ai.service.AiProperties;
import com.axcoaching.backend.ai.service.BazeChatClient;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Generator selection and the shared final check (API B13.5 "제공자", 4.1): the configured generator at acceptance,
 * the job's recorded generator/template/model at execution, no fallback, the snapshot (not current data) as the only
 * input, and {@link ProductDescriptionOutputRules} applied to every generator's output. No network: the BAZE client
 * is a Mockito double.
 */
class ProductDescriptionGeneratorsTest {
    private AiProperties properties;
    private BazeChatClient client;
    private MockProductDescriptionGenerator mockGenerator;
    private BazeProductDescriptionGenerator bazeGenerator;
    private ProductDescriptionGenerators generators;

    @BeforeEach void setUp() {
        properties = new AiProperties();
        properties.setProvider("mock");
        client = mock(BazeChatClient.class);
        mockGenerator = new MockProductDescriptionGenerator(properties);
        bazeGenerator = new BazeProductDescriptionGenerator(client, properties);
        generators = new ProductDescriptionGenerators(List.of(mockGenerator, bazeGenerator), properties);
    }

    private AiJobFailure failure(AiJob job) {
        Throwable thrown = catchThrowable(() -> generators.generate(job));
        assertThat(thrown).isInstanceOf(AiJobFailure.class);
        return (AiJobFailure) thrown;
    }

    @Test void acceptanceUsesTheConfiguredGeneratorOnly() {
        assertThat(generators.current()).containsSame(mockGenerator);

        properties.setProvider("baze");   // no key, no model: not configured
        assertThat(generators.current()).isEmpty();
        properties.getBaze().setApiKey("k");
        properties.getBaze().setModel("model-a");
        assertThat(generators.current()).containsSame(bazeGenerator);
        assertThat(generators.current().orElseThrow().currentModelName()).isEqualTo("model-a");
        assertThat(generators.current().orElseThrow().promptVersion()).isEqualTo("product-description-baze-v1");

        properties.setProvider("other");
        assertThat(generators.current()).isEmpty();
        properties.setProvider(null);
        assertThat(generators.current()).isEmpty();
    }

    @Test void mockJobIsGeneratedFromItsSnapshotAndValidated() {
        AiJob job = job(inputs(), "mock", "product-description-template-v1", "depth-template-v1");
        GeneratedProductDescription draft = generators.generate(job);
        assertThat(draft).isEqualTo(MockProductDescriptionGenerator.compose(inputs()));
        assertThat(draft.usage()).isEqualTo(AiJobUsage.NONE);
        assertThat(job.isSimulated()).isTrue();
        verify(client, never()).complete(any());
    }

    @Test void executionUsesTheJobsProviderAndModelWhateverIsConfiguredNow() {
        properties.setProvider("mock");                       // changed after the BAZE job was accepted
        properties.getBaze().setModel("model-configured-now");
        when(client.complete(any())).thenReturn(new BazeChatClient.Response(
                "{\"title\":\"유기 반상기\",\"body\":\"놋쇠 반상기입니다.\"}", new AiJobUsage(10L, 5L)));

        GeneratedProductDescription draft = generators.generate(job(inputs(), "baze", "product-description-baze-v1", "job-model"));

        assertThat(draft.usage()).isEqualTo(new AiJobUsage(10L, 5L));
        var request = org.mockito.ArgumentCaptor.forClass(BazeChatClient.Request.class);
        verify(client).complete(request.capture());
        assertThat(request.getValue().model()).isEqualTo("job-model");
        assertThat(request.getValue().userPrompt()).isEqualTo(BazeProductDescriptionPrompts.user(inputs()));

        properties.setProvider("baze");                       // and the other way round
        assertThat(generators.generate(job(minimal(), "mock", "product-description-template-v1", "depth-template-v1")))
                .isEqualTo(MockProductDescriptionGenerator.compose(minimal()));
    }

    @Test void unknownProviderOrOtherTemplateIsProviderUnavailable() {
        AiJobFailure unknown = failure(job(inputs(), "other", "product-description-template-v1", "x"));
        assertThat(unknown.code()).isEqualTo(AiJobErrorCode.PROVIDER_UNAVAILABLE);

        // the onboarding templates are not product description templates
        assertThat(failure(job(inputs(), "mock", "depth-template-v1", "depth-template-v1")).code())
                .isEqualTo(AiJobErrorCode.PROVIDER_UNAVAILABLE);
        assertThat(failure(job(inputs(), "baze", "depth-choice-baze-v1", "job-model")).code())
                .isEqualTo(AiJobErrorCode.PROVIDER_UNAVAILABLE);
        AiJobFailure older = failure(job(inputs(), "baze", "product-description-baze-v0", "job-model"));
        assertThat(older.code()).isEqualTo(AiJobErrorCode.PROVIDER_UNAVAILABLE);
        assertThat(older.getMessage()).isEqualTo("소개글 준비 방식이 바뀌었어요. 다시 시도해 주세요.");
        verify(client, never()).complete(any());
    }

    @Test void providerFailureIsReturnedAsIsWithoutMockFallback() {
        when(client.complete(any())).thenThrow(new AiJobFailure(AiJobErrorCode.PROVIDER_UNAVAILABLE, "AI 서비스에 연결하지 못했어요."));
        ProductDescriptionGenerator spyMock = mock(ProductDescriptionGenerator.class);
        when(spyMock.provider()).thenReturn("mock");
        var withSpy = new ProductDescriptionGenerators(List.of(spyMock, bazeGenerator), properties);

        Throwable thrown = catchThrowable(() -> withSpy.generate(job(inputs(), "baze", "product-description-baze-v1", "m")));
        assertThat(((AiJobFailure) thrown).code()).isEqualTo(AiJobErrorCode.PROVIDER_UNAVAILABLE);
        verify(spyMock, never()).generate(any(), any());
        verify(client).complete(any());
    }

    @Test void everyGeneratorsOutputPassesTheSharedFinalRules() {
        ProductDescriptionGenerator fake = mock(ProductDescriptionGenerator.class);
        when(fake.provider()).thenReturn("mock");
        when(fake.promptVersion()).thenReturn("product-description-template-v1");
        when(fake.generate(any(), any())).thenReturn(
                new GeneratedProductDescription("유기 반상기", "인증받은 반상기입니다.", AiJobUsage.NONE));
        var withFake = new ProductDescriptionGenerators(List.of(fake), properties);

        Throwable thrown = catchThrowable(() -> withFake.generate(
                job(inputs(), "mock", "product-description-template-v1", "depth-template-v1")));
        assertThat(((AiJobFailure) thrown).code()).isEqualTo(AiJobErrorCode.INVALID_AI_OUTPUT);

        when(client.complete(any())).thenReturn(new BazeChatClient.Response(
                "{\"title\":\"유기 반상기\",\"body\":\"" + "가".repeat(3_001) + "\"}", new AiJobUsage(1L, 1L)));
        assertThat(failure(job(inputs(), "baze", "product-description-baze-v1", "m")).code())
                .isEqualTo(AiJobErrorCode.INVALID_AI_OUTPUT);
    }

    @Test void bazeJobWithoutModelIsProviderUnavailable() {
        AiJob job = job(inputs(), "baze", "product-description-baze-v1", "m");
        ReflectionTestUtils.setField(job, "modelName", " ");
        assertThat(failure(job).code()).isEqualTo(AiJobErrorCode.PROVIDER_UNAVAILABLE);
        verify(client, never()).complete(any());
    }

    @Test void otherPurposeOrUnreadableSnapshotIsAServerDefect() {
        AiJob other = job(inputs(), "mock", "product-description-template-v1", "depth-template-v1");
        ReflectionTestUtils.setField(other, "purpose", AiJobPurpose.ONBOARDING_DIRECTION);
        assertThatIllegalStateException().isThrownBy(() -> generators.generate(other));

        AiJob broken = job(inputs(), "mock", "product-description-template-v1", "depth-template-v1");
        ReflectionTestUtils.setField(broken, "inputSnapshot", "{\"schemaVersion\":2}");
        assertThatIllegalStateException().isThrownBy(() -> generators.generate(broken));
    }
}
