package dev.alinedbank.platform.idempotency;

import java.util.Arrays;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Keys and stored responses in the service's database ({@code idempotency_key} and {@code
 * idempotent_response}). Every operation runs in its own short transaction, independent of the
 * endpoint's.
 */
class IdempotencyStore {

  /** Reads and writes the tables. */
  private final JdbcClient jdbc;

  /** Opens a new transaction per operation. */
  private final TransactionTemplate transactions;

  /** Lease of claims. */
  private final IdempotencyProperties properties;

  /**
   * Creates the store.
   *
   * @param jdbc reads and writes the tables
   * @param transactions opens a new transaction per operation
   * @param properties the lease of claims
   */
  IdempotencyStore(
      JdbcClient jdbc, TransactionTemplate transactions, IdempotencyProperties properties) {
    this.jdbc = jdbc;
    this.transactions = transactions;
    this.properties = properties;
  }

  /**
   * Claims a key for a request, or tells why it cannot.
   *
   * @param scope the caller the key belongs to
   * @param key the key
   * @param fingerprint the request's fingerprint
   * @param method the HTTP method
   * @param path the request target
   * @return the outcome
   */
  Claim claim(String scope, UUID key, byte[] fingerprint, String method, String path) {
    Claim outcome = transactions.execute(status -> attempt(scope, key, fingerprint, method, path));
    if (outcome == null) {
      throw new IllegalStateException("The idempotency claim returned no outcome");
    }
    return outcome;
  }

  /**
   * Stores the response of a claimed request.
   *
   * @param scope the caller
   * @param key the key
   * @param response the response to replay
   */
  void complete(String scope, UUID key, StoredResponse response) {
    transactions.executeWithoutResult(status ->
        jdbc.sql(
                """
                INSERT INTO idempotent_response (scope, client_key, status_code, content_type, location_header, body)
                VALUES (:scope, :key, :status, :contentType, :location, :body)
                """)
            .param("scope", scope)
            .param("key", key)
            .param("status", response.status())
            .param("contentType", response.contentType())
            .param("location", response.location())
            .param("body", response.body())
            .update());
  }

  /**
   * Gives a key back after a failure that must not be replayed, so a retry runs again.
   *
   * @param scope the caller
   * @param key the key
   */
  void release(String scope, UUID key) {
    transactions.executeWithoutResult(status ->
        jdbc.sql(
                """
                DELETE FROM idempotency_key k
                WHERE k.scope = :scope AND k.client_key = :key
                  AND NOT EXISTS (
                    SELECT 1 FROM idempotent_response r WHERE r.scope = k.scope AND r.client_key = k.client_key)
                """)
            .param("scope", scope)
            .param("key", key)
            .update());
  }

  /**
   * One attempt at claiming, inside a transaction.
   *
   * @param scope the caller
   * @param key the key
   * @param fingerprint the request's fingerprint
   * @param method the HTTP method
   * @param path the request target
   * @return the outcome
   */
  private Claim attempt(String scope, UUID key, byte[] fingerprint, String method, String path) {
    int inserted =
        jdbc.sql(
                """
                INSERT INTO idempotency_key (scope, client_key, request_hash, http_method, request_path, locked_until)
                VALUES (:scope, :key, :hash, :method, :path, now() + make_interval(secs => :lease))
                ON CONFLICT (scope, client_key) DO NOTHING
                """)
            .param("scope", scope)
            .param("key", key)
            .param("hash", fingerprint)
            .param("method", method)
            .param("path", path)
            .param("lease", properties.lease().toMillis() / 1000.0)
            .update();
    if (inserted == 1) {
      return new Claim.Claimed();
    }
    // The row exists: lock it so concurrent repeats decide one after the other.
    return jdbc.sql(
            """
            SELECT k.request_hash, k.locked_until > now() AS locked,
                   r.status_code, r.content_type, r.location_header, r.body
            FROM idempotency_key k
            LEFT JOIN idempotent_response r ON r.scope = k.scope AND r.client_key = k.client_key
            WHERE k.scope = :scope AND k.client_key = :key
            FOR UPDATE OF k
            """)
        .param("scope", scope)
        .param("key", key)
        .query((row, number) -> {
          if (!Arrays.equals(row.getBytes("request_hash"), fingerprint)) {
            return (Claim) new Claim.Reused();
          }
          byte[] body = row.getBytes("body");
          if (body != null) {
            return new Claim.Replay(
                new StoredResponse(
                    row.getInt("status_code"),
                    row.getString("content_type"),
                    row.getString("location_header"),
                    body));
          }
          return row.getBoolean("locked") ? new Claim.InProgress() : takeOver(scope, key);
        })
        .optional()
        // Released or purged between the insert and the select: claim again.
        .orElseGet(() -> attempt(scope, key, fingerprint, method, path));
  }

  /**
   * Takes over a claim whose lease expired without a response: its request is presumed dead.
   *
   * @param scope the caller
   * @param key the key
   * @return a successful claim
   */
  private Claim takeOver(String scope, UUID key) {
    jdbc.sql(
            """
            UPDATE idempotency_key SET locked_until = now() + make_interval(secs => :lease)
            WHERE scope = :scope AND client_key = :key
            """)
        .param("lease", properties.lease().toMillis() / 1000.0)
        .param("scope", scope)
        .param("key", key)
        .update();
    return new Claim.Claimed();
  }
}
