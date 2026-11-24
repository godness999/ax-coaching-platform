package com.axcoaching.backend.writing.service;

import com.axcoaching.backend.global.response.PageResponse;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import com.axcoaching.backend.writing.dto.ResultListQuery;
import com.axcoaching.backend.writing.dto.ResultVersionResponse;
import com.axcoaching.backend.writing.repository.ContentRevisionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * D-RS-01 (API 6.9, ERD 8.9): the confirmed versions of profile 1's onboarding result documents, every past
 * version included, {@code confirmedAt ASC, resultId ASC}, optionally filtered by list category and source.
 * Read-only; work drafts and product texts never appear. An empty result is a normal empty page (200), a
 * database failure propagates as 5xx (never an empty list).
 */
@Service
public class ResultQueryService {
    private final ContentRevisionRepository revisions;

    public ResultQueryService(ContentRevisionRepository revisions) {
        this.revisions = revisions;
    }

    @Transactional(readOnly = true)
    public PageResponse<ResultVersionResponse> list(ResultListQuery query) {
        return PageResponse.from(revisions.findResults(CreatorProfile.SINGLETON_ID, query.documentType(),
                query.resultSource(), query.pageable()), ResultVersionResponse::from);
    }
}
