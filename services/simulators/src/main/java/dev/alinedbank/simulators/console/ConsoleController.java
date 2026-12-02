package dev.alinedbank.simulators.console;

import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Serves the console at the simulators' root: one static page that lists the text messages the bank
 * sent (one-time codes among them) and sends credit transfers from another bank through the rail.
 * It only calls the simulators' own endpoints.
 */
@RestController
class ConsoleController {

  /** The page. */
  private static final Resource PAGE = new ClassPathResource("console/index.html");

  /** Creates the controller. */
  ConsoleController() {}

  /**
   * Returns the console.
   *
   * @return the page, as HTML
   */
  @GetMapping("/")
  ResponseEntity<Resource> console() {
    return ResponseEntity.ok().contentType(MediaType.TEXT_HTML).body(PAGE);
  }
}
