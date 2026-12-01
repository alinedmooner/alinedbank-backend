package dev.alinedbank.platform.web.pagination;

import org.jspecify.annotations.Nullable;

/**
 * What page of a list a client asked for: a controller method parameter, filled from the {@code
 * cursor} and {@code limit} query parameters by {@link PageQueryArgumentResolver}.
 *
 * @param cursor where to continue, or {@code null} for the first page
 * @param limit how many items to return, between {@value #MIN_LIMIT} and {@value #MAX_LIMIT}
 */
public record PageQuery(@Nullable Cursor cursor, int limit) {

  /** Page size when the client does not ask for one. */
  public static final int DEFAULT_LIMIT = 20;

  /** Smallest page size. */
  public static final int MIN_LIMIT = 1;

  /** Largest page size. */
  public static final int MAX_LIMIT = 100;

  /**
   * Checks the limit.
   *
   * @param cursor where to continue
   * @param limit how many items to return
   * @throws IllegalArgumentException if the limit is out of range
   */
  public PageQuery {
    if (limit < MIN_LIMIT || limit > MAX_LIMIT) {
      throw new IllegalArgumentException("limit must be between 1 and 100: " + limit);
    }
  }

  /**
   * Returns how many rows a query should read: one more than the limit, to know whether another
   * page follows.
   *
   * @return {@code limit + 1}
   */
  public int rowsToFetch() {
    return limit + 1;
  }
}
