package xerca.xercamusic.tests;

import net.minecraft.gametest.framework.GameTestHelper;

final class TestAsserts {
    private TestAsserts() {
    }

    static void assertTrue(GameTestHelper helper, boolean condition, String message) {
        helper.assertTrue(condition, message);
    }

    static void assertFalse(GameTestHelper helper, boolean condition, String message) {
        helper.assertFalse(condition, message);
    }
}
