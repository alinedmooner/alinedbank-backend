package dev.alinedbank.platform.outbox;

import org.apache.avro.util.ClassSecurityValidator;

/**
 * Avro only instantiates classes it has been told to trust, to stop a crafted schema from loading
 * arbitrary classes. The classes generated from {@code schemas/} live in {@code
 * dev.alinedbank.events}; this adds that package, and nothing else, to Avro's defaults.
 */
public final class TrustedEventClasses {

  /** Package of every generated event class. */
  private static final String EVENTS_PACKAGE = EventSchemaRules.NAMESPACE;

  /** Not instantiable. */
  private TrustedEventClasses() {}

  /** Trusts the event package. Idempotent; call before the first event is read or written. */
  public static void install() {
    ClassSecurityValidator.setGlobal(
        ClassSecurityValidator.composite(
            ClassSecurityValidator.DEFAULT, type -> EVENTS_PACKAGE.equals(type.getPackageName())));
  }
}
