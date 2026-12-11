package com.darvybm.mockupapi.webhook;

import static org.assertj.core.api.Assertions.assertThat;

import com.darvybm.mockupapi.model.enums.WebhookSignatureStyle;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class WebhookSignerTest {

  private static final Instant AT = Instant.ofEpochSecond(1_700_000_000);

  @Test
  void signsTheBodyWithHmacSha256InHex() {
    // RFC 4231 test case 2.
    assertThat(WebhookSigner.hmac("Jefe", "what do ya want for nothing?"))
        .isEqualTo("5bdcc146bf60754e6a042426089575c75a003f089d2739839dec58b964ec3843");
  }

  @Test
  void writesEachStyle() {
    String body = "{\"a\":1}";
    String digest = WebhookSigner.hmac("whsec_x", body);
    assertThat(WebhookSigner.sign(WebhookSignatureStyle.PLAIN, "whsec_x", body, AT))
        .isEqualTo(digest);
    assertThat(WebhookSigner.sign(WebhookSignatureStyle.PREFIXED, "whsec_x", body, AT))
        .isEqualTo("sha256=" + digest);
    assertThat(WebhookSigner.sign(WebhookSignatureStyle.TIMESTAMPED, "whsec_x", body, AT))
        .isEqualTo("t=1700000000,v1=" + WebhookSigner.hmac("whsec_x", "1700000000." + body));
  }

  @Test
  void forgesASignatureThatDoesNotMatch() {
    assertThat(WebhookSigner.forged(WebhookSignatureStyle.PLAIN, "whsec_x", "{}", AT))
        .isNotEqualTo(WebhookSigner.sign(WebhookSignatureStyle.PLAIN, "whsec_x", "{}", AT));
  }
}
