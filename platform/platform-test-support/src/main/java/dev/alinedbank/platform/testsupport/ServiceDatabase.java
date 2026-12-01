package dev.alinedbank.platform.testsupport;

import java.util.Map;

/**
 * Connection details of one service's database in a {@link ServicePostgresContainer}.
 *
 * @param service the service, which names the database and its schema
 * @param jdbcUrl the JDBC URL of the service's database
 * @param ownerUser the role Flyway connects as
 * @param ownerPassword the owner role's password
 * @param appUser the role the service connects as
 * @param appPassword the app role's password
 * @param cdcUser the role Debezium connects as
 * @param cdcPassword the CDC role's password
 */
public record ServiceDatabase(
    String service,
    String jdbcUrl,
    String ownerUser,
    String ownerPassword,
    String appUser,
    String appPassword,
    String cdcUser,
    String cdcPassword) {

  /**
   * Returns the Spring Boot properties that connect a service to this database the way it runs in
   * every environment: the application as the app role, Flyway as the owner role.
   *
   * <p>Register them with a {@code DynamicPropertyRegistrar} in the service's test configuration.
   *
   * @return property names and values
   */
  public Map<String, String> springProperties() {
    return Map.of(
        "spring.datasource.url", jdbcUrl,
        "spring.datasource.username", appUser,
        "spring.datasource.password", appPassword,
        "spring.flyway.user", ownerUser,
        "spring.flyway.password", ownerPassword);
  }
}
