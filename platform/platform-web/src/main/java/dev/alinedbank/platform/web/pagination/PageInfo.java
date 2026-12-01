package dev.alinedbank.platform.web.pagination;

import org.jspecify.annotations.Nullable;

/**
 * Pagination state returned with every list, as {@code PageInfo} in the API contract.
 *
 * @param nextCursor the cursor of the next page, {@code null} on the last page
 * @param hasMore whether another page follows
 */
public record PageInfo(@Nullable String nextCursor, boolean hasMore) {}
