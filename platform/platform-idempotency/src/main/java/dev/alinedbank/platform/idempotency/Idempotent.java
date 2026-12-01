package dev.alinedbank.platform.idempotency;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a controller method that moves money or otherwise must not run twice for one user intent.
 * Requests to it must carry an {@code Idempotency-Key} header with a UUID; repeats with the same
 * key and payload get the first response.
 */
@Documented
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface Idempotent {}
