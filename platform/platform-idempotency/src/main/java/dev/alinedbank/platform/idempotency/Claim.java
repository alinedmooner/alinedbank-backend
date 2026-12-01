package dev.alinedbank.platform.idempotency;

/** What happened when a request tried to claim its key. */
sealed interface Claim {

  /** The key is this request's: run the endpoint and store its response. */
  record Claimed() implements Claim {}

  /**
   * The key was used before for the same request, which completed: replay its response.
   *
   * @param response the stored response
   */
  record Replay(StoredResponse response) implements Claim {}

  /** The key was used before for another payload. */
  record Reused() implements Claim {}

  /** The first request with the key is still running. */
  record InProgress() implements Claim {}
}
