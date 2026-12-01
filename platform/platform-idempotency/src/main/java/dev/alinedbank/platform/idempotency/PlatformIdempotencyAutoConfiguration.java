package dev.alinedbank.platform.idempotency;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Applies the {@code Idempotency-Key} rules to {@link Idempotent} endpoints of a servlet service
 * with a database. The service adds {@code classpath:db/platform/idempotency} to its Flyway
 * locations to get the tables.
 */
@AutoConfiguration(
    afterName = {
      "org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration",
      "org.springframework.boot.jdbc.autoconfigure.JdbcClientAutoConfiguration",
      "org.springframework.boot.transaction.autoconfigure.TransactionAutoConfiguration"
    })
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnBean({JdbcClient.class, PlatformTransactionManager.class})
@EnableConfigurationProperties(IdempotencyProperties.class)
@EnableScheduling
public class PlatformIdempotencyAutoConfiguration {

  /** Runs after Spring Security's filter chain, so the caller is known when the key is scoped. */
  private static final int FILTER_ORDER = Ordered.LOWEST_PRECEDENCE - 100;

  /** Creates the auto-configuration. */
  public PlatformIdempotencyAutoConfiguration() {}

  /**
   * Keys and stored responses, each operation in a transaction of its own.
   *
   * @param jdbc reads and writes the tables
   * @param transactionManager the service's database transactions
   * @param properties the lease of claims
   * @return the store
   */
  @Bean
  IdempotencyStore idempotencyStore(
      JdbcClient jdbc,
      PlatformTransactionManager transactionManager,
      IdempotencyProperties properties) {
    TransactionTemplate ownTransaction = new TransactionTemplate(transactionManager);
    ownTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    return new IdempotencyStore(jdbc, ownTransaction, properties);
  }

  /**
   * The filter that buffers bodies and stores responses.
   *
   * @param store keys and responses
   * @param properties the body size limit
   * @return its registration
   */
  @Bean
  FilterRegistrationBean<IdempotencyFilter> idempotencyFilter(
      IdempotencyStore store, IdempotencyProperties properties) {
    FilterRegistrationBean<IdempotencyFilter> registration =
        new FilterRegistrationBean<>(new IdempotencyFilter(store, properties));
    registration.setOrder(FILTER_ORDER);
    return registration;
  }

  /**
   * Registration of the interceptor that claims keys.
   *
   * @param store keys and responses
   * @return the MVC configuration
   */
  @Bean
  WebMvcConfigurer idempotencyInterceptorConfigurer(IdempotencyStore store) {
    return new WebMvcConfigurer() {
      @Override
      public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new IdempotencyInterceptor(store));
      }
    };
  }

  /**
   * The purge of old keys.
   *
   * @param jdbc deletes keys
   * @param properties the retention
   * @return the purger
   */
  @Bean
  IdempotencyPurger idempotencyPurger(JdbcClient jdbc, IdempotencyProperties properties) {
    return new IdempotencyPurger(jdbc, properties);
  }
}
