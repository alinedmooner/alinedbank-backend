package dev.alinedbank.platform.security.web;

import dev.alinedbank.platform.web.ProblemDetailsAdvice;
import org.springframework.core.annotation.Order;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;

/**
 * Translates security exceptions thrown inside controllers, such as a denied {@code @PreAuthorize},
 * which would otherwise reach the catch-all handler and become a 500. Consulted before {@link
 * ProblemDetailsAdvice}.
 */
@RestControllerAdvice
@Order(ProblemDetailsAdvice.ORDER - 1)
public class SecurityProblemsAdvice {

  /** Renders problem details. */
  private final ProblemDetailsAdvice problems;

  /**
   * Creates the advice.
   *
   * @param problems the platform's problem details advice
   */
  public SecurityProblemsAdvice(ProblemDetailsAdvice problems) {
    this.problems = problems;
  }

  /**
   * Answers a denied authorization.
   *
   * @param denied the exception
   * @param request the current request
   * @return 403 problem details with code {@code forbidden}
   */
  @ExceptionHandler(AccessDeniedException.class)
  public ResponseEntity<ProblemDetail> accessDenied(
      AccessDeniedException denied, WebRequest request) {
    return problems.domainFailure(SecurityProblems.forbidden(), request);
  }

  /**
   * Answers a missing or failed authentication.
   *
   * @param failure the exception
   * @param request the current request
   * @return 401 problem details with code {@code unauthenticated}
   */
  @ExceptionHandler(AuthenticationException.class)
  public ResponseEntity<ProblemDetail> unauthenticated(
      AuthenticationException failure, WebRequest request) {
    return problems.domainFailure(SecurityProblems.unauthenticated(), request);
  }
}
