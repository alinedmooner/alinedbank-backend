package dev.alinedbank.platform.web.pagination;

import java.util.List;
import java.util.function.Function;

/**
 * One page of a list: its items and the state needed to fetch the next one.
 *
 * @param <T> the item type
 * @param items the items of this page, at most the requested limit
 * @param page whether more items follow, and the cursor to fetch them; named {@code page} as in the
 *     front-end's contract
 */
public record CursorPage<T>(List<T> items, PageInfo page) {

  /**
   * Copies the items.
   *
   * @param items the items of this page
   * @param page the pagination state
   */
  public CursorPage {
    items = List.copyOf(items);
  }

  /**
   * Builds a page from the rows a query returned when asked for {@code limit + 1} rows: the extra
   * row only tells that another page exists.
   *
   * @param <T> the item type
   * @param rows the rows read, at most {@code limit + 1}
   * @param limit the page size requested
   * @param sortKeyOf the values of an item's sort key, which become the next cursor
   * @return the page
   */
  public static <T> CursorPage<T> of(List<T> rows, int limit, Function<T, List<String>> sortKeyOf) {
    if (rows.size() <= limit) {
      return new CursorPage<>(rows, new PageInfo(null, false));
    }
    List<T> items = rows.subList(0, limit);
    Cursor next = new Cursor(sortKeyOf.apply(items.getLast()));
    return new CursorPage<>(items, new PageInfo(next.value(), true));
  }
}
