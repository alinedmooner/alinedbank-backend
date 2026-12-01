package dev.alinedbank.platform.observability;

import java.util.Map;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

/**
 * Adds the observability defaults every service shares, with the lowest precedence, so any service
 * property or environment variable overrides them. Registered in {@code META-INF/spring.factories}.
 *
 * <ul>
 *   <li>Console logs in Elastic Common Schema JSON; the trace and span ids are in every line.
 *   <li>Every request traced: a bank cannot afford to miss the trace of a failed payment.
 *   <li>Health (with liveness and readiness probes), info and Prometheus endpoints exposed.
 *   <li>Kafka producer and listener observations on, so a trace continues from the {@code
 *       traceparent} header of a consumed event.
 *   <li>Metrics tagged with the application name and scraped from {@code /actuator/prometheus};
 *       Spring Boot's push of metrics over OTLP is off.
 * </ul>
 */
public final class ObservabilityDefaults implements EnvironmentPostProcessor {

  /** Name of the property source holding the defaults. */
  static final String SOURCE = "alinedbankObservabilityDefaults";

  /** The defaults. */
  private static final Map<String, Object> DEFAULTS =
      Map.of(
          "logging.structured.format.console", "ecs",
          "management.tracing.sampling.probability", "1.0",
          "management.endpoints.web.exposure.include", "health,info,prometheus",
          "management.endpoint.health.probes.enabled", "true",
          "management.metrics.tags.application", "${spring.application.name:unknown}",
          "management.otlp.metrics.export.enabled", "false",
          "spring.kafka.listener.observation-enabled", "true",
          "spring.kafka.template.observation-enabled", "true");

  /** Creates the post-processor; Spring Boot instantiates it from {@code spring.factories}. */
  public ObservabilityDefaults() {}

  @Override
  public void postProcessEnvironment(
      ConfigurableEnvironment environment, SpringApplication application) {
    if (!environment.getPropertySources().contains(SOURCE)) {
      environment.getPropertySources().addLast(new MapPropertySource(SOURCE, DEFAULTS));
    }
  }
}
