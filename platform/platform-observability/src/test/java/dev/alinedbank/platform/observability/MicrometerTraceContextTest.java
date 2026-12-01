package dev.alinedbank.platform.observability;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.micrometer.tracing.Span;
import io.micrometer.tracing.TraceContext;
import io.micrometer.tracing.Tracer;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.StandardEnvironment;

/** The traceparent the outbox stores, in every situation a request can be in. */
class MicrometerTraceContextTest {

  @Test
  void hasNoTraceWithoutTracing() {
    assertThat(contextWith(null).currentTraceparent()).isNull();
  }

  @Test
  void hasNoTraceOutsideASpan() {
    Tracer tracer = mock(Tracer.class);
    when(tracer.currentSpan()).thenReturn(null);

    assertThat(contextWith(tracer).currentTraceparent()).isNull();
  }

  @Test
  void flagsWhetherTheTraceIsSampled() {
    assertThat(contextWith(tracerIn(true)).currentTraceparent())
        .isEqualTo("00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01");
    assertThat(contextWith(tracerIn(false)).currentTraceparent())
        .isEqualTo("00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-00");
  }

  @Test
  void addsTheDefaultsOnlyOnce() {
    StandardEnvironment environment = new StandardEnvironment();
    ObservabilityDefaults defaults = new ObservabilityDefaults();

    defaults.postProcessEnvironment(environment, new SpringApplication());
    defaults.postProcessEnvironment(environment, new SpringApplication());

    assertThat(environment.getPropertySources().stream())
        .filteredOn(source -> ObservabilityDefaults.SOURCE.equals(source.getName()))
        .hasSize(1);
  }

  private static MicrometerTraceContext contextWith(@Nullable Tracer tracer) {
    StaticListableBeanFactory beans = new StaticListableBeanFactory();
    if (tracer != null) {
      beans.addBean("tracer", tracer);
    }
    return new MicrometerTraceContext(beans.getBeanProvider(Tracer.class));
  }

  private static Tracer tracerIn(boolean sampled) {
    TraceContext context = mock(TraceContext.class);
    when(context.traceId()).thenReturn("4bf92f3577b34da6a3ce929d0e0e4736");
    when(context.spanId()).thenReturn("00f067aa0ba902b7");
    when(context.sampled()).thenReturn(sampled);
    Span span = mock(Span.class);
    when(span.context()).thenReturn(context);
    Tracer tracer = mock(Tracer.class);
    when(tracer.currentSpan()).thenReturn(span);
    return tracer;
  }
}
