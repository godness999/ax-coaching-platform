package com.axcoaching.backend.onboarding.repository;

import com.axcoaching.backend.onboarding.entity.ChoiceCandidate;

/**
 * One candidate of an item's current bundle with its item ID (projection, not an API DTO), so D-ON-01 can
 * group all current bundles from one query without touching the lazy {@code choiceItem} association.
 */
public record ItemCandidate(Long choiceItemId, ChoiceCandidate candidate) {}
