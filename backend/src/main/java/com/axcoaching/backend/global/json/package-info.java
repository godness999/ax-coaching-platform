/**
 * API.md 3.1/3.4 foundation for the first profile endpoints.
 * Request DTOs declare only writable fields; use separate response DTOs, not entities.
 * ID/version/money wire fields are String, converted explicitly with DecimalStrings.
 * Integer fields (including result revision numbers) remain Integer, not decimal strings.
 * PATCH DTO fields start as PatchValue.absent(); annotated setters assign supplied(value).
 * Do not use records with nullable components alone to represent PATCH presence.
 * Services check required expectedVersion, empty patches, nullable rules and merged state.
 * Response DTOs include nullable fields; success data/meta wrapping is global.response.ApiSuccess.
 * Server timestamps are wire Strings formatted by UtcTimestamps (UTC, six fractional digits).
 * No profile business implementation or persistence behavior is provided by this package.
 */
package com.axcoaching.backend.global.json;
