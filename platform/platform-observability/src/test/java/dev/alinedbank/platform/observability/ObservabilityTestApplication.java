package dev.alinedbank.platform.observability;

import dev.alinedbank.platform.error.DomainException;
import dev.alinedbank.platform.error.ErrorCategory;
import dev.alinedbank.platform.outbox.TraceContext;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** A service with one endpoint that logs and reports the trace it runs in. */
@SpringBootApplication
public class ObservabilityTestApplication {

  @RestController
  static class Traced {

    private static final Logger log = LoggerFactory.getLogger(Traced.class);

    private final TraceContext traces;

    Traced(TraceContext traces) {
      this.traces = traces;
    }

    @GetMapping("/test/traced")
    Map<String, Object> traced() {
      log.info("handling a traced request");
      String traceparent = traces.currentTraceparent();
      return Map.of("traceparent", traceparent == null ? "none" : traceparent);
    }

    @GetMapping("/test/failing")
    String failing() {
      throw new DomainException(ErrorCategory.CONFLICT, "account_closed", "The account is closed");
    }
  }
}
