package dev.alinedbank.platform.idempotency;

import org.jspecify.annotations.Nullable;

/**
 * The response given to the first request with a key, replayed to its repeats. A class rather than
 * a record because its body is an array, which a record would compare by identity.
 */
final class StoredResponse {

  /** HTTP status, 200 to 499. */
  private final int status;

  /** {@code Content-Type} header, if any. */
  private final @Nullable String contentType;

  /** {@code Location} header, if any. */
  private final @Nullable String location;

  /** Body bytes. */
  private final byte[] body;

  /**
   * Creates the response.
   *
   * @param status the HTTP status
   * @param contentType the {@code Content-Type} header, if any
   * @param location the {@code Location} header, if any
   * @param body the body bytes, copied
   */
  StoredResponse(int status, @Nullable String contentType, @Nullable String location, byte[] body) {
    this.status = status;
    this.contentType = contentType;
    this.location = location;
    this.body = body.clone();
  }

  /**
   * Returns the status.
   *
   * @return the HTTP status
   */
  int status() {
    return status;
  }

  /**
   * Returns the content type.
   *
   * @return the {@code Content-Type} header, if any
   */
  @Nullable String contentType() {
    return contentType;
  }

  /**
   * Returns the location.
   *
   * @return the {@code Location} header, if any
   */
  @Nullable String location() {
    return location;
  }

  /**
   * Returns the body.
   *
   * @return a copy of the body bytes
   */
  byte[] body() {
    return body.clone();
  }
}
