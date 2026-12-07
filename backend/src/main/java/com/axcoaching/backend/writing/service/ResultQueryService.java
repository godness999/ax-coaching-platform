package com.axcoaching.backend.writing.service;

import com.axcoaching.backend.global.response.PageResponse;
import com.axcoaching.backend.profile.entity.CreatorProfile;
import com.axcoaching.backend.writing.dto.ResultHeadResponse;
import com.axcoaching.backend.writing.dto.ResultListQuery;
import com.axcoaching.backend.writing.dto.ResultVersionResponse;
import com.axcoaching.backend.writing.repository.ContentDocumentRepository;
import com.axcoaching.backend.writing.repository.ContentRevisionRepository;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * D-RS-01 (API 6.9, ERD 8.9): the confirmed versions of the profile's result documents (onboarding results and, since W2-7, product descriptions), every past
 * version included, {@code confirmedAt ASC, resultId ASC}, optionally filtered by list category and source.
 * Read-only; work drafts and unconfirmed texts never appear. An empty result is a normal empty page (200), a
 * database failure propagates as 5xx (never an empty list).
 */
@Service
public class ResultQueryService {
    private final ContentRevisionRepository revisions;
    private final ContentDocumentRepository documents;

    public ResultQueryService(ContentRevisionRepository revisions, ContentDocumentRepository documents) {
        this.revisions = revisions;
        this.documents = documents;
    }

    /**
     * D-ON-01 {@code resultHeads} (API 7.1): the latest confirmed version of each onboarding result document that
     * has a record, in source code order; [] when nothing was recorded yet. Read-only, no locks; joins the caller's
     * read snapshot when called inside one (the D-ON-01 query), so the heads match the rest of the response.
     */
    @Transactional(readOnly = true)
    public List<ResultHeadResponse> heads(long profileId) {
        return documents.findResultHeads(profileId).stream().map(ResultHeadResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public PageResponse<ResultVersionResponse> list(long profileId, ResultListQuery query) {
        return PageResponse.from(revisions.findResults(profileId, query.documentType(),
                query.resultSource(), query.pageable()), ResultVersionResponse::from);
    }
}
