package com.darvybm.mockupapi.controller.api;

import com.darvybm.mockupapi.dto.request.AccessTokenRequest;
import com.darvybm.mockupapi.dto.request.PasswordChangeRequest;
import com.darvybm.mockupapi.dto.request.ProfileUpdateRequest;
import com.darvybm.mockupapi.dto.response.AccessTokenCreatedResponse;
import com.darvybm.mockupapi.dto.response.AccessTokenResponse;
import com.darvybm.mockupapi.dto.response.UserResponse;
import com.darvybm.mockupapi.mapper.UserMapper;
import com.darvybm.mockupapi.security.CurrentUserProvider;
import com.darvybm.mockupapi.service.AccessTokenService;
import com.darvybm.mockupapi.service.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Account", description = "The signed-in user")
@RestController
@RequestMapping("/api/me")
@RequiredArgsConstructor
public class AccountApiController {

  private final CurrentUserProvider currentUser;
  private final UserService userService;
  private final UserMapper userMapper;
  private final AccessTokenService accessTokenService;

  @Operation(summary = "Get your account")
  @GetMapping
  public UserResponse me() {
    return userMapper.toResponse(currentUser.getCurrentUser());
  }

  @Operation(summary = "Change your name and email")
  @ProblemResponses({400, 403, 409})
  @PutMapping
  public UserResponse updateProfile(@Valid @RequestBody ProfileUpdateRequest request) {
    return userService.updateOwnProfile(currentUser.getCurrentUser(), request);
  }

  @Operation(summary = "Change your password", description = "Requires the current password.")
  @ProblemResponses({400, 403, 422})
  @PutMapping("/password")
  public ResponseEntity<Void> changePassword(@Valid @RequestBody PasswordChangeRequest request) {
    userService.changeOwnPassword(currentUser.getCurrentUser(), request);
    return ResponseEntity.noContent().build();
  }

  @Operation(summary = "List your access tokens", description = "Newest first.")
  @GetMapping("/tokens")
  public List<AccessTokenResponse> listTokens() {
    return accessTokenService.list(currentUser.getCurrentUser());
  }

  @Operation(
      summary = "Create an access token",
      description =
          "For scripts, CI and the CLI: send it as `Authorization: Bearer <token>`. The response is"
              + " the only time the token is shown. At most 20 per account.")
  @ProblemResponses({400, 403, 422})
  @PostMapping("/tokens")
  @ResponseStatus(HttpStatus.CREATED)
  public AccessTokenCreatedResponse createToken(@Valid @RequestBody AccessTokenRequest request) {
    return accessTokenService.create(currentUser.getCurrentUser(), request);
  }

  @Operation(summary = "Revoke an access token", description = "It stops working at once.")
  @ProblemResponses({403, 404})
  @DeleteMapping("/tokens/{id}")
  public ResponseEntity<Void> revokeToken(@PathVariable UUID id) {
    accessTokenService.revoke(currentUser.getCurrentUser(), id);
    return ResponseEntity.noContent().build();
  }
}
