package com.darvybm.mockupapi.security;

import com.darvybm.mockupapi.service.AccessTokenService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Optional;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Signs in requests that carry {@code Authorization: Bearer mk_...} with a personal access token.
 * The authentication lasts for that request only: no session is created. A bearer header with an
 * unknown, expired or disabled token is rejected right away, without falling back to the session.
 *
 * <p>Not a Spring bean on purpose: as one, Spring Boot would also register it for every request.
 */
public class AccessTokenAuthenticationFilter extends OncePerRequestFilter {

  private static final String BEARER = "Bearer ";

  /** Requests authenticated by a token; they need no CSRF token, as no cookie is involved. */
  public static final RequestMatcher BEARER_REQUESTS = request -> bearerToken(request).isPresent();

  private final AccessTokenService accessTokenService;
  private final UserDetailsService userDetailsService;
  private final AuthenticationEntryPoint entryPoint;

  public AccessTokenAuthenticationFilter(
      AccessTokenService accessTokenService,
      UserDetailsService userDetailsService,
      AuthenticationEntryPoint entryPoint) {
    this.accessTokenService = accessTokenService;
    this.userDetailsService = userDetailsService;
    this.entryPoint = entryPoint;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    Optional<String> token = bearerToken(request);
    if (token.isEmpty()) {
      chain.doFilter(request, response);
      return;
    }
    Optional<UserDetails> user =
        accessTokenService.authenticate(token.get()).flatMap(this::loadEnabledUser);
    if (user.isEmpty()) {
      SecurityContextHolder.clearContext();
      entryPoint.commence(
          request, response, new BadCredentialsException("Invalid or expired access token"));
      return;
    }
    SecurityContext context = SecurityContextHolder.createEmptyContext();
    context.setAuthentication(
        UsernamePasswordAuthenticationToken.authenticated(
            user.get(), null, user.get().getAuthorities()));
    SecurityContextHolder.setContext(context);
    try {
      chain.doFilter(request, response);
    } finally {
      SecurityContextHolder.clearContext();
    }
  }

  private Optional<UserDetails> loadEnabledUser(String username) {
    try {
      return Optional.of(userDetailsService.loadUserByUsername(username))
          .filter(UserDetails::isEnabled);
    } catch (UsernameNotFoundException e) {
      return Optional.empty();
    }
  }

  private static Optional<String> bearerToken(HttpServletRequest request) {
    String header = request.getHeader(HttpHeaders.AUTHORIZATION);
    if (header == null || !header.regionMatches(true, 0, BEARER, 0, BEARER.length())) {
      return Optional.empty();
    }
    String token = header.substring(BEARER.length()).strip();
    return token.isEmpty() ? Optional.empty() : Optional.of(token);
  }
}
