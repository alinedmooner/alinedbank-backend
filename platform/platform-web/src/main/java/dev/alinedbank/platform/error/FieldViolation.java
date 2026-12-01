package dev.alinedbank.platform.error;

/**
 * A failure on one field of a request, reported in the {@code errors[]} of problem details.
 *
 * @param field dotted path of the field in the request body or the parameter name, for example
 *     {@code creditor.iban}
 * @param code stable {@code snake_case} code the front-end can branch on, for example {@code
 *     invalid_iban}
 * @param message end-user readable message in the request's language
 */
public record FieldViolation(String field, String code, String message) {}
