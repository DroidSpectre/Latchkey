package io.latchkey.bridge;

public final class PeerCapsTest {
    public static void main(String[] args) {
        check(PeerCaps.allows(PeerCaps.ALL, "rm"), "ALL should allow rm");
        check(!PeerCaps.allows(PeerCaps.CAP_READ, "rm"), "READ should deny rm");
        check(PeerCaps.allows(PeerCaps.CAP_READ | PeerCaps.CAP_WRITE, "write"),
                "READ+WRITE should allow write");
        check(PeerCaps.allows(PeerCaps.ALL, "list"),
                "ALL should allow the CLI list op");
        check(PeerCaps.parse("read,write") == 3, "parse read,write");
        check(PeerCaps.parse("all") == PeerCaps.ALL, "parse all");
        System.out.println("peer capabilities ok");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
