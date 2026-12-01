package dev.alinedbank.platform.observability;

import dev.alinedbank.platform.outbox.TraceContext;
import io.micrometer.tracing.Tracer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Connects the platform's own components to tracing: gives the outbox the current trace, so events
 * continue the trace of the request that produced them. Ordered before the outbox's
 * auto-configuration, whose trace-less fallback then backs off.
 */
@AutoConfiguration(
    afterName = {
      "org.springframework.boot.micrometer.tracing.autoconfigure.MicrometerTracingAutoConfiguration",
      "org.springframework.boot.micrometer.tracing.opentelemetry.autoconfigure"
          + ".OpenTelemetryTracingAutoConfiguration"
    },
    beforeName = "dev.alinedbank.platform.outbox.PlatformOutboxAutoConfiguration")
public class PlatformObservabilityAutoConfiguration {

  /** Creates the auto-configuration. */
  public PlatformObservabilityAutoConfiguration() {}

  /** The outbox's trace context, when the service may publish events. */
  @Configuration(proxyBeanMethods = false)
  @ConditionalOnClass(TraceContext.class)
  static class OutboxTracing {

    /** Creates the configuration. */
    OutboxTracing() {}

    /**
     * The current trace, as the outbox stores it with events.
     *
     * @param tracers Micrometer's tracer, if tracing is configured
     * @return the trace context
     */
    @Bean
    TraceContext micrometerTraceContext(ObjectProvider<Tracer> tracers) {
      return new MicrometerTraceContext(tracers);
    }
  }
}
