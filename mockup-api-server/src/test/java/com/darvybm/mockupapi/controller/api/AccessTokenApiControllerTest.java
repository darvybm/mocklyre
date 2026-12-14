package com.darvybm.mockupapi.controller.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.darvybm.mockupapi.model.entity.AccessToken;
import com.darvybm.mockupapi.model.entity.User;
import com.darvybm.mockupapi.model.enums.UserRole;
import com.darvybm.mockupapi.repository.AccessTokenRepository;
import com.darvybm.mockupapi.service.AccessTokenService;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import tools.jackson.databind.JsonNode;

class AccessTokenApiControllerTest extends ApiTestSupport {

  private static final String TOKENS = "/api/me/tokens";

  @Autowired private AccessTokenRepository accessTokenRepository;

  private User ana;

  @BeforeEach
  void setUp() {
    ana = createUser("ana", UserRole.USER);
  }

  private JsonNode createToken(User owner, String body) throws Exception {
    return body(
        mockMvc.perform(json(post(TOKENS), body).with(as(owner))).andExpect(status().isCreated()));
  }

  @Test
  void showsTheTokenOnlyWhenCreated() throws Exception {
    JsonNode created = createToken(ana, "{\"name\": \" CI \", \"expiresInDays\": 30}");

    String token = created.get("token").asString();
    assertThat(token).startsWith("mk_").hasSizeGreaterThan(40);
    assertThat(created.get("prefix").asString()).isEqualTo(token.substring(0, 7));
    assertThat(created.get("name").asString()).isEqualTo("CI");
    assertThat(created.get("expiresAt").isNull()).isFalse();
    mockMvc
        .perform(get(TOKENS).with(as(ana)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(1))
        .andExpect(jsonPath("$[0].token").doesNotExist())
        .andExpect(jsonPath("$[0].lastUsedAt").value((Object) null));
  }

  @Test
  void signsInWithTheTokenWithoutSessionOrCsrf() throws Exception {
    String token =
        createToken(ana, "{\"name\": \"CLI\", \"expiresInDays\": null}").get("token").asString();

    mockMvc
        .perform(get("/api/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.username").value("ana"));
    mockMvc
        .perform(
            json(post("/api/projects"), "{\"name\": \"From CI\"}")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
        .andExpect(status().isCreated());
    assertThat(accessTokenRepository.findByTokenHash(AccessTokenService.hash(token)))
        .hasValueSatisfying(found -> assertThat(found.getLastUsedAt()).isNotNull());
  }

  @Test
  void rejectsUnknownRevokedAndExpiredTokens() throws Exception {
    JsonNode created = createToken(ana, "{\"name\": \"CLI\", \"expiresInDays\": null}");
    String token = created.get("token").asString();
    String expired = "mk_expired-token-value";
    accessTokenRepository.saveAndFlush(
        new AccessToken(
            ana,
            "Old",
            "mk_expi",
            AccessTokenService.hash(expired),
            Instant.now().minus(1, ChronoUnit.DAYS)));

    mockMvc
        .perform(get("/api/me").header(HttpHeaders.AUTHORIZATION, "Bearer mk_unknown"))
        .andExpect(status().isUnauthorized());
    mockMvc
        .perform(get("/api/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + expired))
        .andExpect(status().isUnauthorized());
    mockMvc
        .perform(delete(TOKENS + "/" + created.get("id").asString()).with(as(ana)))
        .andExpect(status().isNoContent());
    mockMvc
        .perform(get("/api/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
        .andExpect(status().isUnauthorized());
  }

  @Test
  void onlyTheOwnerCanRevokeAToken() throws Exception {
    String id =
        createToken(ana, "{\"name\": \"CLI\", \"expiresInDays\": null}").get("id").asString();

    mockMvc
        .perform(delete(TOKENS + "/" + id).with(as(createUser("bob", UserRole.USER))))
        .andExpect(status().isNotFound());
  }

  @Test
  void validatesTheRequestAndTheLimit() throws Exception {
    mockMvc
        .perform(json(post(TOKENS), "{\"name\": \"\", \"expiresInDays\": null}").with(as(ana)))
        .andExpect(status().isBadRequest());
    mockMvc
        .perform(json(post(TOKENS), "{\"name\": \"CI\", \"expiresInDays\": 0}").with(as(ana)))
        .andExpect(status().isBadRequest());
    for (int i = 0; i < 20; i++) {
      createToken(ana, "{\"name\": \"Token " + i + "\", \"expiresInDays\": null}");
    }
    mockMvc
        .perform(
            json(post(TOKENS), "{\"name\": \"One more\", \"expiresInDays\": null}").with(as(ana)))
        .andExpect(status().isUnprocessableContent());
  }
}
