package dev.alinedbank.platform.web.pagination;

import dev.alinedbank.platform.error.DomainException;
import dev.alinedbank.platform.error.ErrorCategory;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

/**
 * The position after the last item of a page, as an opaque token for the client.
 *
 * <p>The parts are the values of the sort key of the last item, for example its timestamp and id.
 * They are written as length-prefixed UTF-8 text ({@code 20:2026-12-01T09:00:00Z6:txn_42}) and
 * encoded in URL-safe Base64, so any text survives and the client cannot read or build one without
 * effort. A cursor does not grant access to anything: queries still check ownership.
 *
 * @param parts the values of the sort key, at least one
 */
public record Cursor(List<String> parts) {

  /** Code of the problem for a cursor that was not issued by the service. */
  static final String INVALID = "invalid_cursor";

  /**
   * Copies the parts.
   *
   * @param parts the values of the sort key
   * @throws IllegalArgumentException if there are no parts
   */
  public Cursor {
    if (parts.isEmpty()) {
      throw new IllegalArgumentException("A cursor needs at least one part");
    }
    parts = List.copyOf(parts);
  }

  /**
   * Creates a cursor.
   *
   * @param parts the values of the sort key, at least one
   * @return the cursor
   * @throws IllegalArgumentException if there are no parts
   */
  public static Cursor of(String... parts) {
    return new Cursor(List.of(parts));
  }

  /**
   * Reads a cursor received from a client.
   *
   * @param value the opaque token
   * @return the cursor
   * @throws DomainException with category {@link ErrorCategory#BAD_REQUEST} and code {@code
   *     invalid_cursor} if the token was not issued by {@link #value()}
   */
  public static Cursor parse(String value) {
    try {
      String text =
          StandardCharsets.UTF_8
              .newDecoder()
              .onMalformedInput(CodingErrorAction.REPORT)
              .onUnmappableCharacter(CodingErrorAction.REPORT)
              .decode(ByteBuffer.wrap(Base64.getUrlDecoder().decode(value)))
              .toString();
      return new Cursor(split(text));
    } catch (IllegalArgumentException | CharacterCodingException | IndexOutOfBoundsException bad) {
      throw new DomainException(
          ErrorCategory.BAD_REQUEST, INVALID, "The cursor is not valid; start from the first page");
    }
  }

  /**
   * Returns the opaque token to send to the client.
   *
   * @return URL-safe Base64 without padding
   */
  public String value() {
    StringBuilder text = new StringBuilder();
    for (String part : parts) {
      text.append(part.length()).append(':').append(part);
    }
    return Base64.getUrlEncoder()
        .withoutPadding()
        .encodeToString(text.toString().getBytes(StandardCharsets.UTF_8));
  }

  /**
   * Splits length-prefixed text back into its parts.
   *
   * @param text the decoded token
   * @return the parts
   * @throws IllegalArgumentException if the text is not a sequence of length-prefixed parts
   */
  private static List<String> split(String text) {
    List<String> parts = new ArrayList<>();
    int position = 0;
    while (position < text.length()) {
      int colon = text.indexOf(':', position);
      if (colon <= position) {
        throw new IllegalArgumentException("Missing length");
      }
      int length = Integer.parseInt(text.substring(position, colon));
      int end = colon + 1 + length;
      if (length < 0 || end > text.length()) {
        throw new IllegalArgumentException("Truncated part");
      }
      parts.add(text.substring(colon + 1, end));
      position = end;
    }
    return parts;
  }
}
