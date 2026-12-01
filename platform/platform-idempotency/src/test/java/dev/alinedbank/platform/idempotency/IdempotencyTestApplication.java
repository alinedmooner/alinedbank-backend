package dev.alinedbank.platform.idempotency;

import dev.alinedbank.platform.error.DomainException;
import dev.alinedbank.platform.error.ErrorCategory;
import java.net.URI;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** A service with money-moving endpoints, as the tests' stand-in for a real service. */
@SpringBootApplication
public class IdempotencyTestApplication {

  /** Counts how many times each endpoint really ran. */
  static final AtomicInteger TRANSFERS = new AtomicInteger();

  static final AtomicInteger FAILURES = new AtomicInteger();

  @RestController
  static class Transfers {

    @Idempotent
    @PostMapping("/test/transfers")
    ResponseEntity<Map<String, Object>> transfer(@RequestBody Map<String, Object> request)
        throws InterruptedException {
      int number = TRANSFERS.incrementAndGet();
      if (request.containsKey("slowMillis")) {
        Thread.sleep(((Number) request.get("slowMillis")).longValue());
      }
      if ("broke".equals(request.get("to"))) {
        throw new DomainException(
            ErrorCategory.UNPROCESSABLE, "insufficient_funds", "Not enough money");
      }
      return ResponseEntity.created(URI.create("/test/transfers/" + number))
          .body(Map.of("transfer", number, "to", request.get("to")));
    }

    @Idempotent
    @PostMapping("/test/flaky")
    Map<String, Object> flaky() {
      if (FAILURES.incrementAndGet() == 1) {
        throw new IllegalStateException("the ledger timed out");
      }
      return Map.of("attempt", FAILURES.get());
    }

    @Idempotent
    @PostMapping("/test/acknowledge")
    ResponseEntity<Void> acknowledge() {
      TRANSFERS.incrementAndGet();
      return ResponseEntity.noContent().build();
    }

    @GetMapping("/test/transfers")
    Map<String, Object> list() {
      return Map.of("transfers", TRANSFERS.get());
    }

    @PostMapping("/test/not-idempotent")
    Map<String, Object> plain() {
      return Map.of("ok", true);
    }
  }
}
