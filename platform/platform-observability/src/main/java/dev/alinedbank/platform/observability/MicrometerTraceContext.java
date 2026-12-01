package dev.alinedbank.platform.observability;

import dev.alinedbank.platform.outbox.TraceContext;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.ObjectProvider;

/**
 * The outbox's view of the current trace: the W3C {@code traceparent} of the current span, stored
 * with each event so that the consumer's span is a child of the request that produced the event.
 *
 * <p>The tracer is looked up on each call, so the context works whether or not tracing is
 * configured, and regardless of the order in which auto-configurations create their beans.
 */
final class MicrometerTraceContext implements TraceContext {

  /** Micrometer's tracer, when tracing is configured. */
  private final ObjectProvider<Tracer> tracers;

  /**
   * Creates the context.
   *
   * @param tracers Micrometer's tracer, backed by OpenTelemetry, if there is one
   */
  MicrometerTraceContext(ObjectProvider<Tracer> tracers) {
    this.tracers = tracers;
  }

  @Override
  public @Nullable String currentTraceparent() {
    Tracer tracer = tracers.getIfAvailable();
    Span span = tracer == null ? null : tracer.currentSpan();
    if (span == null) {
      return null;
    }
    var context = span.context();
    String flags = Boolean.TRUE.equals(context.sampled()) ? "01" : "00";
    return "00-" + context.traceId() + "-" + context.spanId() + "-" + flags;
  }
}
