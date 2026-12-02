package dev.alinedbank.simulators;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

/**
 * The simulators' console: one page for a demo, showing the text messages the bank sent and sending
 * credit transfers from another bank through the rail.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ConsoleIT {

  @Autowired MockMvcTester mvc;

  @Test
  void theConsoleIsServedAtTheRoot() {
    assertThat(mvc.get().uri("/"))
        .hasStatusOk()
        .hasContentTypeCompatibleWith(MediaType.TEXT_HTML)
        .bodyText()
        .contains("AlinedBank simulators")
        .contains("/simulator/v1/sms")
        .contains("/simulator/v1/rail/");
  }
}
