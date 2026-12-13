package com.darvybm.mocklyre.service;

import com.darvybm.mocklyre.dto.request.EndpointRequest;
import com.darvybm.mocklyre.dto.request.ResponseRequest;
import com.darvybm.mocklyre.dto.request.RuleRequest;
import com.darvybm.mocklyre.model.entity.User;
import com.darvybm.mocklyre.model.enums.HttpMethod;
import com.darvybm.mocklyre.model.enums.RuleOperator;
import com.darvybm.mocklyre.model.enums.RuleSource;
import com.darvybm.mocklyre.model.enums.UserRole;
import com.darvybm.mocklyre.repository.UserRepository;
import java.util.List;
import java.util.Map;

/** Fictional sample data shared by service tests. */
final class TestData {

  private TestData() {}

  static User user(UserRepository repository, String username, UserRole role) {
    return repository.saveAndFlush(
        new User(
            "Test " + username,
            username,
            username + "@example.com",
            "$2a$10$abcdefghijklmnopqrstuuJ0Hk3n0u7V8O1Gd0tq6M9yK4wF2bC5e",
            role));
  }

  static ResponseRequest defaultResponse(String body) {
    return new ResponseRequest(
        "OK", true, 0, null, 200, "application/json", Map.of(), body, false, 0, 0, 0, null, null);
  }

  static ResponseRequest conditionalResponse(String name, int status, RuleRequest rule) {
    return new ResponseRequest(
        name,
        false,
        1,
        null,
        status,
        "application/json",
        Map.of("X-Mock", "conditional"),
        "{\"error\": \"" + name + "\"}",
        false,
        0,
        0,
        0,
        null,
        List.of(rule));
  }

  static RuleRequest headerEquals(String header, String value) {
    return new RuleRequest(RuleSource.HEADER, header, RuleOperator.EQUALS, value);
  }

  static EndpointRequest endpoint(HttpMethod method, String path, ResponseRequest... responses) {
    return new EndpointRequest(
        "Endpoint " + path, null, method, path, true, null, null, List.of(responses));
  }

  static EndpointRequest endpoint(HttpMethod method, String path) {
    return endpoint(method, path, defaultResponse("[]"));
  }
}
