package dev.alinedbank.platform.web.pagination;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.alinedbank.platform.error.DomainException;
import dev.alinedbank.platform.error.ErrorCategory;
import java.util.List;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.AlphaChars;
import net.jqwik.api.constraints.Chars;
import net.jqwik.api.constraints.NumericChars;
import net.jqwik.api.constraints.Size;
import net.jqwik.api.constraints.StringLength;
import org.junit.jupiter.api.Test;

class CursorTest {

  @Property
  void decodingAnIssuedCursorGivesBackItsParts(
      @ForAll @Size(min = 1, max = 4) List<
                  @StringLength(max = 40) @AlphaChars @NumericChars
                  @Chars({':', '-', '_', '.', 'ñ'}) String>
              parts) {
    Cursor cursor = Cursor.of(parts.toArray(String[]::new));

    assertThat(Cursor.parse(cursor.value()).parts()).isEqualTo(parts);
    assertThat(cursor.value()).matches("[A-Za-z0-9_-]+");
  }

  @Test
  void isOpaqueToClients() {
    assertThat(Cursor.of("2026-12-01T09:00:00Z", "txn_42").value())
        .doesNotContain("txn_42")
        .doesNotContain("2026");
  }

  @Test
  void rejectsTextItDidNotIssue() {
    for (String text : new String[] {"%%%", "", "bm90IGEgY3Vyc29y", "AAAA"}) {
      assertThatThrownBy(() -> Cursor.parse(text))
          .isInstanceOf(DomainException.class)
          .satisfies(failure -> {
            DomainException domain = (DomainException) failure;
            assertThat(domain.category()).isEqualTo(ErrorCategory.BAD_REQUEST);
            assertThat(domain.code()).isEqualTo("invalid_cursor");
          });
    }
  }

  @Test
  void needsAtLeastOnePart() {
    assertThatThrownBy(Cursor::of).isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void aPageKnowsWhetherMoreRowsFollow() {
    CursorPage<String> full = CursorPage.of(List.of("a", "b", "c"), 2, row -> List.of(row));
    CursorPage<String> last = CursorPage.of(List.of("a", "b"), 2, row -> List.of(row));

    assertThat(full.items()).containsExactly("a", "b");
    assertThat(full.pageInfo().hasMore()).isTrue();
    assertThat(full.pageInfo().nextCursor()).isEqualTo(Cursor.of("b").value());
    assertThat(last.items()).containsExactly("a", "b");
    assertThat(last.pageInfo().hasMore()).isFalse();
    assertThat(last.pageInfo().nextCursor()).isNull();
  }
}
