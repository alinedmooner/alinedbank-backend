/**
 * Exceptions that domain and application code throw to report a business failure, with no
 * dependency on HTTP or Spring.
 *
 * <p>A {@link dev.alinedbank.platform.error.DomainException} carries an {@link
 * dev.alinedbank.platform.error.ErrorCategory}, which the web layer maps to a status, and a stable
 * {@code snake_case} code the front-end branches on. Only {@code dev.alinedbank.platform.web} turns
 * them into problem details, so services never build HTTP responses outside their web layer.
 */
@NullMarked
package dev.alinedbank.platform.error;

import org.jspecify.annotations.NullMarked;
