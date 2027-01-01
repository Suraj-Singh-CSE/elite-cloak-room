package com.elitecloakroom.api.booking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class BookingReferencesTest {

    private static final int DRAWS = 20_000;

    @Test
    void drawsReferencesOfTheRightFormatWithoutRepeats() {
        BookingReferences references = new BookingReferences(null);
        Set<String> seen = new HashSet<>();
        Set<Character> characters = new HashSet<>();
        for (int i = 0; i < DRAWS; i++) {
            String reference = references.draw();
            assertThat(reference).matches("ECR-[0-9A-HJKMNP-TV-Z]{8}");
            assertThat(BookingReferences.isValid(reference)).isTrue();
            assertThat(seen.add(reference)).as("repeated " + reference).isTrue();
            for (char c : reference.substring(4).toCharArray()) {
                characters.add(c);
            }
        }
        // Every one of the 32 characters appears, and none of the letters Crockford leaves out.
        assertThat(characters).hasSize(32).doesNotContain('I', 'L', 'O', 'U');
    }

    @Test
    void isNotSequential() {
        BookingReferences references = new BookingReferences(null);
        List<String> drawn = new ArrayList<>();
        for (int i = 0; i < 1_000; i++) {
            drawn.add(references.draw());
        }
        List<String> sorted = new ArrayList<>(drawn);
        sorted.sort(null);
        assertThat(drawn).isNotEqualTo(sorted);
        // Two references in a row share, on average, a quarter of a character in the same place;
        // counting numbers would share almost all of them.
        int shared = 0;
        for (int i = 1; i < drawn.size(); i++) {
            for (int c = 4; c < 12; c++) {
                if (drawn.get(i).charAt(c) == drawn.get(i - 1).charAt(c)) {
                    shared++;
                }
            }
        }
        assertThat(shared / (double) (drawn.size() - 1)).isLessThan(1.0);
    }

    @Test
    void drawsAgainWhenAReferenceIsTaken() {
        BookingRepository bookings = mock(BookingRepository.class);
        when(bookings.existsByReference(anyString())).thenReturn(true, true, false);

        String reference = new BookingReferences(bookings).newReference();

        assertThat(BookingReferences.isValid(reference)).isTrue();
        verify(bookings, times(3)).existsByReference(anyString());
    }

    @Test
    void givesUpAfterFiveTakenReferences() {
        BookingRepository bookings = mock(BookingRepository.class);
        when(bookings.existsByReference(anyString())).thenReturn(true);

        assertThatThrownBy(() -> new BookingReferences(bookings).newReference())
                .isInstanceOf(IllegalStateException.class);
        verify(bookings, times(BookingReferences.MAX_TRIES)).existsByReference(anyString());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "ECR-10245",
                "ECR-7K3M9QXDA",
                "ecr-7K3M9QXD",
                "ECR-7K3M9QXd",
                "ECR-7K3M9QXI",
                "ECR-7K3M9QXL",
                "ECR-7K3M9QXO",
                "ECR-7K3M9QXU",
                "ECR 7K3M9QXD",
                " ECR-7K3M9QXD",
                "ECR-7K3M9QXD\n",
                ""
            })
    void refusesOtherFormats(String reference) {
        assertThat(BookingReferences.isValid(reference)).isFalse();
    }

    @Test
    void acceptsTheFormat() {
        assertThat(BookingReferences.isValid("ECR-7K3M9QXD")).isTrue();
        assertThat(BookingReferences.isValid("ECR-00000000")).isTrue();
        assertThat(BookingReferences.isValid(null)).isFalse();
    }
}
