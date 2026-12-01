/**
 * The ledger's internal HTTP API, under {@code /internal/v1}. Only other services call it, with
 * their own client-credentials tokens and the {@code ledger:*} scopes; the BFF never routes to it.
 */
@NullMarked
package dev.alinedbank.ledger.adapter.in.web;

import org.jspecify.annotations.NullMarked;
