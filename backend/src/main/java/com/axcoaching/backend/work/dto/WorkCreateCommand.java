package com.axcoaching.backend.work.dto;

import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.work.entity.WorkProject;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/** Validated and normalized D-WK-02 values (title already blank → null). */
public record WorkCreateCommand(WorkProject.WorkType workType, Long productId, String title) {
    public WorkCreateCommand {
        Objects.requireNonNull(workType, "workType");
    }

    /**
     * The {@code body} of the D-WK-02 request hash (API 3.6): {@code {workType, productId, title}} with all
     * three keys, omitted values as null, the product ID as its decimal string and the normalized title.
     * The service wraps it with method and path and hashes it with {@code CanonicalJson}.
     */
    public Map<String, Object> requestHashBody() {
        Map<String, Object> body = new HashMap<>();
        body.put("workType", workType.name());
        body.put("productId", productId == null ? null : DecimalStrings.id(productId));
        body.put("title", title);
        return body;
    }
}
