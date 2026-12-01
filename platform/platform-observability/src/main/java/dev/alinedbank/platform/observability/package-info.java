/**
 * Observability every service shares: OpenTelemetry traces exported over OTLP, JSON logs that carry
 * the trace and span ids, Prometheus metrics, and liveness and readiness probes.
 *
 * <p>{@link dev.alinedbank.platform.observability.ObservabilityDefaults} sets the defaults before
 * the application starts; a service overrides any of them in its own configuration. When the
 * service publishes events, {@link dev.alinedbank.platform.observability.MicrometerTraceContext}
 * stores the current trace with each one, so consumers continue it.
 */
@NullMarked
package dev.alinedbank.platform.observability;

import org.jspecify.annotations.NullMarked;
