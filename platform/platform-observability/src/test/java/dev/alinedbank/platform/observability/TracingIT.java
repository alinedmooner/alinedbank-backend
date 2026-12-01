package dev.alinedbank.platform.observability;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.micrometer.tracing.test.autoconfigure.AutoConfigureTracing;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

/**
 * A request continues the trace of its {@code traceparent}: the trace id is in every log line, in
 * the problem details of an error, and in the {@code traceparent} the outbox stores with events.
 */
@SpringBootTest(
    properties = {
      "spring.application.name=observability-test",
      // The outbox (optional dependency) brings JDBC; this test needs no database.
      "spring.autoconfigure.exclude="
          + "org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration",
      // A real OpenTelemetry tracer, without sending spans anywhere.
      "management.tracing.export.otlp.enabled=false"
    })
@AutoConfigureMockMvc
@AutoConfigureTracing
@ExtendWith(OutputCaptureExtension.class)
class TracingIT {

  private static final String TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736";
  private static final String TRACEPARENT = "00-" + TRACE_ID + "-00f067aa0ba902b7-01";

  @Autowired MockMvcTester mvc;

  @Test
  void logLinesAreJsonWithTheTraceIdOfTheRequest(CapturedOutput output) {
    assertThat(mvc.get().uri("/test/traced").header("traceparent", TRACEPARENT)).hasStatusOk();

    assertThat(output.getOut())
        .containsPattern(
            "\\{[^\\n]*\"message\":\"handling a traced request\"[^\\n]*\"traceId\":\""
                + TRACE_ID
                + "\"");
  }

  @Test
  void eventsCarryTheTraceOfTheRequestThatProducedThem() {
    assertThat(mvc.get().uri("/test/traced").header("traceparent", TRACEPARENT))
        .hasStatusOk()
        .bodyJson()
        .extractingPath("$.traceparent")
        .asString()
        .matches("00-" + TRACE_ID + "-[0-9a-f]{16}-01");
  }

  @Test
  void aRequestWithoutTraceparentStartsANewTrace() {
    assertThat(mvc.get().uri("/test/traced"))
        .hasStatusOk()
        .bodyJson()
        .extractingPath("$.traceparent")
        .asString()
        .matches("00-[0-9a-f]{32}-[0-9a-f]{16}-01")
        .doesNotContain(TRACE_ID);
  }

  @Test
  void problemDetailsReportTheTraceId() {
    assertThat(mvc.get().uri("/test/failing").header("traceparent", TRACEPARENT))
        .hasStatus(409)
        .bodyJson()
        .extractingPath("$.traceId")
        .isEqualTo(TRACE_ID);
  }

  @Test
  void metricsAreExposedForPrometheusWithTheServiceName() {
    assertThat(mvc.get().uri("/actuator/prometheus"))
        .hasStatusOk()
        .bodyText()
        .contains("jvm_memory_used_bytes")
        .contains("application=\"observability-test\"");
  }

  @Test
  void probesAreExposed() {
    assertThat(mvc.get().uri("/actuator/health/liveness")).hasStatusOk();
    assertThat(mvc.get().uri("/actuator/health/readiness")).hasStatusOk();
  }
}
