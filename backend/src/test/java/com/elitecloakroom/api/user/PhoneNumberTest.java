package com.elitecloakroom.api.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class PhoneNumberTest {

    /** The same rule as users_phone_check in the first migration. */
    private static final Pattern DATABASE_RULE = Pattern.compile("^\\+[1-9][0-9]{7,14}$");

    @ParameterizedTest
    @ValueSource(
            strings = {
                "9876543210",
                "+919876543210",
                "919876543210",
                "09876543210",
                "+91 98765 43210",
                "+91-98765-43210",
                "98765-43210",
                " 98765 43210 ",
                "0 98765 43210",
                "91 9876543210",
                "+91 - 9876543210"
            })
    void acceptsWhatPeopleType(String input) {
        PhoneNumber phone = PhoneNumber.parse(input);
        assertThat(phone.e164()).isEqualTo("+919876543210").matches(DATABASE_RULE);
    }

    @ParameterizedTest
    @ValueSource(strings = {"6000000000", "7123456789", "8999999999", "9000000000"})
    void acceptsEveryMobileRange(String input) {
        assertThat(PhoneNumber.parse(input).e164()).isEqualTo("+91" + input);
    }

    @Test
    void acceptsTenDigitsThatStartWith91() {
        // 10 digits are a number of their own, even when they start like the country code.
        assertThat(PhoneNumber.parse("9123456789").e164()).isEqualTo("+919123456789");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(
            strings = {
                "",
                " ",
                "5876543210",
                "0876543210",
                "987654321",
                "98765432100",
                "+9198765432",
                "+9109876543210",
                "+9191987654321",
                "+449876543210",
                "+1 9876543210",
                "0091 9876543210",
                "9876543210 ext 1",
                "(98765) 43210",
                "98765.43210",
                "９８７６５４３２１０",
                "९८७६५४३२१०",
                "98765\t43210",
                "98765\n43210",
                "+91 +919876543210",
                "00000000000000000000000000009876543210"
            })
    void refusesEverythingElse(String input) {
        assertThatThrownBy(() -> PhoneNumber.parse(input))
                .isInstanceOf(InvalidPhoneNumberException.class)
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void refusesLongInputWithoutLookingAtIt() {
        assertThatThrownBy(() -> PhoneNumber.parse(" ".repeat(40) + "9876543210"))
                .isInstanceOf(InvalidPhoneNumberException.class);
    }

    @Test
    void theErrorDoesNotRepeatTheInput() {
        assertThatThrownBy(() -> PhoneNumber.parse("5876543210"))
                .message()
                .doesNotContain("5876543210");
    }

    @Test
    void hidesTheNumberInTextForTheLog() {
        PhoneNumber phone = PhoneNumber.parse("9876543210");
        assertThat(phone.toString()).isEqualTo("+91********10").isEqualTo(phone.masked());
        assertThat(phone.toString()).doesNotContain("98765", "43210");
    }

    @Test
    void equalNumbersAreEqual() {
        assertThat(PhoneNumber.parse("+91 98765 43210"))
                .isEqualTo(PhoneNumber.parse("09876543210"))
                .hasSameHashCodeAs(PhoneNumber.parse("9876543210"))
                .isNotEqualTo(PhoneNumber.parse("9876543211"));
    }
}
