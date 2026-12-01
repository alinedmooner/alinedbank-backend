package dev.alinedbank.platform.money;

/** The kinds of account identifier the bank issues and accepts. */
public enum AccountIdentifierKind {
  /** International Bank Account Number (ISO 13616), used in Spain and the rest of SEPA. */
  IBAN,
  /** Clave Bancaria Estandarizada, the 18-digit account number used in Mexico. */
  CLABE
}
