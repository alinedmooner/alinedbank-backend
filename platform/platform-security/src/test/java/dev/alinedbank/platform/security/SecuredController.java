package dev.alinedbank.platform.security;

import java.util.Map;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/** Endpoints protected the way services protect theirs. */
@RestController
public class SecuredController {

  @GetMapping("/test/me")
  Map<String, Object> me(CurrentPrincipal principal) {
    return Map.of(
        "subject", principal.subject(),
        "customerId", principal.requireCustomerId(),
        "scopes", principal.scopes(),
        "roles", principal.roles());
  }

  @PostMapping("/internal/v1/postings")
  @PreAuthorize("hasAuthority('SCOPE_ledger:post')")
  Map<String, Object> post(CurrentPrincipal principal) {
    return Map.of("caller", principal.subject(), "service", principal.isService());
  }
}
