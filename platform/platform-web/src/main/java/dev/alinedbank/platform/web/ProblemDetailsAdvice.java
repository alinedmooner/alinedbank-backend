package dev.alinedbank.platform.web;

import dev.alinedbank.platform.error.DomainException;
import dev.alinedbank.platform.error.ErrorCategory;
import dev.alinedbank.platform.error.FieldViolation;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Turns every exception that leaves a controller into RFC 9457 problem details in the shape of the
 * front-end's {@code contracts/conventions.md}.
 *
 * <ul>
 *   <li>{@link DomainException}: the status of its category, its code, localized texts and field
 *       violations.
 *   <li>Bean validation failures: 422 {@code validation_failed} with one entry per field.
 *   <li>Framework errors (malformed body, unknown path, wrong method…): their usual status with a
 *       code such as {@code malformed_request} or {@code not_found}.
 *   <li>Anything else: 500 {@code internal_error}, logged, with nothing about the cause in the
 *       body.
 * </ul>
 */
@RestControllerAdvice
@Order(ProblemDetailsAdvice.ORDER)
public class ProblemDetailsAdvice extends ResponseEntityExceptionHandler {

  /**
   * Precedence of this advice. It handles every exception, so other platform advices that handle
   * specific exceptions (security, for example) declare a lower value to be consulted first.
   */
  public static final int ORDER = Ordered.HIGHEST_PRECEDENCE + 100;

  /** Logger of unexpected failures. */
  private static final Logger log = LoggerFactory.getLogger(ProblemDetailsAdvice.class);

  /** Codes of the framework errors, by status. */
  private static final Map<Integer, String> FRAMEWORK_CODES =
      Map.of(
          400, "malformed_request",
          404, "not_found",
          405, "method_not_allowed",
          406, "not_acceptable",
          413, "payload_too_large",
          415, "unsupported_media_type");

  /** The W3C Trace Context request header. */
  private static final String TRACEPARENT = "traceparent";

  /** Problem type URIs. */
  private final PlatformWebProperties properties;

  /** Localized texts. */
  private final ProblemMessages messages;

  /**
   * Creates the advice.
   *
   * @param properties problem type URIs
   * @param messages localized texts
   */
  public ProblemDetailsAdvice(PlatformWebProperties properties, ProblemMessages messages) {
    this.properties = properties;
    this.messages = messages;
  }

  /**
   * Translates a business failure.
   *
   * @param failure the failure
   * @param request the current request
   * @return problem details with the category's status
   */
  @ExceptionHandler(DomainException.class)
  public ResponseEntity<ProblemDetail> domainFailure(DomainException failure, WebRequest request) {
    HttpStatus status = statusOf(failure.category());
    if (failure.category() == ErrorCategory.UNAVAILABLE) {
      log.warn("Dependency unavailable: {}", failure.code(), failure);
    }
    Locale locale = LocaleContextHolder.getLocale();
    ProblemDetail problem =
        problem(
            status,
            failure.code(),
            messages.title(failure.code(), failure.category(), locale),
            messages.detail(failure.code(), failure.messageArguments(), messageOf(failure), locale),
            request);
    if (!failure.fieldViolations().isEmpty()) {
      problem.setProperty("errors", failure.fieldViolations());
    }
    return respond(status, problem);
  }

  /**
   * Answers an unexpected failure without revealing anything about it.
   *
   * @param failure the failure, logged with the trace id
   * @param request the current request
   * @return 500 problem details with code {@code internal_error}
   */
  @ExceptionHandler(Exception.class)
  public ResponseEntity<ProblemDetail> unexpectedFailure(Exception failure, WebRequest request) {
    Locale locale = LocaleContextHolder.getLocale();
    ProblemDetail problem =
        problem(
            HttpStatus.INTERNAL_SERVER_ERROR,
            "internal_error",
            messages.text("problem.internal_error.title", locale),
            messages.text("problem.internal_error.detail", locale),
            request);
    log.error(
        "Unexpected failure, trace {}", TraceIds.current(request.getHeader(TRACEPARENT)), failure);
    return respond(HttpStatus.INTERNAL_SERVER_ERROR, problem);
  }

