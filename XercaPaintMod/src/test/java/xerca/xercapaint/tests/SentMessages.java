package xerca.xercapaint.tests;

import xerca.xercapaint.common.network.NetworkSender;

import java.util.ArrayList;
import java.util.List;

/**
 * Collects the messages the mod sends to single players until closed, instead of sending them
 */
final class SentMessages implements AutoCloseable {
    private final List<Object> messages = new ArrayList<>();

    private SentMessages() {
    }

    static SentMessages capture() {
        SentMessages sent = new SentMessages();
        NetworkSender.setSender((player, message) -> sent.messages.add(message));
        return sent;
    }

    /**
     * The messages sent since the last read
     */
    List<Object> read() {
        List<Object> read = List.copyOf(messages);
        messages.clear();
        return read;
    }

    @Override
    public void close() {
        NetworkSender.resetSender();
    }
}
