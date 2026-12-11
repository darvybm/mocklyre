package com.darvybm.mockupapi.service;

import com.darvybm.mockupapi.dto.request.AccessTokenRequest;
import com.darvybm.mockupapi.dto.response.AccessTokenCreatedResponse;
import com.darvybm.mockupapi.dto.response.AccessTokenResponse;
import com.darvybm.mockupapi.exception.BusinessRuleException;
import com.darvybm.mockupapi.exception.ResourceNotFoundException;
import com.darvybm.mockupapi.model.entity.AccessToken;
import com.darvybm.mockupapi.model.entity.User;
import com.darvybm.mockupapi.repository.AccessTokenRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Personal access tokens. A token is {@code mk_} followed by 256 random bits; only its SHA-256 hash
 * is stored, which is enough because the token itself is random and long, unlike a password.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AccessTokenService {

  public static final String TOKEN_PREFIX = "mk_";
  static final int MAX_TOKENS_PER_USER = 20;
  static final int VISIBLE_PREFIX_LENGTH = 7;

  /** Uses closer together than this are not recorded again, to spare a write per request. */
  static final Duration LAST_USED_PRECISION = Duration.ofMinutes(1);

  private static final SecureRandom RANDOM = new SecureRandom();

  private final AccessTokenRepository accessTokenRepository;
  private final Clock clock;

  public List<AccessTokenResponse> list(User user) {
    return accessTokenRepository.findByUserIdOrderByCreatedAtDesc(user.getId()).stream()
        .map(AccessTokenService::toResponse)
        .toList();
  }

  @Transactional
  public AccessTokenCreatedResponse create(User user, AccessTokenRequest request) {
    if (accessTokenRepository.countByUserId(user.getId()) >= MAX_TOKENS_PER_USER) {
      throw new BusinessRuleException(
          "An account can have at most " + MAX_TOKENS_PER_USER + " tokens; revoke one first");
    }
    String token = newToken();
    Instant expiresAt =
        request.expiresInDays() == null
            ? null
            : clock.instant().plus(Duration.ofDays(request.expiresInDays()));
    AccessToken saved =
        accessTokenRepository.saveAndFlush(
            new AccessToken(
                user,
                request.name().strip(),
                token.substring(0, VISIBLE_PREFIX_LENGTH),
                hash(token),
                expiresAt));
    return new AccessTokenCreatedResponse(
        saved.getId(),
        saved.getName(),
        saved.getPrefix(),
        saved.getCreatedAt(),
        saved.getLastUsedAt(),
        saved.getExpiresAt(),
        token);
  }

  @Transactional
  public void revoke(User user, UUID id) {
    AccessToken token =
        accessTokenRepository
            .findByIdAndUserId(id, user.getId())
            .orElseThrow(() -> ResourceNotFoundException.of("Access token", id));
    accessTokenRepository.delete(token);
  }

  /**
   * Finds the owner of a valid token and records the use.
   *
   * @return the username, or empty when the token is unknown or expired
   */
  @Transactional
  public Optional<String> authenticate(String token) {
    if (!token.startsWith(TOKEN_PREFIX)) {
      return Optional.empty();
    }
    Instant now = clock.instant();
    return accessTokenRepository
        .findByTokenHash(hash(token))
        .filter(found -> !found.isExpired(now))
        .map(found -> {
          Instant lastUsed = found.getLastUsedAt();
          if (lastUsed == null || lastUsed.plus(LAST_USED_PRECISION).isBefore(now)) {
            accessTokenRepository.markUsed(found.getId(), now);
          }
          return found.getUser().getUsername();
        });
  }

  private static String newToken() {
    byte[] bytes = new byte[32];
    RANDOM.nextBytes(bytes);
    return TOKEN_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
  }

  public static String hash(String token) {
    try {
      byte[] digest =
          MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(digest);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 is always available", e);
    }
  }

  private static AccessTokenResponse toResponse(AccessToken token) {
    return new AccessTokenResponse(
        token.getId(),
        token.getName(),
        token.getPrefix(),
        token.getCreatedAt(),
        token.getLastUsedAt(),
        token.getExpiresAt());
  }
}
