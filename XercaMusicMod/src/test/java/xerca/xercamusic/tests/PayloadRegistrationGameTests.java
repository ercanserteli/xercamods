package xerca.xercamusic.tests;

import net.minecraft.gametest.framework.GameTestHelper;
import xerca.xercamusic.common.Mod;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@SuppressWarnings("unused")
public class PayloadRegistrationGameTests {
    private static final Pattern HANDLER_REFERENCE = Pattern.compile("xerca/xercamusic/common/packets/\\w+/\\w+Handler");

    // Dedicated servers lack client classes, and NeoForge dev runs still load them, so check the bytecode instead
    public void commonPayloadRegistrationAvoidsClientClasses(GameTestHelper helper) {
        Matcher handlers = HANDLER_REFERENCE.matcher(readClass("xerca/xercamusic/common/Mod"));
        int count = 0;
        while (handlers.find()) {
            String handler = handlers.group();
            TestAsserts.assertTrue(helper, !readClass(handler).contains("net/minecraft/client/"),
                    handler + " is registered by common code but references client classes");
            count++;
        }
        TestAsserts.assertTrue(helper, count > 0, "Common code must register the serverbound payload handlers");
        helper.succeed();
    }

    private static String readClass(String internalName) {
        try (InputStream in = Mod.class.getResourceAsStream("/" + internalName + ".class")) {
            if (in == null) {
                throw new IllegalStateException("Missing class file for " + internalName);
            }
            return new String(in.readAllBytes(), StandardCharsets.ISO_8859_1);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
