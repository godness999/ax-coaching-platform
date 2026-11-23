package com.axcoaching.backend.work.dto;

import com.axcoaching.backend.global.json.PatchValue;
import com.axcoaching.backend.work.entity.WorkProject;

/**
 * Validated D-WK-04 values (texts already blank → null, step within 0~3, product ID parsed). The service
 * locks the row and checks {@code expectedVersion} before merging, then validates the merged product
 * reference and, when the step advances, the earlier steps against the merged state (API 6.8, 8.8).
 */
public record WorkPatchCommand(
        long expectedVersion,
        PatchValue<String> title,
        PatchValue<Long> productId,
        PatchValue<String> context,
        PatchValue<String> concept,
        PatchValue<Integer> step) {

    /** Omitted keeps the stored value; a supplied null clears a nullable field. */
    public WorkProject.Draft mergeInto(WorkProject.Draft current) {
        return new WorkProject.Draft(
                title.orExisting(current.title()),
                productId.orExisting(current.productId()),
                context.orExisting(current.context()),
                concept.orExisting(current.concept()),
                step.orExisting(current.step()));
    }
}
