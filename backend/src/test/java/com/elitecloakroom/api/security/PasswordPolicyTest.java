package com.elitecloakroom.api.security;

import static com.elitecloakroom.api.security.PasswordPolicy.Problem.NO_NUMBER;
import static com.elitecloakroom.api.security.PasswordPolicy.Problem.NO_SYMBOL;
import static com.elitecloakroom.api.security.PasswordPolicy.Problem.SAME_AS_OLD;
import static com.elitecloakroom.api.security.PasswordPolicy.Problem.SAME_AS_PHONE;
import static com.elitecloakroom.api.security.PasswordPolicy.Problem.TOO_LONG;
import static com.elitecloakroom.api.security.PasswordPolicy.Problem.TOO_SHORT;
import static org.assertj.core.api.Assertions.assertThat;

import com.elitecloakroom.api.security.PasswordPolicy.Problem;
import java.util.Arrays;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class PasswordPolicyTest {

    private static final String PHONE = "+919876543210";

    private final PasswordHasher hasher = new PasswordHasher(TestAuthProperties.create());
    private final PasswordPolicy policy = new PasswordPolicy(hasher);

    @ParameterizedTest
    @ValueSource(strings = {"Secret#1", "12345678!", "pass word 1?", "पासवर्ड#2024", "a1!aaaaa"})
    void acceptsGoodPasswords(String password) {
        assertThat(policy.check(password, PHONE)).isEmpty();
    }

    @Test
    void needsEightCharacters() {
        assertThat(policy.check("Sec#1", PHONE)).containsExactly(TOO_SHORT);
        assertThat(policy.check("Secre#1", PHONE)).containsExactly(TOO_SHORT);
        assertThat(policy.check("Secret#1", PHONE)).isEmpty();
        // One character made of two UTF-16 units counts once.
        assertThat(policy.check("\uD83D\uDE00\uD83D\uDE00\uD83D\uDE00\uD83D\uDE00#1ab", PHONE))
                .isEmpty();
        assertThat(policy.check("\uD83D\uDE00\uD83D\uDE00\uD83D\uDE00#1ab", PHONE))
                .containsExactly(TOO_SHORT);
    }

    @Test
    void allowsAtMost128Characters() {
        String longest = "a1#" + "b".repeat(125);
        assertThat(policy.check(longest, PHONE)).isEmpty();
        assertThat(policy.check(longest + "b", PHONE)).containsExactly(TOO_LONG);
    }

    @Test
    void needsANumberAndASymbol() {
        assertThat(policy.check("Secret#word", PHONE)).containsExactly(NO_NUMBER);
        assertThat(policy.check("Secret12", PHONE)).containsExactly(NO_SYMBOL);
        assertThat(policy.check("Secret 12", PHONE))
                .as("a space is no symbol")
                .containsExactly(NO_SYMBOL);
        assertThat(policy.check("पासवर्ड12", PHONE))
                .as("accents are no symbols")
                .containsExactly(NO_SYMBOL);
        assertThat(policy.check("abc", PHONE)).containsExactly(TOO_SHORT, NO_NUMBER, NO_SYMBOL);
    }

    @ParameterizedTest
    @ValueSource(strings = {"+919876543210", "919876543210!", "9876543210#", "+91 98765-43210"})
    void refusesThePhoneNumber(String password) {
        assertThat(policy.check(password, PHONE)).containsExactly(SAME_AS_PHONE);
        assertThat(policy.check(password, "+919999999999")).isEmpty();
        assertThat(policy.check(password, null)).isEmpty();
    }

    @Test
    void aPasswordThatOnlyContainsThePhoneNumberIsFine() {
        assertThat(policy.check("Asha+919876543210", PHONE)).isEmpty();
        assertThat(policy.check("98765432101#", PHONE)).isEmpty();
    }

    @Test
    void aChangeMustDifferFromTheCurrentPassword() {
        String current = hasher.hash("Secret#123");
        assertThat(policy.checkChange("Secret#123", PHONE, current)).containsExactly(SAME_AS_OLD);
        assertThat(policy.checkChange("Secret#456", PHONE, current)).isEmpty();
        assertThat(policy.checkChange("Secret#123", PHONE, null)).isEmpty();
        assertThat(policy.checkChange("short", PHONE, current))
                .containsExactly(TOO_SHORT, NO_NUMBER, NO_SYMBOL);
    }

    @Test
    void everyProblemHasAText() {
        Set<Problem> all = Set.of(Problem.values());
        assertThat(all).allSatisfy(problem -> assertThat(problem.message()).isNotBlank());
        assertThat(Arrays.stream(Problem.values()).map(Problem::message).distinct())
                .hasSize(all.size());
    }
}
