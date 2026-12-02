package dev.alinedbank.payment.adapter.in.web;

import dev.alinedbank.payment.adapter.in.web.WebViews.IdentifierView;
import dev.alinedbank.payment.application.Beneficiaries;
import dev.alinedbank.payment.domain.Beneficiary;
import dev.alinedbank.payment.domain.PaymentFailures;
import dev.alinedbank.platform.security.CurrentPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** The front-end's {@code /beneficiaries}, for customers only. */
@RestController
@RequestMapping("/api/v1/beneficiaries")
class BeneficiariesController {

  /** The use cases. */
  private final Beneficiaries beneficiaries;

  /**
   * Creates the controller.
   *
   * @param beneficiaries the use cases
   */
  BeneficiariesController(Beneficiaries beneficiaries) {
    this.beneficiaries = beneficiaries;
  }

  /**
   * Lists the caller's beneficiaries.
   *
   * @param caller the customer
   * @return them, by name
   */
  @GetMapping
  BeneficiaryList list(CurrentPrincipal caller) {
    return new BeneficiaryList(
        beneficiaries.list(customer(caller)).stream().map(BeneficiaryView::of).toList());
  }

  /**
   * Saves a beneficiary.
   *
   * @param caller the customer
   * @param request the payee
   * @return the beneficiary
   */
  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  BeneficiaryView save(CurrentPrincipal caller, @Valid @RequestBody BeneficiaryInput request) {
    return BeneficiaryView.of(
        beneficiaries.save(
            customer(caller),
            request.name().strip(),
            request.identifier().kind(),
            request.identifier().value()));
  }

  /**
   * Deletes one of the caller's beneficiaries.
   *
   * @param caller the customer
   * @param id the beneficiary
   */
  @DeleteMapping("/{id}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void delete(CurrentPrincipal caller, @PathVariable String id) {
    beneficiaries.delete(customer(caller), ids(id, PaymentFailures.beneficiaryNotFound()));
  }

  /**
   * Reads the caller's customer identifier.
   *
   * @param caller the caller
   * @return the customer
   */
  static UUID customer(CurrentPrincipal caller) {
    return UUID.fromString(caller.requireCustomerId());
  }

  /**
   * Reads an identifier from a path; one that is not a UUID names nothing.
   *
   * @param id the path segment
   * @param notFound the failure for nothing
   * @return the identifier
   */
  static UUID ids(String id, RuntimeException notFound) {
    try {
      return UUID.fromString(id);
    } catch (IllegalArgumentException notAnId) {
      notFound.initCause(notAnId);
      throw notFound;
    }
  }

  /**
   * The front-end's {@code BeneficiaryInput}.
   *
   * @param name the payee's name
   * @param identifier their account number
   */
  record BeneficiaryInput(
      @NotBlank @Size(max = 70) String name, @NotNull @Valid IdentifierView identifier) {}

  /**
   * The front-end's {@code Beneficiary}.
   *
   * @param id its identifier
   * @param name the payee's name
   * @param identifier their account number, in wire format
   * @param verifiedName the holder's name confirmed by verification of payee; always null, as the
   *     bank does not verify payees
   */
  record BeneficiaryView(
      UUID id, String name, IdentifierView identifier, @Nullable String verifiedName) {

    /**
     * Converts a beneficiary.
     *
     * @param beneficiary the beneficiary
     * @return its view
     */
    static BeneficiaryView of(Beneficiary beneficiary) {
      return new BeneficiaryView(
          beneficiary.id(), beneficiary.name(), IdentifierView.of(beneficiary.identifier()), null);
    }
  }

  /**
   * The front-end's {@code BeneficiaryList}.
   *
   * @param items the beneficiaries, by name
   */
  record BeneficiaryList(List<BeneficiaryView> items) {}
}
