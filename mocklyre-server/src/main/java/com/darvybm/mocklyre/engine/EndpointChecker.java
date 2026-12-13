package com.darvybm.mocklyre.engine;

import com.darvybm.mocklyre.dto.request.EndpointChecks;
import com.darvybm.mocklyre.dto.request.EndpointChecks.SignatureCheck;
import com.darvybm.mocklyre.model.entity.MockEndpoint;
import com.darvybm.mocklyre.model.enums.SignatureEncoding;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * What a p-endpoint checks before it answers (see {@link EndpointChecks}): the request's signature,
 * and whether it is one of the first calls, which fail on purpose. The calls are counted in memory,
 * per endpoint; saving the endpoint, or a test through its control endpoint, starts the count over.
 */
@Component
@RequiredArgsConstructor
public class EndpointChecker {

  private final JsonMapper jsonMapper;
  private final Map<UUID, Calls> calls = new ConcurrentHashMap<>();

  /** Why a call is refused: the status and what the error says. */
  public record Refusal(int status, String message) {}

  /** The calls an endpoint received since its version was saved. */
  private record Calls(long version, int count) {}

  /** The refusal the call gets, or null when it is answered as usual. */
  public @Nullable Refusal check(MockEndpoint endpoint, IncomingRequest request) {
    String json = endpoint.getChecksJson();
    if (json == null) {
      return null;
    }
    EndpointChecks checks = jsonMapper.readValue(json, EndpointChecks.class);
    SignatureCheck signature = checks.signature();
    if (signature != null && !signed(signature, request)) {
      return new Refusal(
          401, "The " + signature.header() + " signature does not match the request's body");
    }
    EndpointChecks.FailFirst failFirst = checks.failFirst();
    if (failFirst != null) {
      long version = endpoint.getVersion();
      Calls counted =
          calls.compute(
              endpoint.getId(),
              (id, current) ->
                  current == null || current.version() != version
                      ? new Calls(version, 1)
                      : new Calls(version, current.count() + 1));
      if (counted.count() <= failFirst.times()) {
        return new Refusal(
            failFirst.status(),
            "Simulated failure " + counted.count() + " of " + failFirst.times());
      }
    }
    return null;
  }

  /** Starts the count of the first calls over. */
  public void reset(UUID endpointId) {
    calls.remove(endpointId);
  }

  /** Whether the request's header carries the HMAC of its body. */
  static boolean signed(SignatureCheck check, IncomingRequest request) {
    String sent = request.headers().getFirst(check.header());
    if (sent == null) {
      return false;
    }
    String value = sent.strip();
    String prefix = check.prefix() == null ? "" : check.prefix();
    if (!prefix.isEmpty()) {
      if (!value.regionMatches(true, 0, prefix, 0, prefix.length())) {
        return false;
      }
      value = value.substring(prefix.length());
    }
    String expected = sign(check, request.body() == null ? "" : request.body());
    if (check.encoding() == SignatureEncoding.HEX) {
      value = value.toLowerCase(Locale.ROOT);
    }
    return MessageDigest.isEqual(
        expected.getBytes(StandardCharsets.UTF_8), value.getBytes(StandardCharsets.UTF_8));
  }

  /** The signature of a body, as the header would carry it without its prefix. */
  public static String sign(SignatureCheck check, String body) {
    try {
      Mac mac = Mac.getInstance(check.algorithm().jca());
      mac.init(
          new SecretKeySpec(
              check.secret().getBytes(StandardCharsets.UTF_8), check.algorithm().jca()));
      byte[] hmac = mac.doFinal(body.getBytes(StandardCharsets.UTF_8));
      return check.encoding() == SignatureEncoding.HEX
          ? HexFormat.of().formatHex(hmac)
          : Base64.getEncoder().encodeToString(hmac);
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException(check.algorithm().jca() + " is not available", e);
    }
  }
}
