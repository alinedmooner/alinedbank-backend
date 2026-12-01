package dev.alinedbank.platform.web;

import java.net.URI;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings of the platform's HTTP conventions, under {@code alinedbank.web}.
 *
 * @param problemTypeBase base URI of problem types; the code, in kebab case, is appended to it
 */
@ConfigurationProperties("alinedbank.web")
public record PlatformWebProperties(URI problemTypeBase) {

  /** Problem type base used when none is configured. */
  static final URI DEFAULT_PROBLEM_TYPE_BASE = URI.create("https://alinedbank.example/problems/");

  /**
   * Applies the default and makes sure the base ends with a slash, so codes resolve under it.
   *
   * @param problemTypeBase the configured base, or {@code null} for the default
   */
  public PlatformWebProperties(@Nullable URI problemTypeBase) {
    URI base = problemTypeBase == null ? DEFAULT_PROBLEM_TYPE_BASE : problemTypeBase;
    this.problemTypeBase = base.toString().endsWith("/") ? base : URI.create(base.toString() + "/");
  }

  /**
   * Returns the problem type URI of a code.
   *
   * @param code the {@code snake_case} problem code
   * @return the base followed by the code in kebab case, for example {@code
   *     https://alinedbank.example/problems/insufficient-funds}
   */
  public URI problemType(String code) {
    return problemTypeBase.resolve(code.replace('_', '-'));
  }
}
