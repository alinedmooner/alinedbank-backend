package dev.alinedbank.gateway;

import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.MediaType;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;

/**
 * Answers API requests without a session with 401 problem details, never with a redirect to the
 * sign-in page, so the front-end decides what to show. The body is the one every service answers
 * with ({@code code: unauthenticated}).
 */
final class ProblemEntryPoint implements AuthenticationEntryPoint {

  /** The current trace, when tracing is on. */
  private final ObjectProvider<Tracer> tracer;

  /**
   * Creates the entry point.
   *
   * @param tracer the current trace, when tracing is on
   */
  ProblemEntryPoint(ObjectProvider<Tracer> tracer) {
    this.tracer = tracer;
  }

  @Override
  public void commence(
      HttpServletRequest request, HttpServletResponse response, AuthenticationException failure)
      throws IOException {
    response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
    response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
    response.setCharacterEncoding(StandardCharsets.UTF_8.name());
    response
        .getWriter()
        .write(
            "{\"type\":\"https://alinedbank.example/problems/unauthenticated\","
                + "\"title\":\"Sign in to continue\",\"status\":401,"
                + "\"detail\":\"Your session is missing or has expired.\","
                + "\"code\":\"unauthenticated\",\"traceId\":\""
                + traceId()
                + "\"}");
  }

  /**
   * Returns the current trace id.
   *
   * @return the id, or an empty string without tracing
   */
  private String traceId() {
    Tracer current = tracer.getIfAvailable();
    Span span = current == null ? null : current.currentSpan();
    return span == null ? "" : span.context().traceId();
  }
}
