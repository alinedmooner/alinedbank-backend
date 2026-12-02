package dev.alinedbank.simulators;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;

/**
 * The simulators stand for the outside world, so their own endpoints take no token; they are only
 * published on the developer's machine. What they send to the bank carries their own tokens.
 */
@Configuration
class SecurityConfiguration {

  /** Creates the configuration. */
  SecurityConfiguration() {}

  /**
   * Opens the simulator endpoints and the probes; nothing else is served.
   *
   * @param http the builder
   * @return the chain
   * @throws Exception if the builder fails
   */
  @Bean
  SecurityFilterChain simulatorSecurity(HttpSecurity http) throws Exception {
    return http.authorizeHttpRequests(requests ->
            requests
                .requestMatchers(
                    "/",
                    "/simulator/**",
                    "/actuator/health/**",
                    "/actuator/info",
                    "/actuator/prometheus",
                    "/error")
                .permitAll()
                .anyRequest()
                .denyAll())
        // Nothing here acts on a browser's session.
        .csrf(csrf -> csrf.disable())
        .build();
  }
}
