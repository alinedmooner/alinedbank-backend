package dev.alinedbank.platform.idempotency;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.InputStream;
import java.util.Set;
import org.springframework.http.HttpHeaders;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingResponseWrapper;

/**
 * Prepares requests that carry an {@code Idempotency-Key}: buffers the body so {@link
 * IdempotencyInterceptor} can fingerprint it, and captures the response so it can be stored. After
 * the endpoint ran, stores the response of a claimed key, or releases the key when the response was
 * a server error that a retry should not get back.
 */
final class IdempotencyFilter extends OncePerRequestFilter {

  /** The request header. */
  static final String HEADER = "Idempotency-Key";

  /** Methods that change state and may carry a key. */
  private static final Set<String> METHODS = Set.of("POST", "PUT", "PATCH", "DELETE");

  /** Where claims are stored. */
  private final IdempotencyStore store;

  /** Body size limit. */
  private final IdempotencyProperties properties;

  /**
   * Creates the filter.
   *
   * @param store where claims are stored
   * @param properties the body size limit
   */
  IdempotencyFilter(IdempotencyStore store, IdempotencyProperties properties) {
    this.store = store;
    this.properties = properties;
  }

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    return request.getHeader(HEADER) == null || !METHODS.contains(request.getMethod());
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    byte[] body;
    try (InputStream in = request.getInputStream()) {
      body = in.readNBytes(properties.maxBodySize() + 1);
    }
    BufferedBodyRequest buffered = new BufferedBodyRequest(request, body);
    if (body.length > properties.maxBodySize()) {
      buffered.setAttribute(IdempotencyInterceptor.TOO_LARGE, true);
    }
    ContentCachingResponseWrapper captured = new ContentCachingResponseWrapper(response);
    try {
      chain.doFilter(buffered, captured);
      ClaimedKey claimed = (ClaimedKey) buffered.getAttribute(IdempotencyInterceptor.CLAIMED);
      if (claimed != null) {
        finish(claimed, captured);
      }
    } finally {
      captured.copyBodyToResponse();
    }
  }

  /**
   * Stores a deterministic response, or releases the key after a server error.
   *
   * @param claimed the key this request claimed
   * @param response the captured response
   */
  private void finish(ClaimedKey claimed, ContentCachingResponseWrapper response) {
    if (response.getStatus() >= 500) {
      store.release(claimed.scope(), claimed.key());
      return;
    }
    store.complete(
        claimed.scope(),
        claimed.key(),
        new StoredResponse(
            response.getStatus(),
            response.getContentType(),
            response.getHeader(HttpHeaders.LOCATION),
            response.getContentAsByteArray()));
  }
}
