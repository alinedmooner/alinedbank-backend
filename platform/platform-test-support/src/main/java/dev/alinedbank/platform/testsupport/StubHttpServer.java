package dev.alinedbank.platform.testsupport;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * A stub of another service, or of an authorization server's token endpoint, for integration tests:
 * it answers each configured path with its JSON body and 200, any other path with 404, and records
 * every request so a test can check what a service sent. It uses the JDK's own HTTP server, on the
 * loopback address and a free port.
 */
public final class StubHttpServer {

  /** The server. */
  private final HttpServer server;

  /** Every request received, in order. */
  private final List<Received> received = new CopyOnWriteArrayList<>();

  /**
   * Wraps a server.
   *
   * @param server the server
   */
  private StubHttpServer(HttpServer server) {
    this.server = server;
  }

  /**
   * Starts a stub.
   *
   * @param responses the JSON body to answer, by request path (without query)
   * @return the running stub
   * @throws UncheckedIOException if no port can be opened
   */
  public static StubHttpServer start(Map<String, String> responses) {
    try {
      HttpServer server =
          HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
      StubHttpServer stub = new StubHttpServer(server);
      Map<String, String> answers = Map.copyOf(responses);
      server.createContext("/", exchange -> stub.answer(exchange, answers));
      server.start();
      return stub;
    } catch (IOException failure) {
      throw new UncheckedIOException(failure);
    }
  }

  /**
   * Records a request and answers it.
   *
   * @param exchange the request and its response
   * @param answers the bodies by path
   * @throws IOException if the response cannot be written
   */
  private void answer(HttpExchange exchange, Map<String, String> answers) throws IOException {
    String path = exchange.getRequestURI().getPath();
    received.add(
        new Received(
            exchange.getRequestMethod(),
            path,
            Map.copyOf(exchange.getRequestHeaders()),
            new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
    String body = answers.get(path);
    if (body == null) {
      exchange.sendResponseHeaders(404, -1);
    } else {
      byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
      exchange.getResponseHeaders().add("Content-Type", "application/json");
      exchange.sendResponseHeaders(200, bytes.length);
      exchange.getResponseBody().write(bytes);
    }
    exchange.close();
  }

  /**
   * Returns the stub's base URL.
   *
   * @return {@code http://<loopback>:<port>}
   */
  public String url() {
    return "http://" + server.getAddress().getHostString() + ":" + server.getAddress().getPort();
  }

  /**
   * Returns the requests received on a path.
   *
   * @param path the path, without query
   * @return the requests, in order
   */
  public List<Received> received(String path) {
    return received.stream().filter(request -> request.path().equals(path)).toList();
  }

  /** Forgets every request received. */
  public void clear() {
    received.clear();
  }

  /** Stops the stub at once. */
  public void stop() {
    server.stop(0);
  }

  /**
   * A request as the stub received it.
   *
   * @param method the HTTP method
   * @param path the path, without query
   * @param headers the headers
   * @param body the body, as UTF-8 text
   */
  public record Received(
      String method, String path, Map<String, List<String>> headers, String body) {

    /**
     * Returns the first value of a header, whatever its case.
     *
     * @param name the header
     * @return its value, or an empty string if absent
     */
    public String header(String name) {
      return headers.entrySet().stream()
          .filter(entry -> entry.getKey().equalsIgnoreCase(name))
          .flatMap(entry -> entry.getValue().stream())
          .findFirst()
          .orElse("");
    }
  }
}
