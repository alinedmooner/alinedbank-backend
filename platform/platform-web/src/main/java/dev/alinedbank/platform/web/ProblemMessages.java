package dev.alinedbank.platform.web;

import dev.alinedbank.platform.error.ErrorCategory;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import org.jspecify.annotations.Nullable;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.context.NoSuchMessageException;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.core.io.ClassPathResource;

/**
 * End-user texts of problem details, in the request's language.
 *
 * <p>Looks up the service's own {@code messages*.properties} first, then the platform's {@code
 * alinedbank/problems*.properties}, so a service can add texts for its codes and override the
 * platform's. Keys: {@code problem.<code>.title}, {@code problem.<code>.detail} and {@code
 * problem.category.<category>.title}.
 */
public final class ProblemMessages {

  /** Message bundles, the service's first. */
  private final ResourceBundleMessageSource source;

  /** Creates the lookup over the service's and the platform's bundles. */
  public ProblemMessages() {
    source = new ResourceBundleMessageSource();
    // Only the services that have their own texts get their bundle looked up; a missing bundle
    // would be reported on every problem.
    if (new ClassPathResource("messages.properties").exists()) {
      source.setBasenames("messages", "alinedbank/problems");
    } else {
      source.setBasenames("alinedbank/problems");
    }
    source.setDefaultEncoding(StandardCharsets.UTF_8.name());
    source.setFallbackToSystemLocale(false);
  }

  /**
   * Returns the title of a problem: the code's own title, or the generic title of its category.
   *
   * @param code the problem code
   * @param category the category, for the generic title
   * @param locale the request's locale
   * @return the title
   */
  public String title(String code, ErrorCategory category, Locale locale) {
    String generic =
        text("problem.category." + category.name().toLowerCase(Locale.ROOT) + ".title", locale);
    return text("problem." + code + ".title", List.of(), generic, locale);
  }

  /**
   * Returns the title of a problem raised by the framework rather than a service, such as a
   * malformed body or an unknown path.
   *
   * @param code the problem code
   * @param fallback the text to use if the code has no title
   * @param locale the request's locale
   * @return the title
   */
  public String title(String code, String fallback, Locale locale) {
    return text("problem." + code + ".title", List.of(), fallback, locale);
  }

  /**
   * Returns the detail of a problem.
   *
   * @param code the problem code
   * @param arguments values for the placeholders of the detail
   * @param fallback the text to use if the code has no detail, usually the exception's message
   * @param locale the request's locale
   * @return the detail
   */
  public String detail(String code, List<Object> arguments, String fallback, Locale locale) {
    return text("problem." + code + ".detail", arguments, fallback, locale);
  }

  /**
   * Returns a platform text that must exist.
   *
   * @param key the message key
   * @param locale the request's locale
   * @return the text
   * @throws NoSuchMessageException if the key is missing from every bundle
   */
  public String text(String key, Locale locale) {
    return source.getMessage(key, null, locale);
  }

  /**
   * Resolves a validation error reported by Spring, such as a bean validation failure.
   *
   * @param resolvable the error, with its codes and default message
   * @param locale the request's locale
   * @return the message, or the error's default message when no bundle has one
   */
  public String resolve(MessageSourceResolvable resolvable, Locale locale) {
    try {
      return source.getMessage(resolvable, locale);
    } catch (NoSuchMessageException missing) {
      String fallback = resolvable.getDefaultMessage();
      return fallback == null ? "" : fallback;
    }
  }

  /**
   * Looks up a text with a fallback.
   *
   * @param key the message key
   * @param arguments values for the placeholders
   * @param fallback the text to use if the key is missing
   * @param locale the request's locale
   * @return the text
   */
  private String text(String key, List<Object> arguments, String fallback, Locale locale) {
    @Nullable String found = source.getMessage(key, arguments.toArray(), null, locale);
    return found == null ? fallback : found;
  }
}
