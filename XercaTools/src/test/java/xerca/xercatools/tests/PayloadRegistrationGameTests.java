package xerca.xercatools.tests;

import net.minecraft.gametest.framework.GameTestHelper;
import xerca.xercatools.Mod;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@SuppressWarnings("unused")
public class PayloadRegistrationGameTests {
    private static final Pattern HANDLER_REFERENCE = Pattern.compile("xerca/xercatools/packet/\\w+Handler");

    // Dedicated servers lack client classes, and NeoForge dev runs still load them, so check the bytecode instead
    public void commonPayloadRegistrationAvoidsClientClasses(GameTestHelper helper) {
        String mod = readClass("xerca/xercatools/Mod");
        TestAsserts.assertTrue(helper, mod.contains("xerca/xercatools/packet/ConfettiParticlePacket"),
                "Common code must register the confetti payload so the server can send it");
        Matcher handlers = HANDLER_REFERENCE.matcher(mod);
        while (handlers.find()) {
            String handler = handlers.group();
            TestAsserts.assertFalse(helper, readClass(handler).contains("net/minecraft/client/"),
                    handler + " is registered by common code but references client classes");
        }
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
