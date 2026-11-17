package com.neo4jlabs.nams.testsupport;

import static org.assertj.core.api.Assertions.fail;

import org.junit.jupiter.api.function.Executable;

/**
 * Runs a check that is expected to fail because of a gap that a later plan item fixes. When the
 * check passes, the gap is gone and the test fails, so the item's PR must remove the marker.
 */
public final class Gap {
    private Gap() {}

    public static void expect(String item, Executable check) {
        try {
            check.execute();
        } catch (Throwable expected) {
            return;
        }
        fail("passes, so the gap that %s fixes is gone: remove the gap marker", item);
    }
}