  @Override
  protected @Nullable ResponseEntity<Object> handleMethodArgumentNotValid(
      MethodArgumentNotValidException failure,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    Locale locale = LocaleContextHolder.getLocale();
    List<FieldViolation> violations =
        failure.getBindingResult().getFieldErrors().stream()
            .map(error ->
                new FieldViolation(
                    error.getField(), snakeCase(error.getCode()), messages.resolve(error, locale)))
            .toList();
    ProblemDetail problem =
        problem(
            HttpStatus.UNPROCESSABLE_CONTENT,
            "validation_failed",
            messages.text("problem.validation_failed.title", locale),
            messages.text("problem.validation_failed.detail", locale),
            request);
    problem.setProperty("errors", violations);
    return new ResponseEntity<>(problem, problemHeaders(), HttpStatus.UNPROCESSABLE_CONTENT);
  }

  @Override
  protected @Nullable ResponseEntity<Object> handleExceptionInternal(
      Exception failure,
      @Nullable Object body,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    String code = FRAMEWORK_CODES.getOrDefault(status.value(), "http_" + status.value());
    Locale locale = LocaleContextHolder.getLocale();
    String fallbackTitle =
        body instanceof ProblemDetail detail && detail.getTitle() != null
            ? detail.getTitle()
            : HttpStatus.valueOf(status.value()).getReasonPhrase();
    ProblemDetail problem =
        problem(
            status,
            code,
            messages.title(code, fallbackTitle, locale),
            messages.detail(code, List.of(), fallbackTitle, locale),
            request);
    HttpHeaders merged = new HttpHeaders();
    merged.putAll(headers);
    merged.setContentType(MediaType.APPLICATION_PROBLEM_JSON);
    return new ResponseEntity<>(problem, merged, status);
  }

  /**
   * Builds problem details with the platform's extension fields.
   *
   * @param status the HTTP status
   * @param code the problem code
   * @param title the localized title
   * @param detail the localized detail
   * @param request the current request, for the trace id
   * @return the problem details
   */
  private ProblemDetail problem(
      HttpStatusCode status, String code, String title, String detail, WebRequest request) {
    ProblemDetail problem = ProblemDetail.forStatus(status);
    problem.setType(properties.problemType(code));
    problem.setTitle(title);
    problem.setDetail(detail);
    problem.setProperty("code", code);
    String traceId = TraceIds.current(request.getHeader(TRACEPARENT));
    if (traceId != null) {
      problem.setProperty("traceId", traceId);
    }
    return problem;
  }

  /**
   * Wraps problem details in a response with the problem content type.
   *
   * @param status the HTTP status
   * @param problem the body
   * @return the response
   */
  private static ResponseEntity<ProblemDetail> respond(HttpStatus status, ProblemDetail problem) {
    return new ResponseEntity<>(problem, problemHeaders(), status);
  }

  /**
   * Returns headers declaring {@code application/problem+json}.
   *
   * @return the headers
   */
  private static HttpHeaders problemHeaders() {
    HttpHeaders headers = new HttpHeaders();
    headers.setContentType(MediaType.APPLICATION_PROBLEM_JSON);
    return headers;
  }

  /**
   * Maps a category to its HTTP status.
   *
   * @param category the category
   * @return the status
   */
  static HttpStatus statusOf(ErrorCategory category) {
    return switch (category) {
      case BAD_REQUEST -> HttpStatus.BAD_REQUEST;
      case UNAUTHENTICATED -> HttpStatus.UNAUTHORIZED;
      case FORBIDDEN -> HttpStatus.FORBIDDEN;
      case NOT_FOUND -> HttpStatus.NOT_FOUND;
      case CONFLICT -> HttpStatus.CONFLICT;
      case UNPROCESSABLE -> HttpStatus.UNPROCESSABLE_CONTENT;
      case UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
    };
  }

  /**
   * Returns the message of an exception, or an empty text.
   *
   * @param failure the exception
   * @return its message
   */
  private static String messageOf(Exception failure) {
    String message = failure.getMessage();
    return message == null ? "" : message;
  }

  /**
   * Converts a constraint name such as {@code NotBlank} into a problem code such as {@code
   * not_blank}.
   *
   * @param name the constraint name, possibly absent
   * @return the {@code snake_case} code, {@code invalid} when there is no name
   */
  static String snakeCase(@Nullable String name) {
    if (name == null || name.isBlank()) {
      return "invalid";
    }
    StringBuilder code = new StringBuilder(name.length() + 4);
    for (int i = 0; i < name.length(); i++) {
      char c = name.charAt(i);
      if (Character.isUpperCase(c) && i > 0) {
        code.append('_');
      }
      code.append(Character.toLowerCase(c));
    }
    return code.toString();
  }
}
