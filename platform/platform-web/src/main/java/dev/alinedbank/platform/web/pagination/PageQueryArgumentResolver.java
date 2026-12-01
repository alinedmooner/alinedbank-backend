package dev.alinedbank.platform.web.pagination;

import dev.alinedbank.platform.error.DomainException;
import dev.alinedbank.platform.error.ErrorCategory;
import dev.alinedbank.platform.error.FieldViolation;
import dev.alinedbank.platform.web.ProblemMessages;
import java.util.List;
import java.util.Locale;
import org.jspecify.annotations.Nullable;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.core.MethodParameter;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

/**
 * Fills {@link PageQuery} controller parameters from the {@code cursor} and {@code limit} query
 * parameters, rejecting values out of range with 400 problem details.
 */
public final class PageQueryArgumentResolver implements HandlerMethodArgumentResolver {

  /** Name of the cursor query parameter. */
  static final String CURSOR = "cursor";

  /** Name of the limit query parameter. */
  static final String LIMIT = "limit";

  /** Localized texts for the field violation. */
  private final ProblemMessages messages;

  /**
   * Creates the resolver.
   *
   * @param messages localized texts
   */
  public PageQueryArgumentResolver(ProblemMessages messages) {
    this.messages = messages;
  }

  @Override
  public boolean supportsParameter(MethodParameter parameter) {
    return PageQuery.class.equals(parameter.getParameterType());
  }

  @Override
  public PageQuery resolveArgument(
      MethodParameter parameter,
      @Nullable ModelAndViewContainer container,
      NativeWebRequest request,
      @Nullable WebDataBinderFactory binderFactory) {
    String cursor = request.getParameter(CURSOR);
    return new PageQuery(
        cursor == null || cursor.isBlank() ? null : Cursor.parse(cursor),
        limitOf(request.getParameter(LIMIT)));
  }

  /**
   * Reads the limit.
   *
   * @param value the query parameter, if present
   * @return the limit, {@link PageQuery#DEFAULT_LIMIT} when absent
   * @throws DomainException with code {@code invalid_query_parameter} if it is not a number between
   *     1 and 100
   */
  private int limitOf(@Nullable String value) {
    if (value == null || value.isBlank()) {
      return PageQuery.DEFAULT_LIMIT;
    }
    try {
      int limit = Integer.parseInt(value.trim());
      if (limit >= PageQuery.MIN_LIMIT && limit <= PageQuery.MAX_LIMIT) {
        return limit;
      }
    } catch (NumberFormatException notANumber) {
      // Reported below like any other out-of-range value.
    }
    Locale locale = LocaleContextHolder.getLocale();
    throw new DomainException(
        ErrorCategory.BAD_REQUEST,
        "invalid_query_parameter",
        messages.text("problem.invalid_query_parameter.detail", locale),
        List.of(
            new FieldViolation(
                LIMIT, "out_of_range", messages.text("problem.field.limit.out_of_range", locale))));
  }
}
