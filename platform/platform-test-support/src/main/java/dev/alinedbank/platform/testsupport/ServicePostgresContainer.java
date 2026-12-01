package dev.alinedbank.platform.testsupport;

import com.github.dockerjava.api.command.InspectContainerResponse;
import java.io.IOException;
import java.util.List;
import java.util.regex.Pattern;
import org.testcontainers.containers.Container.ExecResult;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.MountableFile;

/**
 * A PostgreSQL container with one database per service, each with its owner, app and CDC roles,
 * created by the same {@code infra/postgres/create-service-database.sh} that Docker Compose runs.
 *
 * <p>Logical replication is enabled so Debezium can stream outbox tables. Durability settings are
 * relaxed because the data is thrown away with the container.
 */
public final class ServicePostgresContainer extends PostgreSQLContainer {

  /** Where the creation script is copied inside the container. */
  private static final String SCRIPT = "/opt/alinedbank/create-service-database.sh";

  /** Classpath location of the creation script, packaged from {@code infra/postgres}. */
  private static final String SCRIPT_RESOURCE = "alinedbank/postgres/create-service-database.sh";

  /** Service names the script accepts. */
  private static final Pattern SERVICE = Pattern.compile("[a-z][a-z0-9_]{0,40}");

  /** File mode that makes the copied script executable. */
  private static final int EXECUTABLE = 0755;

  /** The services whose databases are created when the container starts. */
  private final List<String> services;

  /**
   * Creates the container.
   *
   * @param services the services whose databases are created when it starts
   */
  private ServicePostgresContainer(List<String> services) {
    super(ContainerImages.POSTGRES);
    this.services = services;
    withCopyFileToContainer(
        MountableFile.forClasspathResource(SCRIPT_RESOURCE, EXECUTABLE), SCRIPT);
    withCommand(
        "postgres", "-c", "wal_level=logical", "-c", "fsync=off", "-c", "synchronous_commit=off");
  }

  /**
   * Creates a container that holds the databases of the given services.
   *
   * @param services service names: lower-case letters, digits and underscores, for example {@code
   *     ledger}
   * @return the container, not started
   * @throws IllegalArgumentException if a name is not a plain identifier
   */
  public static ServicePostgresContainer forServices(String... services) {
    List<String> names = List.of(services);
    names.forEach(ServicePostgresContainer::requireValidName);
    return new ServicePostgresContainer(names);
  }

  /**
   * Returns the connection details of a service's database.
   *
   * @param service the service
   * @return its database URL and the credentials of its three roles
   */
  public ServiceDatabase database(String service) {
    requireValidName(service);
    return new ServiceDatabase(
        service,
        "jdbc:postgresql://" + getHost() + ":" + getMappedPort(POSTGRESQL_PORT) + "/" + service,
        service + "_owner",
        passwordOf(service + "_owner"),
        service + "_app",
        passwordOf(service + "_app"),
        service + "_cdc",
        passwordOf(service + "_cdc"));
  }

  /**
   * Runs the creation script for a service in the running container. Idempotent.
   *
   * @param service the service
   * @throws IllegalArgumentException if the name is not a plain identifier
   * @throws IllegalStateException if the script fails
   */
  public void createServiceDatabase(String service) {
    requireValidName(service);
    ExecResult result;
    try {
      result =
          execInContainer(
              "env",
              "OWNER_PASSWORD=" + passwordOf(service + "_owner"),
              "APP_PASSWORD=" + passwordOf(service + "_app"),
              "CDC_PASSWORD=" + passwordOf(service + "_cdc"),
              SCRIPT,
              service);
    } catch (IOException failure) {
      throw new IllegalStateException("Could not run " + SCRIPT + " for " + service, failure);
    } catch (InterruptedException interrupted) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Interrupted while creating " + service, interrupted);
    }
    if (result.getExitCode() != 0) {
      throw new IllegalStateException(
          "Creating the database of " + service + " failed: " + result.getStderr());
    }
  }

  @Override
  protected void containerIsStarted(InspectContainerResponse containerInfo) {
    super.containerIsStarted(containerInfo);
    services.forEach(this::createServiceDatabase);
  }

  /**
   * Returns the test password of a role. Tests only: it is derived from the role name.
   *
   * @param role the role
   * @return its password
   */
  private static String passwordOf(String role) {
    return role + "-test-password";
  }

  /**
   * Fails unless a service name is a plain identifier, so it can never inject SQL or shell.
   *
   * @param service the name to check
   */
  private static void requireValidName(String service) {
    if (!SERVICE.matcher(service).matches()) {
      throw new IllegalArgumentException("Not a valid service name: " + service);
    }
  }
}
