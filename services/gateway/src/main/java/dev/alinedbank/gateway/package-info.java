/**
 * The BFF: signs customers in with Keycloak, keeps their tokens in a server-side session, and
 * forwards {@code /api/v1} to the services with the customer's access token. The browser only ever
 * holds a session cookie and a CSRF cookie.
 */
@NullMarked
package dev.alinedbank.gateway;

import org.jspecify.annotations.NullMarked;
