package io.github.benjsicam.blog.mailer;

import java.util.List;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MailTemplatesTests {

    @Test
    void acceptsOnePlainAddressOnly() {
        assertThat(MailTemplates.isSingleAddress("ada@example.com")).isTrue();
        assertThat(MailTemplates.isSingleAddress("ada@example.com, grace@example.com")).isFalse();
        assertThat(MailTemplates.isSingleAddress("Ada <ada@example.com>")).isFalse();
        assertThat(MailTemplates.isSingleAddress("ada@example.com\nBcc: grace@example.com")).isFalse();
        assertThat(MailTemplates.isSingleAddress("ada@localhost")).isFalse();
    }

    @Test
    void writesValuesOnOneLineAndQuotesComments() {
        assertThat(MailTemplates.show("Ada\n\nLovelace ")).isEqualTo("Ada Lovelace");
        assertThat(MailTemplates.show(List.of("name", "email"))).isEqualTo("name, email");
        assertThat(MailTemplates.quote("First line\n\nThird")).isEqualTo("> First line\n>\n> Third");
    }

    @Test
    void checksFieldTypes() {
        assertThat(FieldType.URL.isValid("https://blog.example.com/reset?token=x")).isTrue();
        assertThat(FieldType.URL.isValid("javascript:alert(1)")).isFalse();
        assertThat(FieldType.MINUTES.isValid(30)).isTrue();
        assertThat(FieldType.MINUTES.isValid(0)).isFalse();
        assertThat(FieldType.MINUTES.isValid(1.5)).isFalse();
        assertThat(FieldType.LIST.isValid(List.of("name"))).isTrue();
        assertThat(FieldType.LIST.isValid(List.of())).isFalse();
        assertThat(FieldType.TEXT.isValid("  ")).isFalse();
    }

    @Test
    void redactsAddresses() {
        String reply = "550 5.1.1 <ada@example.com>: Recipient address rejected; also \"a b\"@example.org and x@y.z";

        assertThat(AddressRedaction.redact(reply, "ada@example.com"))
                .isEqualTo("550 5.1.1 <[address]>: Recipient address rejected; also [address] and [address]");
    }
}
