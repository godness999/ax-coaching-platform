package com.axcoaching.backend.onboarding.repository;

/** The item and bundle number a generation job produced (projection, not an API DTO). */
public record JobBundle(Long choiceItemId, Integer generationNo) {}
