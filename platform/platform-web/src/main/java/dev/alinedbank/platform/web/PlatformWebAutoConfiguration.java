package dev.alinedbank.platform.web;

import dev.alinedbank.platform.web.pagination.PageQueryArgumentResolver;
import java.util.List;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Applies the platform's HTTP conventions to a servlet service: problem details for every error and
 * cursor pagination parameters. Registered in {@code
 * META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports}.
 */
@AutoConfiguration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@EnableConfigurationProperties(PlatformWebProperties.class)
public class PlatformWebAutoConfiguration {

  /** Creates the auto-configuration. */
  public PlatformWebAutoConfiguration() {}

  /**
   * Localized problem texts.
   *
   * @return the lookup over the service's and the platform's message bundles
   */
  @Bean
  ProblemMessages problemMessages() {
    return new ProblemMessages();
  }

  /**
   * Translation of exceptions into problem details.
   *
   * @param properties problem type URIs
   * @param messages localized texts
   * @return the advice
   */
  @Bean
  ProblemDetailsAdvice problemDetailsAdvice(
      PlatformWebProperties properties, ProblemMessages messages) {
    return new ProblemDetailsAdvice(properties, messages);
  }

  /**
   * Registration of the {@code PageQuery} parameter resolver.
   *
   * @param messages localized texts for invalid limits
   * @return the MVC configuration
   */
  @Bean
  WebMvcConfigurer platformPaginationConfigurer(ProblemMessages messages) {
    return new WebMvcConfigurer() {
      @Override
      public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
        resolvers.add(new PageQueryArgumentResolver(messages));
      }
    };
  }
}
