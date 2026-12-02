package dev.alinedbank.platform.web.pagination;

import static org.assertj.core.api.Assertions.assertThat;

import dev.alinedbank.platform.web.PlatformWebAutoConfiguration;
import dev.alinedbank.platform.web.TestController;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

/**
 * Cursor pagination over HTTP: {@code cursor} and {@code limit} in, {@code page} out, as the
 * front-end's TransactionPage names it.
 */
@WebMvcTest(TestController.class)
@ImportAutoConfiguration(PlatformWebAutoConfiguration.class)
class PaginationTest {

  @Autowired MockMvcTester mvc;

  @Test
  void returnsTwentyItemsByDefaultWithACursorToTheNextPage() {
    assertThat(mvc.get().uri("/test/items"))
        .hasStatusOk()
        .bodyJson()
        .satisfies(body -> {
          assertThat(body).extractingPath("$.items.length()").isEqualTo(20);
          assertThat(body).extractingPath("$.page.hasMore").isEqualTo(true);
          assertThat(body).extractingPath("$.page.nextCursor").isEqualTo(Cursor.of("20").value());
        });
  }

  @Test
  void followsTheCursorToTheLastPage() {
    assertThat(mvc.get().uri("/test/items?limit=30&cursor={c}", Cursor.of("20").value()))
        .hasStatusOk()
        .bodyJson()
        .satisfies(body -> {
          assertThat(body).extractingPath("$.items[0]").isEqualTo("20");
          assertThat(body).extractingPath("$.items.length()").isEqualTo(25);
          assertThat(body).extractingPath("$.page.hasMore").isEqualTo(false);
          assertThat(body).extractingPath("$.page.nextCursor").isNull();
        });
  }

  @Test
  void rejectsALimitOutsideOneToAHundred() {
    for (String limit : new String[] {"0", "101", "-1", "ten"}) {
      assertThat(mvc.get().uri("/test/items?limit={l}", limit))
          .hasStatus(400)
          .bodyJson()
          .satisfies(body -> {
            assertThat(body).extractingPath("$.code").isEqualTo("invalid_query_parameter");
            assertThat(body).extractingPath("$.errors[0].field").isEqualTo("limit");
          });
    }
  }

  @Test
  void rejectsACursorItDidNotIssue() {
    assertThat(mvc.get().uri("/test/items?cursor=%%%"))
        .hasStatus(400)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("invalid_cursor");
  }
}
