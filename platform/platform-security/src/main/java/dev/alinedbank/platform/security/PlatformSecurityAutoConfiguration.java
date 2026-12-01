package dev.alinedbank.platform.security;

import dev.alinedbank.platform.security.web.SecurityProblems;
import dev.alinedbank.platform.security.web.SecurityProblemsAdvice;
import dev.alinedbank.platform.web.ProblemDetailsAdvice;
import jakarta.servlet.DispatcherType;
import java.util.List;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.client.AuthorizedClientServiceOAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.client.RestClient;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Makes every servlet service an OAuth 2.1 resource server and gives it service-to-service clients.
 *
 * <p>The filter chain is stateless, permits only health and info probes without a token, and
 * requires a valid bearer token everywhere else; fine-grained rules are {@code @PreAuthorize} on
 * endpoints. Token validation (signature, issuer, audience, expiry) is Spring Boot's, configured
 * under {@code spring.security.oauth2.resourceserver.jwt}. Ordered before Spring Boot's own web
 * security so its default chain backs off.
 */
@AutoConfiguration(
    beforeName = {
      "org.springframework.boot.security.autoconfigure.web.servlet.ServletWebSecurityAutoConfiguration",
      "org.springframework.boot.security.oauth2.server.resource.autoconfigure.web.OAuth2ResourceServerWebSecurityAutoConfiguration",
      "org.springframework.boot.security.autoconfigure.actuate.web.servlet.ManagementWebSecurityAutoConfiguration"
    },
    afterName = {
      "org.springframework.boot.security.oauth2.client.autoconfigure.OAuth2ClientAutoConfiguration",
      "dev.alinedbank.platform.web.PlatformWebAutoConfiguration"
    })
public class PlatformSecurityAutoConfiguration {

  /** Creates the auto-configuration. */
  public PlatformSecurityAutoConfiguration() {}

  /** Web security for servlet services. */
  @Configuration(proxyBeanMethods = false)
  @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
  @EnableMethodSecurity
  static class ResourceServer {

    /** Creates the configuration. */
    ResourceServer() {}

    /**
     * The service's security filter chain.
     *
     * @param http the builder
     * @param resolver Spring MVC's exception resolver, which renders problem details
     * @return the chain
     * @throws Exception if the builder fails
     */
    @Bean
    @ConditionalOnMissingBean(SecurityFilterChain.class)
    SecurityFilterChain platformSecurityFilterChain(
        HttpSecurity http, @Qualifier("handlerExceptionResolver") HandlerExceptionResolver resolver)
        throws Exception {
      SecurityProblems problems = new SecurityProblems(resolver);
      return http.sessionManagement(
              session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
          // Bearer tokens are not sent automatically by browsers; CSRF is the BFF's concern.
          .csrf(csrf -> csrf.disable())
          .requestCache(cache -> cache.disable())
          .authorizeHttpRequests(requests ->
              requests
                  .dispatcherTypeMatchers(DispatcherType.ERROR)
                  .permitAll()
                  // Probes and the metrics scraper send no token. These endpoints live on the
                  // management port, which is never published: the network protects them.
                  .requestMatchers("/actuator/health/**", "/actuator/info", "/actuator/prometheus")
                  .permitAll()
                  .anyRequest()
                  .authenticated())
          .oauth2ResourceServer(resourceServer ->
              resourceServer
                  .jwt(jwt ->
                      jwt.jwtAuthenticationConverter(new PlatformJwtAuthenticationConverter()))
                  .authenticationEntryPoint(problems)
                  .accessDeniedHandler(problems))
          .exceptionHandling(
              handling -> handling.authenticationEntryPoint(problems).accessDeniedHandler(problems))
          .build();
    }

    /**
     * Translation of security exceptions thrown inside controllers.
     *
     * @param problems the platform's problem details advice
     * @return the advice
     */
    @Bean
    SecurityProblemsAdvice securityProblemsAdvice(ProblemDetailsAdvice problems) {
      return new SecurityProblemsAdvice(problems);
    }

    /**
     * Registration of the {@code CurrentPrincipal} parameter resolver.
     *
     * @return the MVC configuration
     */
    @Bean
    WebMvcConfigurer currentPrincipalConfigurer() {
      return new WebMvcConfigurer() {
        @Override
        public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
          resolvers.add(new CurrentPrincipalArgumentResolver());
        }
      };
    }
  }

  /** Clients for service-to-service calls, when client registrations are configured. */
  @Configuration(proxyBeanMethods = false)
  @ConditionalOnBean(ClientRegistrationRepository.class)
  static class ServiceClients {

    /** Creates the configuration. */
    ServiceClients() {}

    /**
     * The factory of service-to-service clients.
     *
     * @param registrations the configured client registrations
     * @param authorizedClients where obtained tokens are kept
     * @param builders the application's {@code RestClient.Builder}, if any
     * @return the factory
     */
    @Bean
    ServiceRestClients serviceRestClients(
        ClientRegistrationRepository registrations,
        OAuth2AuthorizedClientService authorizedClients,
        ObjectProvider<RestClient.Builder> builders) {
      return new ServiceRestClients(
          new AuthorizedClientServiceOAuth2AuthorizedClientManager(
              registrations, authorizedClients),
          () -> builders.getIfAvailable(RestClient::builder));
    }
  }
}
