package dev.alinedbank.platform.security.web;

import dev.alinedbank.platform.error.DomainException;
import dev.alinedbank.platform.error.ErrorCategory;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.web.servlet.HandlerExceptionResolver;

/**
 * Answers authentication and authorization failures detected by the security filters with the same
 * problem details as every other error, by handing a {@link DomainException} to Spring MVC's
 * exception resolvers, where {@code ProblemDetailsAdvice} renders it.
 */
public final class SecurityProblems implements AuthenticationEntryPoint, AccessDeniedHandler {

  /** Spring MVC's composite exception resolver. */
  private final HandlerExceptionResolver resolver;

  /**
   * Creates the handler.
   *
   * @param resolver Spring MVC's {@code handlerExceptionResolver} bean
   */
  public SecurityProblems(HandlerExceptionResolver resolver) {
    this.resolver = resolver;
  }

  /**
   * Returns the failure reported when a caller is not authenticated.
   *
   * @return a 401 domain exception with code {@code unauthenticated}
   */
  public static DomainException unauthenticated() {
    return new DomainException(
        ErrorCategory.UNAUTHENTICATED, "unauthenticated", "Your session is missing or has expired");
  }

  /**
   * Returns the failure reported when a caller lacks a scope or role.
   *
   * @return a 403 domain exception with code {@code forbidden}
   */
  public static DomainException forbidden() {
    return new DomainException(
        ErrorCategory.FORBIDDEN, "forbidden", "You do not have permission for this operation");
  }

  @Override
  public void commence(
      HttpServletRequest request,
      HttpServletResponse response,
      AuthenticationException authenticationException) {
    response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
    resolver.resolveException(request, response, null, unauthenticated());
  }

  @Override
  public void handle(
      HttpServletRequest request,
      HttpServletResponse response,
      AccessDeniedException accessDeniedException) {
    resolver.resolveException(request, response, null, forbidden());
  }
}
