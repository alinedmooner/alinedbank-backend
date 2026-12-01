/**
 * Security every service shares, applied by {@link
 * dev.alinedbank.platform.security.PlatformSecurityAutoConfiguration}.
 *
 * <p>Each service is an OAuth 2.1 resource server: it accepts only RS256 tokens from the issuer and
 * for the audience configured under {@code spring.security.oauth2.resourceserver.jwt}, keeps no
 * session, and answers authentication and authorization failures with the same problem details as
 * every other error. Controllers receive the caller as a {@link
 * dev.alinedbank.platform.security.CurrentPrincipal}; calls to other services carry a
 * client-credentials token through {@link dev.alinedbank.platform.security.ServiceRestClients}.
 */
@NullMarked
package dev.alinedbank.platform.security;

import org.jspecify.annotations.NullMarked;
