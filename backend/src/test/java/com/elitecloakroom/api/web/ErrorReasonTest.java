package com.elitecloakroom.api.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

class ErrorReasonTest {

    @Test
    void keysAreUniqueKebabCase() {
        assertThat(Arrays.stream(ErrorReason.values()).map(ErrorReason::key))
                .doesNotHaveDuplicates()
                .allSatisfy(key -> assertThat(key).matches("[a-z]+(-[a-z]+)*"));
        assertThat(ErrorReason.CODE_NOT_ACCEPTED.key()).isEqualTo("code-not-accepted");
        assertThat(ErrorReason.values())
                .allSatisfy(reason -> assertThat(reason.meaning()).isNotBlank());
    }

    /** The table of backend/README.md, which the website maps, lists every reason. */
    @Test
    void theReadmeListsEveryReason() throws Exception {
        String readme = Files.readString(Path.of("README.md"));
        for (ErrorReason reason : ErrorReason.values()) {
            assertThat(readme).as(reason.key()).contains("| `" + reason.key() + "` |");
        }
    }
}
