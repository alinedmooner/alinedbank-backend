/**
 * Cursor pagination, as the front-end's {@code contracts/conventions.md} defines it.
 *
 * <p>A controller takes a {@link dev.alinedbank.platform.web.pagination.PageQuery} parameter, built
 * from the {@code cursor} and {@code limit} query parameters; the query reads {@code limit + 1}
 * rows after the cursor's position; {@link dev.alinedbank.platform.web.pagination.CursorPage#of}
 * keeps {@code limit} of them and issues the next cursor. Offsets are not used: lists of
 * transactions change while they are being read.
 */
@NullMarked
package dev.alinedbank.platform.web.pagination;

import org.jspecify.annotations.NullMarked;
