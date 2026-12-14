package com.darvybm.mockupapi.controller.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.darvybm.mockupapi.model.entity.User;
import com.darvybm.mockupapi.model.enums.UserRole;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MvcResult;

class AuthApiControllerTest extends ApiTestSupport {

  @Autowired private PasswordEncoder passwordEncoder;

  @BeforeEach
  void setUp() {
    userRepository.saveAndFlush(
        new User(
            "Ana", "ana", "ana@example.com", passwordEncoder.encode("Secret123"), UserRole.USER));
    User disabled =
        new User(
            "Old", "old", "old@example.com", passwordEncoder.encode("Secret123"), UserRole.USER);
    disabled.setEnabled(false);
    userRepository.saveAndFlush(disabled);
  }

  private static String credentials(String username, String password) {
    return "{\"username\": \"" + username + "\", \"password\": \"" + password + "\"}";
  }

  private MockHttpSession login(String username, String password) throws Exception {
    return (MockHttpSession)
        mockMvc
            .perform(json(post("/api/auth/login"), credentials(username, password)).with(csrf()))
            .andExpect(status().isOk())
            .andReturn()
            .getRequest()
            .getSession(false);
  }

  @Test
  void signsInAndKeepsTheUserInTheSession() throws Exception {
    MockHttpSession session = login("ANA", "Secret123");

    mockMvc
        .perform(get("/api/me").session(session))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.username").value("ana"));
  }

  @Test
  void keepMeSignedInKeepsTheSessionForSevenDays() throws Exception {
    MvcResult result =
        mockMvc
            .perform(
                json(
                        post("/api/auth/login"),
                        "{\"username\": \"ana\", \"password\": \"Secret123\","
                            + " \"rememberMe\": true}")
                    .with(csrf()))
            .andExpect(status().isOk())
            .andExpect(
                header()
                    .stringValues(
                        "Set-Cookie",
                        hasItem(
                            allOf(startsWith("JSESSIONID="), containsString("Max-Age=604800")))))
            .andReturn();

    assertThat(result.getRequest().getSession(false).getMaxInactiveInterval()).isEqualTo(604800);
  }

  @Test
  void withoutKeepMeSignedInTheCookieEndsWithTheBrowser() throws Exception {
    mockMvc
        .perform(json(post("/api/auth/login"), credentials("ana", "Secret123")).with(csrf()))
        .andExpect(status().isOk())
        .andExpect(header().stringValues("Set-Cookie", not(hasItem(startsWith("JSESSIONID=")))));
  }

  @Test
  void returnsTheUserWithoutPasswordHash() throws Exception {
    mockMvc
        .perform(json(post("/api/auth/login"), credentials("ana", "Secret123")).with(csrf()))
        .andExpect(jsonPath("$.role").value("USER"))
        .andExpect(jsonPath("$.passwordHash").doesNotExist());
  }

  @Test
  void wrongPasswordUnknownUserAndDisabledAccountGetTheSameAnswer() throws Exception {
    for (String body :
        new String[] {
          credentials("ana", "Wrong1234"),
          credentials("nobody", "Secret123"),
          credentials("old", "Secret123")
        }) {
      mockMvc
          .perform(json(post("/api/auth/login"), body).with(csrf()))
          .andExpect(status().isUnauthorized())
          .andExpect(jsonPath("$.type", endsWith("/invalid-credentials")))
          .andExpect(jsonPath("$.detail").value("Invalid username or password"));
    }
  }

  @Test
  void signInRequiresTheCsrfToken() throws Exception {
    mockMvc
        .perform(json(post("/api/auth/login"), credentials("ana", "Secret123")))
        .andExpect(status().isForbidden());
  }

  @Test
  void rejectsBlankCredentials() throws Exception {
    mockMvc
        .perform(json(post("/api/auth/login"), credentials("", "")).with(csrf()))
        .andExpect(status().isBadRequest());
  }

  @Test
  void signOutEndsTheSession() throws Exception {
    MockHttpSession session = login("ana", "Secret123");

    mockMvc
        .perform(post("/api/auth/logout").session(session).with(csrf()))
        .andExpect(status().isNoContent());
    mockMvc.perform(get("/api/me").session(session)).andExpect(status().isUnauthorized());
  }

  @Test
  void signOutWhenSignedOutIsHarmless() throws Exception {
    mockMvc.perform(post("/api/auth/logout").with(csrf())).andExpect(status().isNoContent());
  }
}
