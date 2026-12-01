package dev.alinedbank.platform.error;

/**
 * What kind of failure a {@link DomainException} reports. The web layer maps each category to one
 * HTTP status; nothing else in a service needs to know the status.
 */
public enum ErrorCategory {
  /** The request cannot be understood: a malformed parameter or cursor (400). */
  BAD_REQUEST,
  /** The caller is not authenticated: no token, or an invalid or expired one (401). */
  UNAUTHENTICATED,
  /** The caller may not do this, or must authenticate again first (403). */
  FORBIDDEN,
  /** The resource does not exist or does not belong to the caller (404). */
  NOT_FOUND,
  /** The resource is in a state that does not allow this, or a key was reused (409). */
  CONFLICT,
  /** The request is well formed but breaks a business rule (422). */
  UNPROCESSABLE,
  /** A dependency did not answer; the caller may retry later (503). */
  UNAVAILABLE
}
