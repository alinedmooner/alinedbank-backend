/**
 * The HTTP conventions every service shares, applied by {@link
 * dev.alinedbank.platform.web.PlatformWebAutoConfiguration} as soon as a service depends on this
 * module.
 *
 * <p>Errors leave as RFC 9457 problem details with the fields of the front-end's {@code
 * contracts/conventions.md} ({@code type}, {@code title}, {@code status}, {@code detail}, {@code
 * code}, {@code traceId}, {@code errors[]}), localized by {@code Accept-Language}. Lists use cursor
 * pagination (see {@link dev.alinedbank.platform.web.pagination}).
 */
@NullMarked
package dev.alinedbank.platform.web;

import org.jspecify.annotations.NullMarked;
