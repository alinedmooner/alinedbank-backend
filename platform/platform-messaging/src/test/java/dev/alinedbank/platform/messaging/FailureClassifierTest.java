package dev.alinedbank.platform.messaging;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.ConnectException;
import org.apache.kafka.common.errors.SerializationException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.kafka.listener.ListenerExecutionFailedException;
import org.springframework.transaction.CannotCreateTransactionException;

/**
 * A failure is the event's fault (poison: straight to the dead-letter topic), the infrastructure's
 * (transient: retry until it recovers, never dead-letter), or unknown (retry a few times, then
 * dead-letter).
 */
class FailureClassifierTest {

  @Test
  void anEventThatCannotBeReadIsPoison() {
    assertThat(FailureClassifier.classify(new PoisonEventException("bad bytes", null)))
        .isEqualTo(FailureClassifier.Kind.POISON);
    assertThat(
            FailureClassifier.classify(wrapped(new SerializationException("unknown magic byte"))))
        .isEqualTo(FailureClassifier.Kind.POISON);
  }

  @Test
  void anUnreachableDatabaseIsTransient() {
    assertThat(FailureClassifier.classify(wrapped(new DataAccessResourceFailureException("down"))))
        .isEqualTo(FailureClassifier.Kind.TRANSIENT);
    assertThat(FailureClassifier.classify(wrapped(new CannotCreateTransactionException("no tx"))))
        .isEqualTo(FailureClassifier.Kind.TRANSIENT);
    assertThat(FailureClassifier.classify(wrapped(new QueryTimeoutException("slow"))))
        .isEqualTo(FailureClassifier.Kind.TRANSIENT);
    assertThat(
            FailureClassifier.classify(
                wrapped(new IllegalStateException("x", new ConnectException("refused")))))
        .isEqualTo(FailureClassifier.Kind.TRANSIENT);
  }

  @Test
  void anythingElseIsRetriedAFewTimes() {
    assertThat(FailureClassifier.classify(wrapped(new IllegalStateException("bug"))))
        .isEqualTo(FailureClassifier.Kind.OTHER);
    assertThat(FailureClassifier.classify(wrapped(new DataIntegrityViolationException("dup"))))
        .isEqualTo(FailureClassifier.Kind.OTHER);
  }

  private static Exception wrapped(Exception cause) {
    return new ListenerExecutionFailedException("listener failed", cause);
  }
}
