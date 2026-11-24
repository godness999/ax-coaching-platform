package com.axcoaching.backend.onboarding.service;

import com.axcoaching.backend.global.json.CanonicalJson;
import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.global.text.BlankText;
import com.axcoaching.backend.onboarding.dto.CheckpointSection;
import com.axcoaching.backend.onboarding.entity.CheckpointStage;
import com.axcoaching.backend.onboarding.entity.StoryAnswer;
import com.axcoaching.backend.onboarding.repository.ChoiceSelection;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;

/**
 * Stage summaries: readiness (API 8.2), input signature (API 8.4, {@code signature_version = 1}) and the
 * deterministic {@code checkpoint-v1} sections, the same rules as the frontend {@code stageReady},
 * {@code checkpointSignature} and {@code buildCheckpointSections}. Pure functions of the current inputs: no
 * AI, no generated facts; missing values read "아직 적지 않으셨어요.".
 *
 * <p>The signature hash is the SHA-256 of canonical JSON {@code {stage, signatureVersion, input}}. Deliberate
 * strengthening over the frontend (API 8.4): PRODUCTS photos also carry the SHA-256 of the storage key, so a
 * replaced file with the same name changes the signature.
 */
final class CheckpointTemplates {
    static final String VERSION = "checkpoint-v1";
    static final int SIGNATURE_VERSION = 1;
    static final String MISSING = "아직 적지 않으셨어요.";

    private CheckpointTemplates() {}

    /**
     * Current inputs of one stage.
     *
     * @param signature canonical-JSON-ready signature input (lists may contain null)
     * @param sections  the checkpoint-v1 sections built from exactly these inputs
     */
    record StageInputs(CheckpointStage stage, boolean ready, Object signature, List<CheckpointSection> sections) {
        String inputHash() {
            var value = new LinkedHashMap<String, Object>();
            value.put("stage", stage.name());
            value.put("signatureVersion", SIGNATURE_VERSION);
            value.put("input", signature);
            return CanonicalJson.sha256Hex(value);
        }
    }

    // --- ABOUT -------------------------------------------------------------------------------------------

    static StageInputs about(CreatorProfile profile) {
        String name = trim(profile.getCreatorName());
        String field = trim(profile.getWorkField());
        String works = trim(profile.getRepresentativeWorks());
        String method = trim(profile.getProductionMethod());
        String workshop = trim(profile.getWorkshopName());
        String career = profile.getActivityYears() == null ? "" : profile.getActivityYears() + "년";
        String region = trim(profile.getRegion());
        String reference = trim(profile.getReferenceLink());
        boolean ready = !name.isEmpty() && !field.isEmpty();
        List<Object> signature = list(name, field, works, method, workshop, career, region, reference);
        List<CheckpointSection> sections = List.of(
                new CheckpointSection("작가님과 작업", "작가님: " + or(name) + "\n작업 분야: " + or(field)
                        + "\n주요 작품: " + or(works)),
                new CheckpointSection("재료와 활동", "재료·기법: " + or(method) + "\n작업 기간: " + or(career)),
                new CheckpointSection("공방과 작업 장소", "공방·브랜드: "
                        + (workshop.isEmpty() ? "아직 정하지 않으셨어요." : workshop)
                        + "\n작업 지역: " + or(region) + "\n작품을 볼 수 있는 곳: " + or(reference)));
        return new StageInputs(CheckpointStage.ABOUT, ready, signature, sections);
    }

    // --- START -------------------------------------------------------------------------------------------

