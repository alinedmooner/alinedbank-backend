package dev.alinedbank.customer.onboarding;

/**
 * A legal document customers accept, in its current version.
 *
 * @param type {@code TERMS} or {@code PRIVACY}
 * @param version its version, for example {@code 2026-11}
 * @param url where customers read it
 */
record LegalDocument(String type, String version, String url) {}
