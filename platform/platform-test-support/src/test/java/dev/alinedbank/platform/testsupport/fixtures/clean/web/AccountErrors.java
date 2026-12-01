package dev.alinedbank.platform.testsupport.fixtures.clean.web;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Web-layer fixture: the only place HTTP errors may be built. */
public final class AccountErrors {

  /** Not instantiable. */
  private AccountErrors() {}

  /**
   * Builds a not-found error.
   *
   * @return the error
   */
  public static ResponseStatusException notFound() {
    return new ResponseStatusException(HttpStatus.NOT_FOUND);
  }
}
