package com.darvybm.mockupapi.model.enums;

import java.util.Locale;

/** Language and region of the fake data a project generates: names, addresses, phones, text. */
public enum DataLocale {
  ES_MX("es-MX"),
  ES_ES("es"),
  EN_US("en-US"),
  EN_GB("en-GB"),
  PT_BR("pt-BR"),
  FR_FR("fr"),
  DE_DE("de"),
  IT_IT("it");

  private final Locale locale;

  DataLocale(String languageTag) {
    this.locale = Locale.forLanguageTag(languageTag);
  }

  public Locale locale() {
    return locale;
  }
}
