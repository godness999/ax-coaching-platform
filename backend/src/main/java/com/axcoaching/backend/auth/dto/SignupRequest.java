package com.axcoaching.backend.auth.dto;

public record SignupRequest(String loginId, String password, String passwordConfirmation) {
    @Override
    public String toString() { return "SignupRequest[redacted]"; }
}
