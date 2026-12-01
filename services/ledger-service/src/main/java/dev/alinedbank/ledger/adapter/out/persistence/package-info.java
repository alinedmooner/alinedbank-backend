/**
 * The ledger's ports implemented on PostgreSQL with Spring's {@code JdbcClient}. The ledger does
 * not use JPA: its tables are append-only and its writes rely on explicit locking and {@code ON
 * CONFLICT}, which plain SQL expresses directly.
 */
@NullMarked
package dev.alinedbank.ledger.adapter.out.persistence;

import org.jspecify.annotations.NullMarked;
