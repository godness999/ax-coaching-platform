package com.axcoaching.backend.onboarding.service;

import java.util.Map;

/**
 * One generated candidate before validation and storage. {@code attributes} is the DESIGN display
 * structure (ERD 4.25) as plain values (String, Integer, List, Map), null for DIRECTION/BRAND.
 */
public record GeneratedCandidate(String title, String summary, String text, String reason, String evidence,
                                 Map<String, Object> attributes) {}
