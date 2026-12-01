package dev.alinedbank.platform.web;

import dev.alinedbank.platform.error.DomainException;
import dev.alinedbank.platform.error.ErrorCategory;
import dev.alinedbank.platform.error.FieldViolation;
import dev.alinedbank.platform.web.pagination.CursorPage;
import dev.alinedbank.platform.web.pagination.PageQuery;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.util.List;
import java.util.stream.IntStream;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Endpoints that raise every kind of error the platform translates. */
@RestController
public class TestController {

  @GetMapping("/test/accounts/{id}")
  String account(@PathVariable String id) {
    throw new DomainException(
        ErrorCategory.NOT_FOUND, "account_not_found", "Account " + id + " not found", id);
  }

  @PostMapping("/test/transfers")
  @ResponseStatus(HttpStatus.CREATED)
  TransferRequest transfer(@Valid @RequestBody TransferRequest request) {
    return request;
  }

  @PostMapping("/test/transfers/too-big")
  String tooBig() {
    throw new DomainException(
        ErrorCategory.UNPROCESSABLE, "insufficient_funds", "Not enough money");
  }

  @PostMapping("/test/transfers/bad-iban")
  String badIban() {
    throw new DomainException(
        ErrorCategory.UNPROCESSABLE,
        "validation_failed",
        "The transfer could not be created",
        List.of(new FieldViolation("creditor.iban", "invalid_iban", "Enter a valid IBAN.")));
  }

  @GetMapping("/test/conflict")
  String conflict() {
    throw new DomainException(ErrorCategory.CONFLICT, "account_closed", "The account is closed");
  }

  @GetMapping("/test/forbidden")
  String forbidden() {
    throw new DomainException(ErrorCategory.FORBIDDEN, "step_up_required", "Confirm it is you");
  }

  @GetMapping("/test/unavailable")
  String unavailable() {
    throw new DomainException(
        ErrorCategory.UNAVAILABLE, "ledger_unavailable", "The ledger did not answer");
  }

  @GetMapping("/test/boom")
  String boom() {
    throw new IllegalStateException("secret internal detail");
  }

  @GetMapping("/test/items")
  CursorPage<String> items(PageQuery page) {
    int from = page.cursor() == null ? 0 : Integer.parseInt(page.cursor().parts().getFirst());
    List<String> rows =
        IntStream.range(from, Math.min(from + page.limit() + 1, 45))
            .mapToObj(Integer::toString)
            .toList();
    return CursorPage.of(
        rows, page.limit(), row -> List.of(Integer.toString(Integer.parseInt(row) + 1)));
  }

  record TransferRequest(@NotNull @Valid Creditor creditor, @Positive long amountMinor) {}

  record Creditor(@NotBlank String iban) {}
}
