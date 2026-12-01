/**
 * Test infrastructure shared by every module: a clock tests can move, architecture rules that keep
 * the code base consistent, and PostgreSQL containers set up the same way as local development.
 *
 * <p>Modules depend on this one with {@code test} scope only.
 */
@NullMarked
package dev.alinedbank.platform.testsupport;

import org.jspecify.annotations.NullMarked;
