package dev.alinedbank.gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.micrometer.tracing.Span;
import io.micrometer.tracing.TraceContext;
import io.micrometer.tracing.Tracer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.InsufficientAuthenticationException;

/**
 * API requests without a session get the platform's 401 problem, with the trace id when there is
 * one.
 */
class ProblemEntryPointTest {

  @Test
  void answersAProblemWithTheTraceId() throws Exception {
    Tracer tracer = mock(Tracer.class);
    Span span = mock(Span.class);
    TraceContext context = mock(TraceContext.class);
    when(tracer.currentSpan()).thenReturn(span);
    when(span.context()).thenReturn(context);
    when(context.traceId()).thenReturn("4bf92f3577b34da6a3ce929d0e0e4736");
    StaticListableBeanFactory beans = new StaticListableBeanFactory();
    beans.addBean("tracer", tracer);
    MockHttpServletResponse response = new MockHttpServletResponse();

    new ProblemEntryPoint(beans.getBeanProvider(Tracer.class))
        .commence(
            new MockHttpServletRequest(),
            response,
            new InsufficientAuthenticationException("no session"));

    assertThat(response.getStatus()).isEqualTo(401);
    assertThat(response.getContentType()).startsWith("application/problem+json");
    assertThat(response.getContentAsString())
        .contains("\"code\":\"unauthenticated\"")
        .contains("4bf92f3577b34da6a3ce929d0e0e4736");
  }

  @Test
  void withoutTracingTheTraceIdIsEmpty() throws Exception {
    MockHttpServletResponse response = new MockHttpServletResponse();

    new ProblemEntryPoint(new StaticListableBeanFactory().getBeanProvider(Tracer.class))
        .commence(
            new MockHttpServletRequest(),
            response,
            new InsufficientAuthenticationException("no session"));

    assertThat(response.getContentAsString()).contains("\"traceId\":\"\"");
  }
}
