package dev.alinedbank.platform.security;

import dev.alinedbank.platform.security.web.SecurityProblems;
import org.jspecify.annotations.Nullable;
import org.springframework.core.MethodParameter;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

/** Fills {@link CurrentPrincipal} controller parameters from the authenticated token. */
final class CurrentPrincipalArgumentResolver implements HandlerMethodArgumentResolver {

  /** Creates the resolver. */
  CurrentPrincipalArgumentResolver() {}

  @Override
  public boolean supportsParameter(MethodParameter parameter) {
    return CurrentPrincipal.class.equals(parameter.getParameterType());
  }

  @Override
  public CurrentPrincipal resolveArgument(
      MethodParameter parameter,
      @Nullable ModelAndViewContainer container,
      NativeWebRequest request,
      @Nullable WebDataBinderFactory binderFactory) {
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication instanceof JwtAuthenticationToken token) {
      return CurrentPrincipal.from(token.getToken());
    }
    throw SecurityProblems.unauthenticated();
  }
}
