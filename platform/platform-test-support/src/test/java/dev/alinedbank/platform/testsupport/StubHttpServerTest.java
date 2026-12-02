package dev.alinedbank.platform.testsupport;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * A stub of another service for tests: it answers each path with its JSON body, 404 for unknown
 * paths, and records every request it receives.
 */
class StubHttpServerTest {

  @Test
  void answersEachPathAndRecordsWhatItReceived() throws Exception {
    StubHttpServer stub = StubHttpServer.start(Map.of("/hello", "{\"hello\": \"world\"}"));
    try (HttpClient client = HttpClient.newHttpClient()) {
      HttpResponse<String> found =
          client.send(
              HttpRequest.newBuilder(URI.create(stub.url() + "/hello"))
                  .header("Authorization", "Bearer t")
                  .POST(HttpRequest.BodyPublishers.ofString("ping"))
                  .build(),
              HttpResponse.BodyHandlers.ofString());
      HttpResponse<String> missing =
          client.send(
              HttpRequest.newBuilder(URI.create(stub.url() + "/nothing")).GET().build(),
              HttpResponse.BodyHandlers.ofString());

      assertThat(found.statusCode()).isEqualTo(200);
      assertThat(found.body()).isEqualTo("{\"hello\": \"world\"}");
      assertThat(missing.statusCode()).isEqualTo(404);
      StubHttpServer.Received received = stub.received("/hello").getFirst();
      assertThat(received.method()).isEqualTo("POST");
      assertThat(received.body()).isEqualTo("ping");
      assertThat(received.header("authorization")).isEqualTo("Bearer t");
      assertThat(received.header("X-Absent")).isEmpty();
      stub.clear();
      assertThat(stub.received("/hello")).isEmpty();
    } finally {
      stub.stop();
    }
  }
}
