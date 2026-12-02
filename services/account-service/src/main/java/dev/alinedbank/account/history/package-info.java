/**
 * The customer's movements: the ledger's entries on their accounts, projected from {@code
 * ledger.entry-posted.v1} and served as the front-end's transaction list. A CQRS read model: only
 * the ledger's events write it.
 */
@NullMarked
package dev.alinedbank.account.history;

import org.jspecify.annotations.NullMarked;
