package com.darvybm.mocklyre.validation;

import com.darvybm.mocklyre.model.entity.MockEndpoint;
import com.darvybm.mocklyre.model.enums.AuthMode;
import com.darvybm.mocklyre.model.enums.AuthType;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

/**
 * Validates {@link ValidEndpointAuth}: a custom authentication without a scheme would be the same
 * as a public endpoint, so it is rejected. The credentials are checked by {@link
 * ValidAuthSettings}.
 */
public class EndpointAuthValidator implements ConstraintValidator<ValidEndpointAuth, MockEndpoint> {

  @Override
  public boolean isValid(MockEndpoint endpoint, ConstraintValidatorContext context) {
    if (endpoint == null || endpoint.getAuthMode() != AuthMode.CUSTOM) {
      return true;
    }
    if (endpoint.getAuth() == null || endpoint.getAuth().getType() == AuthType.NONE) {
      return Violations.reject(context, "auth.type", "is required for custom authentication");
    }
    return true;
  }
}
