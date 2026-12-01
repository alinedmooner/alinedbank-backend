package dev.alinedbank.platform.testsupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** The three roles of a service database, and the isolation between two services' databases. */
class ServicePostgresContainerIT {

  private static final ServicePostgresContainer POSTGRES =
      ServicePostgresContainer.forServices("ledger", "account");

  @BeforeAll
  static void start() {
    POSTGRES.start();
  }

  @AfterAll
  static void stop() {
    POSTGRES.stop();
  }

  @Test
  void theOwnerChangesTheSchemaAndTheAppOnlyGetsWhatItIsGranted() throws SQLException {
    ServiceDatabase ledger = POSTGRES.database("ledger");

    try (Connection owner = connect(ledger.jdbcUrl(), ledger.ownerUser(), ledger.ownerPassword());
        Statement sql = owner.createStatement()) {
      sql.execute("CREATE TABLE entry (id bigint PRIMARY KEY)");
      sql.execute("GRANT SELECT, INSERT ON entry TO ledger_app");
    }

    try (Connection app = connect(ledger.jdbcUrl(), ledger.appUser(), ledger.appPassword());
        Statement sql = app.createStatement()) {
      sql.execute("INSERT INTO entry VALUES (1)");
      try (var rows = sql.executeQuery("SELECT count(*) FROM entry")) {
        rows.next();
        assertThat(rows.getLong(1)).isEqualTo(1);
      }
      assertThatThrownBy(() -> sql.execute("UPDATE entry SET id = 2"))
          .isInstanceOf(SQLException.class)
          .hasFieldOrPropertyWithValue("SQLState", "42501");
      assertThatThrownBy(() -> sql.execute("CREATE TABLE sneaky (id int)"))
          .isInstanceOf(SQLException.class)
          .hasFieldOrPropertyWithValue("SQLState", "42501");
    }
  }

  @Test
  void aServiceCannotConnectToAnotherServicesDatabase() {
    ServiceDatabase ledger = POSTGRES.database("ledger");
    ServiceDatabase account = POSTGRES.database("account");

    assertThatThrownBy(
            () -> connect(account.jdbcUrl(), ledger.appUser(), ledger.appPassword()).close())
        .isInstanceOf(SQLException.class)
        .hasMessageContaining("permission denied");
  }

  @Test
  void theCdcRoleCanReplicate() throws SQLException {
    ServiceDatabase ledger = POSTGRES.database("ledger");

    try (Connection cdc = connect(ledger.jdbcUrl(), ledger.cdcUser(), ledger.cdcPassword());
        Statement sql = cdc.createStatement();
        var rows =
            sql.executeQuery("SELECT rolreplication FROM pg_roles WHERE rolname = current_user")) {
      rows.next();
      assertThat(rows.getBoolean(1)).isTrue();
    }
  }

  @Test
  void creatingTheSameDatabaseAgainChangesNothing() throws Exception {
    POSTGRES.createServiceDatabase("ledger");

    ServiceDatabase ledger = POSTGRES.database("ledger");
    try (Connection app = connect(ledger.jdbcUrl(), ledger.appUser(), ledger.appPassword())) {
      assertThat(app.isValid(1)).isTrue();
    }
  }

  @Test
  void rejectsServiceNamesThatAreNotPlainIdentifiers() {
    assertThatThrownBy(() -> POSTGRES.createServiceDatabase("ledger; DROP DATABASE account"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> ServicePostgresContainer.forServices("Ledger"))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void exposesSpringPropertiesThatSeparateFlywayFromTheApplication() {
    ServiceDatabase ledger = POSTGRES.database("ledger");

    assertThat(ledger.springProperties())
        .containsEntry("spring.datasource.url", ledger.jdbcUrl())
        .containsEntry("spring.datasource.username", "ledger_app")
        .containsEntry("spring.flyway.user", "ledger_owner")
        .containsEntry("spring.flyway.password", ledger.ownerPassword())
        .containsKey("spring.datasource.password");
  }

  private static Connection connect(String url, String user, String password) throws SQLException {
    return DriverManager.getConnection(url, user, password);
  }
}
