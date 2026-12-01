package dev.alinedbank.platform.error;

import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

/**
 * A business failure reported by domain or application code.
 *
 * <p>The {@link #code()} is part of the API contract: it is stable, {@code snake_case}, and the
 * front-end branches on it. The message is the fallback {@code detail} when the service has no
 * localized text for the code; it is written for end users and must not contain internal details.
 * Services usually subclass this for their recurring failures, for example {@code
 * InsufficientFundsException}.
 */
public class DomainException extends RuntimeException {

  /** Serialization version. */
  private static final long serialVersionUID = 1L;

  /** Shape of a problem code. */
  private static final Pattern CODE = Pattern.compile("[a-z][a-z0-9]*(_[a-z0-9]+)*");

  /** What kind of failure this is. */
  private final ErrorCategory category;

  /** Stable machine-readable code. */
  private final String code;

  /** Values for the placeholders of the localized detail message. */
  private final List<Object> messageArguments;

  /** Failures on individual request fields. */
  private final List<FieldViolation> fieldViolations;

  /**
   * Creates the exception.
   *
   * @param category what kind of failure this is
   * @param code stable {@code snake_case} code, for example {@code insufficient_funds}
   * @param message end-user readable fallback detail
   * @param messageArguments values for the placeholders ({0}, {1}…) of the localized detail
   * @throws IllegalArgumentException if the code is not {@code snake_case}
   */
  public DomainException(
      ErrorCategory category, String code, String message, Object... messageArguments) {
    this(category, code, message, Arrays.asList(messageArguments), List.of());
  }

  /**
   * Creates the exception with failures on individual fields.
   *
   * @param category what kind of failure this is, usually {@link ErrorCategory#UNPROCESSABLE}
   * @param code stable {@code snake_case} code, for example {@code validation_failed}
   * @param message end-user readable fallback detail
   * @param fieldViolations the failing fields
   * @throws IllegalArgumentException if the code is not {@code snake_case}
   */
  public DomainException(
      ErrorCategory category, String code, String message, List<FieldViolation> fieldViolations) {
    this(category, code, message, List.of(), fieldViolations);
  }

  /**
   * Creates the exception with every attribute.
   *
   * @param category what kind of failure this is
   * @param code stable {@code snake_case} code
   * @param message end-user readable fallback detail
   * @param messageArguments values for the placeholders of the localized detail
   * @param fieldViolations the failing fields
   */
  private DomainException(
      ErrorCategory category,
      String code,
      String message,
      List<Object> messageArguments,
      List<FieldViolation> fieldViolations) {
    super(message);
    if (!CODE.matcher(code).matches()) {
      throw new IllegalArgumentException("Problem codes are snake_case: " + code);
    }
    this.category = category;
    this.code = code;
    this.messageArguments = List.copyOf(messageArguments);
    this.fieldViolations = List.copyOf(fieldViolations);
  }

  /**
   * Returns what kind of failure this is.
   *
   * @return the category, which decides the HTTP status
   */
  public ErrorCategory category() {
    return category;
  }

  /**
   * Returns the stable machine-readable code.
   *
   * @return the code, for example {@code insufficient_funds}
   */
  public String code() {
    return code;
  }

  /**
   * Returns the values for the placeholders of the localized detail message.
   *
   * @return the arguments, possibly empty
   */
  public List<Object> messageArguments() {
    return messageArguments;
  }

  /**
   * Returns the failures on individual request fields.
   *
   * @return the violations, possibly empty
   */
  public List<FieldViolation> fieldViolations() {
    return fieldViolations;
  }
}
