/**
 * Commit message rules: Conventional Commits with a scope from the list below, and no attribution
 * of the change to an AI assistant.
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

/** Trailers and footers that credit an AI assistant with the change. */
const AI_ATTRIBUTION = [
  /^co-authored-by:.*\b(claude|anthropic|copilot|chatgpt|openai|gpt-\d|gemini|cursor|codeium|devin)\b/im,
  /^co-authored-by:.*noreply@anthropic\.com/im,
  /generated (with|by) .*\b(claude|copilot|chatgpt|gpt|gemini|cursor|ai)\b/im,
];

export default {
  extends: ['@commitlint/config-conventional'],
  plugins: [
    {
      rules: {
        /**
         * Rejects commit messages that attribute the change to an AI assistant.
         *
         * @param {{raw?: string}} commit the parsed commit
         * @returns {[boolean, string]} whether the message is valid, and why not
         */
        'no-ai-attribution': (commit) => {
          const raw = commit.raw ?? '';
          const found = AI_ATTRIBUTION.some((pattern) => pattern.test(raw));
          return [!found, 'commit messages must not attribute the change to an AI assistant'];
        },
      },
    },
  ],
  rules: {
    'scope-enum': [2, 'always', SCOPES],
    'body-max-line-length': [2, 'always', 100],
    'no-ai-attribution': [2, 'always'],
  },
};
