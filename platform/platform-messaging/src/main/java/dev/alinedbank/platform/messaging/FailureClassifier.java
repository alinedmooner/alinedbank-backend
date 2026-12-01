package dev.alinedbank.platform.messaging;

import java.net.ConnectException;
import java.sql.SQLTransientException;
import org.apache.kafka.common.errors.SerializationException;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.RecoverableDataAccessException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.transaction.CannotCreateTransactionException;

/**
 * Decides what a listener failure means, looking through the whole chain of causes.
 *
 * <ul>
 *   <li>{@link Kind#POISON}: the record itself is bad. Retrying cannot help; it goes to the
 *       dead-letter topic at once.
 *   <li>{@link Kind#TRANSIENT}: the infrastructure is (the database is down or restarting).
 *       Dead-lettering would lose events that are fine, so the record is retried until it works.
 *   <li>{@link Kind#OTHER}: unknown, probably a bug. A few retries, then the dead-letter topic, so
 *       one record never blocks its partition.
 * </ul>
 */
final class FailureClassifier {

  /** What a failure means for the record. */
  enum Kind {
    /** The record can never be applied. */
    POISON,
    /** The infrastructure is unavailable; the record is fine. */
    TRANSIENT,
    /** Unknown cause. */
    OTHER
  }

  /** How deep the chain of causes is searched. */
  private static final int MAX_DEPTH = 20;

  /** Not instantiable. */
  private FailureClassifier() {}

  /**
   * Classifies a failure.
   *
   * @param failure the exception the listener container reported
   * @return what it means for the record
   */
  static Kind classify(Throwable failure) {
    if (anyCause(failure, Kind.POISON)) {
      return Kind.POISON;
    }
    if (anyCause(failure, Kind.TRANSIENT)) {
      return Kind.TRANSIENT;
    }
    return Kind.OTHER;
  }

  /**
   * Tells whether the failure or one of its causes is of a kind.
   *
   * @param failure the failure
   * @param kind {@link Kind#POISON} or {@link Kind#TRANSIENT}
   * @return {@code true} if some exception in the chain is of that kind
   */
  private static boolean anyCause(Throwable failure, Kind kind) {
    // Bounded, in case a cause chain loops back on itself.
    @Nullable Throwable cause = failure;
    for (int depth = 0; cause != null && depth < MAX_DEPTH; depth++, cause = cause.getCause()) {
      boolean matches =
          kind == Kind.POISON
              ? cause instanceof PoisonEventException
                  || cause instanceof SerializationException
                  || cause instanceof ClassCastException
              : cause instanceof TransientDataAccessException
                  || cause instanceof RecoverableDataAccessException
                  || cause instanceof DataAccessResourceFailureException
                  || cause instanceof CannotCreateTransactionException
                  || cause instanceof SQLTransientException
                  || cause instanceof ConnectException;
      if (matches) {
        return true;
      }
    }
    return false;
  }
}
