/**
 * Commit message rules: Conventional Commits with a scope from the list below.
 *
 * Scopes name a Maven module without its suffix (`ledger` for `ledger-service`, `money` for
 * `platform-money`) or a cross-cutting area. Add the scope here in the pull request that adds the
 * module.
 */

/** Scopes allowed in the commit header. */
const SCOPES = [
  // Cross-cutting areas.
  'build',
  'ci',
  'deps',
  'docs',
  'infra',
  'repo',
  // Shared platform libraries.
  'idempotency',
  'messaging',
  'money',
  'observability',
  'outbox',
  'schemas',
  'security',
  'test-support',
  'web',
  // Services.
  'account',
  'backoffice',
  'card',
  'customer',
  'gateway',
  'lending',
  'ledger',
  'notification',
  'payment',
  'risk',
  'simulators',
  // Tooling around the services.
  'e2e',
  'seeder',
];

export default {
  extends: ['@commitlint/config-conventional'],
  rules: {
    'scope-enum': [2, 'always', SCOPES],
    'body-max-line-length': [2, 'always', 100],
  },
};
