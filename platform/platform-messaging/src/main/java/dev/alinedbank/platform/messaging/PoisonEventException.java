package dev.alinedbank.platform.messaging;

import org.jspecify.annotations.Nullable;

/**
 * Thrown when a record can never be applied, whatever is retried: its bytes are not an event, or
 * not the event the listener expects. Such records go to the dead-letter topic without retries.
 */
public final class PoisonEventException extends RuntimeException {

  /** Serialization version. */
  private static final long serialVersionUID = 1L;

  /**
   * Creates the exception.
   *
   * @param message what is wrong with the record
   * @param cause the decoding failure, if any
   */
  public PoisonEventException(String message, @Nullable Throwable cause) {
    super(message, cause);
  }
}
