package dev.alinedbank.customer.onboarding;

import dev.alinedbank.customer.onboarding.CustomerFile.Verification;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Customers and their KYC file, which only grows. */
@Repository
class OnboardingRepository {

  /** Runs the statements. */
  private final JdbcClient jdbc;

  /**
   * Creates the repository.
   *
   * @param jdbc runs the statements
   */
  OnboardingRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  /**
   * Registers a customer the first time they reach the back-end.
   *
   * @param customer the customer
   */
  void ensureCustomer(UUID customer) {
    jdbc.sql("INSERT INTO customer (id) VALUES (?) ON CONFLICT DO NOTHING")
        .param(customer)
        .update();
  }

  /**
   * Reads a customer's file.
   *
   * @param customer the customer
   * @return the file
   */
  CustomerFile load(UUID customer) {
    Row row =
        jdbc.sql("SELECT status, market_code FROM customer WHERE id = ?")
            .param(customer)
            .query((rs, n) -> new Row(rs.getString("status"), rs.getString("market_code")))
            .single();
    Optional<Details> details =
        jdbc.sql(
                "SELECT * FROM personal_details WHERE customer_id = ?"
                    + " ORDER BY details_version DESC LIMIT 1")
            .param(customer)
            .query((rs, n) ->
                new Details(
                    new PersonalDetails(
                        rs.getString("first_name"),
                        rs.getString("last_name"),
                        rs.getObject("date_of_birth", LocalDate.class),
                        rs.getString("nationality"),
                        rs.getString("tax_id"),
                        new PersonalDetails.Address(
                            rs.getString("address_line1"),
                            rs.getString("address_line2"),
                            rs.getString("city"),
                            rs.getString("postal_code"),
                            rs.getString("region"),
                            rs.getString("country"))),
                    rs.getInt("details_version"),
                    rs.getObject("recorded_at", OffsetDateTime.class).toInstant()))
            .optional();
    Optional<Verification> verification =
        jdbc.sql(
                """
                SELECT v.id, v.provider_session_id, v.provider_url, v.started_at, d.outcome
                FROM identity_verification v
                LEFT JOIN identity_verification_decision d ON d.verification_id = v.id
                WHERE v.customer_id = ? ORDER BY v.started_at DESC LIMIT 1
                """)
            .param(customer)
            .query((rs, n) ->
                new Verification(
                    rs.getObject("id", UUID.class),
                    rs.getString("provider_session_id"),
                    rs.getString("provider_url"),
                    rs.getObject("started_at", OffsetDateTime.class).toInstant(),
                    rs.getString("outcome")))
            .optional();
    Map<String, Consent> consents =
        jdbc
            .sql(
                """
                SELECT DISTINCT ON (document_type) document_type, document_version, accepted_at
                FROM consent WHERE customer_id = ? ORDER BY document_type, accepted_at DESC
                """)
            .param(customer)
            .query((rs, n) ->
                Map.entry(
                    rs.getString("document_type"),
                    new Consent(
                        rs.getString("document_version"),
                        rs.getObject("accepted_at", OffsetDateTime.class).toInstant())))
            .list()
            .stream()
            .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    Optional<Marketing> marketing =
        jdbc.sql(
                "SELECT opted_in, choice_version FROM marketing_preference WHERE customer_id = ?"
                    + " ORDER BY choice_version DESC LIMIT 1")
            .param(customer)
            .query((rs, n) -> new Marketing(rs.getBoolean("opted_in"), rs.getInt("choice_version")))
            .optional();
    Consent terms = consents.get("TERMS");
    Consent privacy = consents.get("PRIVACY");
    Instant consentedAt =
        terms == null || privacy == null
            ? null
            : terms.acceptedAt().isAfter(privacy.acceptedAt())
                ? terms.acceptedAt()
                : privacy.acceptedAt();
    return new CustomerFile(
        customer,
        row.status(),
        row.market(),
        details.map(Details::details).orElse(null),
        details.map(Details::version).orElse(0),
        details.map(Details::recordedAt).orElse(null),
        verification.orElse(null),
        terms == null ? null : terms.version(),
        privacy == null ? null : privacy.version(),
        consentedAt,
        marketing.map(Marketing::optedIn).orElse(false),
        marketing.map(Marketing::version).orElse(0));
  }

  /**
   * Lists the legal documents in effect, one per type.
   *
   * @param today today's date
   * @return the current versions, ordered by type ({@code PRIVACY}, then {@code TERMS})
   */
  List<LegalDocument> currentDocuments(LocalDate today) {
    return jdbc.sql(
            """
            SELECT DISTINCT ON (document_type) document_type, document_version, url
            FROM legal_document WHERE effective_from <= ?
            ORDER BY document_type, effective_from DESC
            """)
        .param(today)
        .query((rs, n) ->
            new LegalDocument(
                rs.getString("document_type"),
                rs.getString("document_version"),
                rs.getString("url")))
        .list();
  }

  /**
   * Saves a new version of the personal details and the market they choose.
   *
   * @param customer the customer
   * @param version the new version
   * @param details the details
   * @param market the market of their address
   * @param at when they were saved
   */
  void saveDetails(UUID customer, int version, PersonalDetails details, String market, Instant at) {
    jdbc.sql(
            """
            INSERT INTO personal_details
              (customer_id, details_version, first_name, last_name, date_of_birth, nationality, tax_id,
               address_line1, address_line2, city, postal_code, region, country, recorded_at)
            VALUES (:customer, :version, :firstName, :lastName, :born, :nationality, :taxId, :line1,
                    :line2, :city, :postalCode, :region, :country, :at)
            """)
        .param("customer", customer)
        .param("version", version)
        .param("firstName", details.firstName())
        .param("lastName", details.lastName())
        .param("born", details.dateOfBirth())
        .param("nationality", details.nationality())
        .param("taxId", details.taxId())
        .param("line1", details.address().line1())
        .param("line2", details.address().line2(), Types.VARCHAR)
        .param("city", details.address().city())
        .param("postalCode", details.address().postalCode())
        .param("region", details.address().region(), Types.VARCHAR)
        .param("country", details.address().country())
        .param("at", utc(at))
        .update();
    jdbc.sql("UPDATE customer SET market_code = ? WHERE id = ?")
        .param(market)
        .param(customer)
        .update();
  }