    /** @param answers the 5 story answers in sort order; @param direction the DIRECTION selection */
    static StageInputs start(List<StoryAnswer> answers, ChoiceSelection direction) {
        if (answers.size() != 5) throw new IllegalStateException("5 story answers expected: " + answers.size());
        String directionText = direction.text();
        boolean ready = direction.approved() && !BlankText.trim(directionText).isEmpty();
        List<Object> signature = new ArrayList<>();
        List<String> lines = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            StoryAnswer answer = answers.get(i);
            signature.add(list(raw(answer.getAnswerText()), raw(answer.getDetailText()), answer.isSkipped()));
            String text = trim(answer.getAnswerText());
            String shown = answer.isSkipped() ? "나중에 답하기" : text.isEmpty() ? MISSING : i == 4 ? text + "점" : text;
            lines.add(OnboardingLabels.STORY_SUMMARY_LABELS.get(i) + ": " + shown);
        }
        signature.add(directionText);
        List<CheckpointSection> sections = List.of(
                new CheckpointSection("작가님이 들려주신 이야기", String.join("\n", lines)),
                new CheckpointSection("함께 고른 첫 방향", directionText.isEmpty() ? MISSING : directionText));
        return new StageInputs(CheckpointStage.START, ready, signature, sections);
    }

    // --- BRAND -------------------------------------------------------------------------------------------

    static StageInputs brand(List<ChoiceSelection> brand) {
        requireSize(brand, 7);
        boolean ready = brand.stream().allMatch(s -> s.approved() && BlankText.trim(s.text()).length() >= 5);
        List<Object> signature = brand.stream().map(s -> (Object) list(s.text(), s.approved())).toList();
        List<CheckpointSection> sections = List.of(
                new CheckpointSection("브랜드의 중심", brandLines(brand, 0, 1, 2)),
                new CheckpointSection("고객과 작품", brandLines(brand, 3, 4)),
                new CheckpointSection("말과 이미지의 기준", brandLines(brand, 5, 6)));
        return new StageInputs(CheckpointStage.BRAND, ready, signature, sections);
    }

    private static String brandLines(List<ChoiceSelection> brand, int... indexes) {
        return String.join("\n", Arrays.stream(indexes).mapToObj(i -> OnboardingLabels.BRAND_FRIENDLY.get(i) + " ("
                + OnboardingLabels.BRAND_LAYER_NAMES.get(i) + "): " + orRaw(brand.get(i).text())).toList());
    }

    // --- PRODUCTS ----------------------------------------------------------------------------------------

    static StageInputs products(OnboardingProducts.Snapshot snapshot) {
        OnboardingProducts.Representative p = snapshot.representative();
        Object signature = !p.exists() ? List.of() : list(DecimalStrings.id(p.productId()), p.name(), p.material(),
                p.price() == null ? null : DecimalStrings.money(p.price()), p.sizeDescription(), p.productionMethod(),
                p.description(), p.photos().stream().map(ph -> (Object) list(DecimalStrings.id(ph.productImageId()),
                        ph.originalFilename(), CanonicalJson.sha256Hex(ph.storageKey()))).toList());
        List<String> details = new ArrayList<>();
        if (p.sizeDescription() != null) details.add("크기: " + p.sizeDescription());
        if (p.productionMethod() != null) details.add("만드는 방식: " + p.productionMethod());
        if (p.description() != null) details.add("소개: " + p.description());
        int photos = p.photos().size();
        List<CheckpointSection> sections = List.of(
                new CheckpointSection("첫 상품", orNull(p.name()) + " · " + orNull(p.material()) + " · "
                        + (p.price() == null ? MISSING : won(p.price()))),
                new CheckpointSection("제작과 소개",
                        details.isEmpty() ? "상세 설명은 나중에 보태셔도 돼요." : String.join("\n", details)),
                new CheckpointSection("사진", photos + "장 등록했어요."
                        + (photos > 0 ? " 원본 사진을 기준으로 확인해 주세요." : " 사진은 나중에 올려도 돼요.")));
        return new StageInputs(CheckpointStage.PRODUCTS, snapshot.ready(), signature, sections);
    }

    /** {@code Number(price).toLocaleString('ko-KR') + '원'}: integer won with thousands separators. */
    static String won(BigDecimal price) {
        return new DecimalFormat("#,##0", DecimalFormatSymbols.getInstance(Locale.ROOT)).format(price) + "원";
    }

    // --- DESIGN ------------------------------------------------------------------------------------------

    static StageInputs design(List<ChoiceSelection> design) {
        requireSize(design, 5);
        boolean ready = design.stream().allMatch(s -> s.approved() && !BlankText.trim(s.text()).isEmpty());
        List<Object> signature = design.stream().map(s -> (Object) list(s.selectedCandidateNo(),
                s.selectedTitle() == null ? "" : s.selectedTitle(), s.text(), s.approved())).toList();
        List<String> lines = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            ChoiceSelection s = design.get(i);
            String title = s.selectedTitle() == null || s.selectedTitle().isEmpty() ? MISSING : s.selectedTitle();
            lines.add(OnboardingLabels.DESIGN_FRIENDLY.get(i) + ": " + title + "\n  " + orRaw(s.text()));
        }
        List<CheckpointSection> sections = List.of(
                new CheckpointSection("선택한 시각 기준", String.join("\n", lines)),
                new CheckpointSection("다음에 쓸 곳",
                        "정한 색과 타이포그래피, 이름 표시와 판형을 상품 소개와 게시물에 다시 사용할 수 있어요."));
        return new StageInputs(CheckpointStage.DESIGN, ready, signature, sections);
    }

    // --- helpers -----------------------------------------------------------------------------------------

    /** A list that may contain null (canonical JSON null). */
    private static List<Object> list(Object... values) {
        return Arrays.asList(values);
    }

    private static String trim(String value) {
        return value == null ? "" : BlankText.trim(value);
    }

    private static String raw(String value) {
        return value == null ? "" : value;
    }

    private static String or(String trimmed) {
        return trimmed.isEmpty() ? MISSING : trimmed;
    }

    /** JS {@code text || missing}: only the empty string is missing (whitespace stays as typed). */
    private static String orRaw(String text) {
        return text == null || text.isEmpty() ? MISSING : text;
    }

    private static String orNull(String value) {
        return value == null || value.isEmpty() ? MISSING : value;
    }

    private static void requireSize(List<ChoiceSelection> group, int size) {
        if (group.size() != size) throw new IllegalStateException(size + " items expected: " + group.size());
    }
}
