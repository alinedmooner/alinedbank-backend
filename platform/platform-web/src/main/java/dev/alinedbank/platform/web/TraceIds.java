package dev.alinedbank.platform.web;

import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.slf4j.MDC;

/**
 * Finds the trace id of the current request, for the {@code traceId} of problem details.
 *
 * <p>Prefers the id the tracing library put in the logging context (Micrometer Tracing stores it
 * under {@code traceId}), so the id in the error matches the logs; otherwise reads the W3C {@code
 * traceparent} header the front-end sends with every request.
 */
final class TraceIds {

  /** Key under which Micrometer Tracing puts the trace id in the logging context. */
  static final String MDC_KEY = "traceId";

  /** Version 00 of the W3C Trace Context header. */
  private static final Pattern TRACEPARENT =
      Pattern.compile("00-([0-9a-f]{32})-[0-9a-f]{16}-[0-9a-f]{2}");

  /** The trace id that W3C Trace Context declares invalid. */
  private static final String INVALID = "0".repeat(32);

  /** Not instantiable. */
  private TraceIds() {}

  /**
   * Returns the trace id of the current request.
   *
   * @param traceparent the request's {@code traceparent} header, if any
   * @return the 32 hex digit trace id, or {@code null} if there is none
   */
  static @Nullable String current(@Nullable String traceparent) {
    String fromLogs = MDC.get(MDC_KEY);
    if (fromLogs != null && !fromLogs.isBlank()) {
      return fromLogs;
    }
    if (traceparent == null) {
      return null;
    }
    Matcher header = TRACEPARENT.matcher(traceparent.trim());
    if (!header.matches() || INVALID.equals(header.group(1))) {
      return null;
    }
    return header.group(1);
  }
}
