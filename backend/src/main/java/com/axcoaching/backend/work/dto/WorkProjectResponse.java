package com.axcoaching.backend.work.dto;

import com.axcoaching.backend.global.json.DecimalStrings;
import com.axcoaching.backend.global.json.UtcTimestamps;
import com.axcoaching.backend.product.entity.Product;
import com.axcoaching.backend.work.entity.WorkProject;
import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * API.md 7.1 WorkProject. Every field is written, nulls included. IDs and version are decimal strings,
 * step is a JSON integer, timestamps are UTC with six fractional digits. {@code productAvailable} is derived:
 * a product is referenced and it is not archived (ERD 4.27; product rows are never deleted, FK RESTRICT).
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record WorkProjectResponse(
        String workProjectId, String workType, String title, String productId, boolean productAvailable,
        String context, String concept, String status, int step, String version, String createdAt,
        String updatedAt) {

    /**
     * The work's product must already be loaded (repository fetch, or the D-WK-02/04 product read in the
     * same transaction); this mapper performs no persistence reads of its own.
     */
    public static WorkProjectResponse from(WorkProject work) {
        Product product = work.getProduct();
        return new WorkProjectResponse(
                DecimalStrings.id(work.getWorkProjectId()),
                work.getWorkType().name(),
                work.getTitle(),
                product == null ? null : DecimalStrings.id(work.getProductId()),
                product != null && product.getArchivedAt() == null,
                work.getContext(),
                work.getConcept(),
                work.getStatus().name(),
                work.getStep(),
                DecimalStrings.version(work.getVersion()),
                UtcTimestamps.format(work.getCreatedAt()),
                UtcTimestamps.format(work.getUpdatedAt()));
    }
}