  /**
   * Records a verification started at the provider.
   *
   * @param customer the customer
   * @param verification the verification
   */
  void saveVerification(UUID customer, Verification verification) {
    jdbc.sql(
            """
            INSERT INTO identity_verification (id, customer_id, provider_session_id, provider_url, started_at)
            VALUES (:id, :customer, :session, :url, :startedAt)
            """)
        .param("id", verification.id())
        .param("customer", customer)
        .param("session", verification.sessionId())
        .param("url", verification.providerUrl(), Types.VARCHAR)
        .param("startedAt", utc(verification.startedAt()))
        .update();
  }

  /**
   * Finds a verification by the provider's session.
   *
   * @param sessionId the session
   * @return the verification with its decision, or empty
   */
  Optional<Verification> verification(String sessionId) {
    return jdbc.sql(
            """
            SELECT v.id, v.provider_session_id, v.provider_url, v.started_at, d.outcome
            FROM identity_verification v
            LEFT JOIN identity_verification_decision d ON d.verification_id = v.id
            WHERE v.provider_session_id = ?
            """)
        .param(sessionId)
        .query((rs, n) ->
            new Verification(
                rs.getObject("id", UUID.class),
                rs.getString("provider_session_id"),
                rs.getString("provider_url"),
                rs.getObject("started_at", OffsetDateTime.class).toInstant(),
                rs.getString("outcome")))
        .optional();
  }

  /**
   * Records a decision, unless the verification already has one.
   *
   * @param verification the verification
   * @param outcome the decision
   * @param reason the provider's reason, if any
   * @param at when it arrived
   * @return {@code true} if recorded
   */
  boolean saveDecision(UUID verification, String outcome, @Nullable String reason, Instant at) {
    return jdbc.sql(
                """
                INSERT INTO identity_verification_decision (verification_id, outcome, reason, decided_at)
                VALUES (:verification, :outcome, :reason, :at) ON CONFLICT DO NOTHING
                """)
            .param("verification", verification)
            .param("outcome", outcome)
            .param("reason", reason, Types.VARCHAR)
            .param("at", utc(at))
            .update()
        == 1;
  }

  /**
   * Records the documents accepted and the marketing choice.
   *
   * @param customer the customer
   * @param terms the version of the terms
   * @param privacy the version of the privacy policy
   * @param marketing the marketing choice
   * @param marketingVersion the new version of the choice
   * @param at when they accepted
   */
  void saveConsents(
      UUID customer,
      String terms,
      String privacy,
      boolean marketing,
      int marketingVersion,
      Instant at) {
    for (Map.Entry<String, String> document :
        Map.of("TERMS", terms, "PRIVACY", privacy).entrySet()) {
      jdbc.sql(
              """
              INSERT INTO consent (customer_id, document_type, document_version, accepted_at)
              VALUES (:customer, :type, :version, :at) ON CONFLICT DO NOTHING
              """)
          .param("customer", customer)
          .param("type", document.getKey())
          .param("version", document.getValue())
          .param("at", utc(at))
          .update();
    }
    jdbc.sql(
            """
            INSERT INTO marketing_preference (customer_id, choice_version, opted_in, recorded_at)
            VALUES (:customer, :version, :optedIn, :at)
            """)
        .param("customer", customer)
        .param("version", marketingVersion)
        .param("optedIn", marketing)
        .param("at", utc(at))
        .update();
  }

  /**
   * Changes a customer's status and records the change.
   *
   * @param customer the customer
   * @param from the status they must have
   * @param to the new status
   * @return {@code true} if they had the expected status and it changed
   */
  boolean changeStatus(UUID customer, String from, String to) {
    boolean changed =
        jdbc.sql("UPDATE customer SET status = :to WHERE id = :id AND status = :from")
                .param("to", to)
                .param("id", customer)
                .param("from", from)
                .update()
            == 1;
    if (changed) {
      jdbc.sql(
              "INSERT INTO customer_status_change (customer_id, from_status, to_status)"
                  + " VALUES (?, ?, ?)")
          .param(customer)
          .param(from)
          .param(to)
          .update();
    }
    return changed;
  }

  /**
   * Converts an instant for PostgreSQL.
   *
   * @param instant the instant
   * @return the same instant at UTC
   */
  private static OffsetDateTime utc(Instant instant) {
    return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
  }

  /**
   * The customer's own columns.
   *
   * @param status their status
   * @param market their market, once known
   */
  private record Row(String status, @Nullable String market) {}

  /**
   * The latest personal details.
   *
   * @param details the details
   * @param version their version
   * @param recordedAt when they were saved
   */
  private record Details(PersonalDetails details, int version, Instant recordedAt) {}

  /**
   * The latest acceptance of a document.
   *
   * @param version the version accepted
   * @param acceptedAt when
   */
  private record Consent(String version, Instant acceptedAt) {}

  /**
   * The latest marketing choice.
   *
   * @param optedIn whether marketing is accepted
   * @param version the choice's version
   */
  private record Marketing(boolean optedIn, int version) {}
}
