package dev.alinedbank.platform.observability;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

/** Every service gets the same observability defaults, and can still override any of them. */
class ObservabilityDefaultsTest {

  @Test
  void addsTheDefaultsEveryServiceShares() {
    StandardEnvironment environment = new StandardEnvironment();

    new ObservabilityDefaults().postProcessEnvironment(environment, new SpringApplication());

    assertThat(environment.getProperty("logging.structured.format.console")).isEqualTo("ecs");
    assertThat(environment.getProperty("management.tracing.sampling.probability")).isEqualTo("1.0");
    assertThat(environment.getProperty("management.endpoints.web.exposure.include"))
        .isEqualTo("health,info,prometheus");
    assertThat(environment.getProperty("management.endpoint.health.probes.enabled"))
        .isEqualTo("true");
    assertThat(environment.getProperty("management.otlp.metrics.export.enabled"))
        .isEqualTo("false");
    assertThat(environment.getProperty("spring.kafka.listener.observation-enabled"))
        .isEqualTo("true");
    assertThat(environment.getProperty("spring.kafka.template.observation-enabled"))
        .isEqualTo("true");
  }

  @Test
  void aServiceCanOverrideAnyDefault() {
    StandardEnvironment environment = new StandardEnvironment();
    environment
        .getPropertySources()
        .addFirst(
            new MapPropertySource(
                "service", Map.of("management.tracing.sampling.probability", "0.2")));

    new ObservabilityDefaults().postProcessEnvironment(environment, new SpringApplication());

    assertThat(environment.getProperty("management.tracing.sampling.probability")).isEqualTo("0.2");
  }
}
