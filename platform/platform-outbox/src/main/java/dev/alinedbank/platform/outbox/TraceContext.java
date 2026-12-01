package dev.alinedbank.platform.outbox;

import org.jspecify.annotations.Nullable;

/**
 * The trace the current request belongs to, stored with each event so consumers continue it. The
 * observability platform provides the real implementation; without it events carry no trace.
 */
@FunctionalInterface
public interface TraceContext {

  /**
   * Returns the W3C Trace Context header of the current trace.
   *
   * @return {@code 00-<trace-id>-<span-id>-<flags>}, or {@code null} outside a trace
   */
  @Nullable String currentTraceparent();
}
