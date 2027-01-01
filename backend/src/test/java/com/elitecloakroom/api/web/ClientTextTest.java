package com.elitecloakroom.api.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ClientTextTest {

    @Test
    void keepsAnOrdinaryUserAgent() {
        String agent = "Mozilla/5.0 (Android 15; Mobile) Chrome/140.0";
        assertThat(ClientText.userAgent(agent)).isEqualTo(agent);
    }

    @Test
    void removesControlCharactersAndEmptyText() {
        assertThat(ClientText.userAgent("a\u0000b\r\nc\td\u007f")).isEqualTo("abcd");
        assertThat(ClientText.userAgent(" \n ")).isNull();
        assertThat(ClientText.userAgent(null)).isNull();
    }

    @Test
    void cutsWithoutSplittingACharacter() {
        String emoji = "\uD83D\uDE00";
        String cut = ClientText.userAgent(emoji.repeat(600));
        assertThat(cut.codePointCount(0, cut.length())).isEqualTo(ClientText.MAX_USER_AGENT);
        assertThat(cut).isEqualTo(emoji.repeat(512));
        assertThat(ClientText.userAgent("x" + "\uD83D")).isEqualTo("x");
    }
}
