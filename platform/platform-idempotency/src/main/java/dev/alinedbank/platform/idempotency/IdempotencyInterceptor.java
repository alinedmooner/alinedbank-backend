package dev.alinedbank.platform.idempotency;

import dev.alinedbank.platform.error.DomainException;
import dev.alinedbank.platform.error.ErrorCategory;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.security.Principal;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Applies the {@code Idempotency-Key} rules to endpoints annotated with {@link Idempotent}, before
 * they run: claims the key, replays a stored response, or refuses the request.
 */
final class IdempotencyInterceptor implements HandlerInterceptor {

  /** Request attribute holding the {@link ClaimedKey} of a request that may run. */
  static final String CLAIMED = IdempotencyInterceptor.class.getName() + ".claimed";

  /** Request attribute set by the filter when the body exceeds the limit. */
  static final String TOO_LARGE = IdempotencyInterceptor.class.getName() + ".tooLarge";

  /** Response header marking a replayed response. */
  static final String REPLAYED = "Idempotent-Replayed";

  /** Scope of requests without an authenticated caller. */
  private static final String ANONYMOUS = "anonymous";

  /** Where claims are stored. */
  private final IdempotencyStore store;

  /**
   * Creates the interceptor.
   *
   * @param store where claims are stored
   */
  IdempotencyInterceptor(IdempotencyStore store) {
    this.store = store;
  }

  @Override
  public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
      throws IOException {
    if (!(handler instanceof HandlerMethod method)
        || !method.hasMethodAnnotation(Idempotent.class)) {
      return true;
    }
    UUID key = keyOf(request.getHeader(IdempotencyFilter.HEADER));
    if (!(request instanceof BufferedBodyRequest buffered)
        || request.getAttribute(TOO_LARGE) != null) {
      throw new DomainException(
          ErrorCategory.BAD_REQUEST, "payload_too_large", "The request body is too large");
    }
    String scope = scopeOf(request);
    Claim claim =
        store.claim(
            scope,
            key,
            RequestFingerprint.of(request.getMethod(), targetOf(request), buffered.body()),
            request.getMethod(),
            request.getRequestURI());
    return switch (claim) {
      case Claim.Claimed claimed -> {
        request.setAttribute(CLAIMED, new ClaimedKey(scope, key));
        yield true;
      }
      case Claim.Replay replay -> {
        replay(replay.response(), response);
        yield false;
      }
      case Claim.Reused reused ->
          throw new DomainException(
              ErrorCategory.CONFLICT,
              "idempotency_key_reused",
              "This Idempotency-Key was already used for a different request");
      case Claim.InProgress inProgress ->
          throw new DomainException(
              ErrorCategory.CONFLICT,
              "idempotency_key_in_progress",
              "A request with this Idempotency-Key is still being processed; retry shortly");
    };
  }

  /**
   * Reads the key.
   *
   * @param header the header value, if present
   * @return the key
   * @throws DomainException 400 if the header is missing or not a UUID
   */
  private static UUID keyOf(String header) {
    if (header == null || header.isBlank()) {
      throw new DomainException(
          ErrorCategory.BAD_REQUEST,
          "idempotency_key_required",
          "This operation needs an Idempotency-Key header");
    }
    try {
      return UUID.fromString(header.trim());
    } catch (IllegalArgumentException notAUuid) {
      throw new DomainException(
          ErrorCategory.BAD_REQUEST,
          "idempotency_key_invalid",
          "The Idempotency-Key must be a UUID");
    }
  }

  /**
   * Returns who the key belongs to: the authenticated caller.
   *
   * @param request the request
   * @return the caller's name, or {@code anonymous}
   */
  private static String scopeOf(HttpServletRequest request) {
    Principal principal = request.getUserPrincipal();
    return principal == null ? ANONYMOUS : principal.getName();
  }

  /**
   * Returns the request target that is part of the fingerprint.
   *
   * @param request the request
   * @return the path, and the query if any
   */
  private static String targetOf(HttpServletRequest request) {
    String query = request.getQueryString();
    return query == null ? request.getRequestURI() : request.getRequestURI() + "?" + query;
  }

  /**
   * Writes a stored response.
   *
   * @param stored the response given to the first request
   * @param response the current response
   * @throws IOException if the body cannot be written
   */
  private static void replay(StoredResponse stored, HttpServletResponse response)
      throws IOException {
    response.setStatus(stored.status());
    if (stored.contentType() != null) {
      response.setContentType(stored.contentType());
    }
    if (stored.location() != null) {
      response.setHeader(HttpHeaders.LOCATION, stored.location());
    }
    response.setHeader(REPLAYED, "true");
    response.getOutputStream().write(stored.body());
  }
}
