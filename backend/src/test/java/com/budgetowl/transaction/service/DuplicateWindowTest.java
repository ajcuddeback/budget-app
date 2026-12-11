package com.budgetowl.transaction.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Field;
import org.junit.jupiter.api.Test;

/**
 * The "Already recorded?" check and the file import's suspected-duplicate test look the same number
 * of days either side (#115). The import reads the check's constant, and this says so, so changing
 * one cannot quietly leave the two disagreeing.
 */
class DuplicateWindowTest {

    @Test
    void theImportsResemblanceWindowIsTheDuplicateChecksWindow() throws Exception {
        Field window =
                Class.forName("com.budgetowl.imports.service.ImportClassifier")
                        .getDeclaredField("RESEMBLANCE_DAYS");
        window.setAccessible(true);

        assertThat(window.getInt(null)).isEqualTo(DuplicateCheckService.WINDOW_DAYS).isEqualTo(3);
    }
}
