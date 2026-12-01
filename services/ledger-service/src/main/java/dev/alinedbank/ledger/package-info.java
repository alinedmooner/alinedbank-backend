/**
 * The ledger service: the bank's double-entry book of record and the only service that moves money.
 *
 * <p>Built as ports and adapters. {@code domain} holds the accounting rules in plain Java; {@code
 * application} holds the use cases and the ports they need; {@code adapter.in.web} exposes them
 * over the internal HTTP API; {@code adapter.out.persistence} implements the ports on PostgreSQL.
 * This package only boots the application.
 */
@NullMarked
package dev.alinedbank.ledger;

import org.jspecify.annotations.NullMarked;
