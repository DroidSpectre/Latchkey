package io.latchkey.bridge;

import android.content.Context;
import android.content.SharedPreferences;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.List;

final class LanNetwork {
    static final int LAN_PORT = 39403;
    static final String PREFS = "latchkey-lan";
    static final String PREF_INTERFACE = "lan_interface";

    static final class Candidate {
        final String iface;
        final Inet4Address address;
        final int prefix;

        Candidate(String iface, Inet4Address address, int prefix) {
            this.iface = iface;
            this.address = address;
            this.prefix = prefix;
        }

        String hostAddress() {
            return address.getHostAddress();
        }

        @Override
        public String toString() {
            return iface + " " + hostAddress() + "/" + prefix;
        }
    }

    private LanNetwork() {
    }

    static List<Candidate> candidates() {
        List<Candidate> out = new ArrayList<Candidate>();
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            if (interfaces == null) {
                return out;
            }
            while (interfaces.hasMoreElements()) {
                NetworkInterface network = interfaces.nextElement();
                if (!network.isUp() || network.isLoopback()) {
                    continue;
                }
                String name = network.getName() == null ? "" : network.getName();
                if (!isLanInterface(name)) {
                    continue;
                }
                for (InterfaceAddress address : network.getInterfaceAddresses()) {
                    if (!(address.getAddress() instanceof Inet4Address)) {
                        continue;
                    }
                    Inet4Address ipv4 = (Inet4Address) address.getAddress();
                    if (!isPrivate(ipv4)) {
                        continue;
                    }
                    int prefix = address.getNetworkPrefixLength();
                    if (prefix < 8 || prefix > 30) {
                        continue;
                    }
                    out.add(new Candidate(name, ipv4, prefix));
                }
            }
        } catch (Exception failure) {
            EventLog.warn("lan", "network-enumeration", "could not enumerate interfaces");
        }
        Collections.sort(out, new Comparator<Candidate>() {
            @Override
            public int compare(Candidate left, Candidate right) {
                int rank = Integer.compare(rank(left.iface), rank(right.iface));
                if (rank != 0) {
                    return rank;
                }
                return left.hostAddress().compareTo(right.hostAddress());
            }
        });
        return out;
    }

    static Candidate select() {
        return select((String) null);
    }

    static Candidate select(Context context) {
        return select(preferred(context));
    }

    static Candidate select(String preferred) {
        List<Candidate> all = candidates();
        if (all.isEmpty()) {
            return null;
        }
        if (preferred != null && preferred.length() > 0) {
            for (Candidate candidate : all) {
                if (preferred.equals(candidate.iface)) {
                    return candidate;
                }
            }
        }
        return all.get(0);
    }

    static String preferred(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String value = prefs.getString(PREF_INTERFACE, "");
        return value == null ? "" : value.trim();
    }

    static void setPreferred(Context context, String iface) {
        String value = iface == null ? "" : iface.trim();
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(PREF_INTERFACE, value).apply();
    }

    static String address() {
        Candidate candidate = select();
        return candidate == null ? null : candidate.hostAddress();
    }

    private static boolean isLanInterface(String name) {
        String lower = name.toLowerCase();
        if (lower.startsWith("tun") || lower.startsWith("ppp")
                || lower.startsWith("rmnet") || lower.startsWith("ccmni")
                || lower.startsWith("dummy") || lower.startsWith("p2p")) {
            return false;
        }
        return lower.startsWith("wlan") || lower.startsWith("swlan")
                || lower.startsWith("ap") || lower.startsWith("softap")
                || lower.startsWith("eth") || lower.startsWith("rndis");
    }

    private static int rank(String name) {
        String lower = name.toLowerCase();
        if (lower.startsWith("ap") || lower.startsWith("softap")) {
            return 0;
        }
        if (lower.startsWith("swlan")) {
            return 1;
        }
        if (lower.startsWith("wlan")) {
            return 2;
        }
        return 3;
    }

    static Inet4Address parsePrivateIpv4(String text) {
        if (text == null) {
            return null;
        }
        String value = text.trim();
        String[] parts = value.split("\\.", -1);
        if (parts.length != 4) {
            return null;
        }
        byte[] bytes = new byte[4];
        for (int i = 0; i < 4; i++) {
            String part = parts[i];
            if (!part.matches("0|[1-9][0-9]{0,2}")) {
                return null;
            }
            int octet;
            try {
                octet = Integer.parseInt(part);
            } catch (NumberFormatException failure) {
                return null;
            }
            if (octet < 0 || octet > 255) {
                return null;
            }
            bytes[i] = (byte) octet;
        }
        try {
            InetAddress address = InetAddress.getByAddress(bytes);
            if (!(address instanceof Inet4Address) || !isPrivate((Inet4Address) address)) {
                return null;
            }
            return (Inet4Address) address;
        } catch (Exception failure) {
            return null;
        }
    }

    static boolean isPrivate(Inet4Address address) {
        if (address == null) {
            return false;
        }
        byte[] bytes = address.getAddress();
        int a = bytes[0] & 0xff;
        int b = bytes[1] & 0xff;
        if (a == 10) {
            return true;
        }
        if (a == 172 && b >= 16 && b <= 31) {
            return true;
        }
        return a == 192 && b == 168;
    }

    static boolean sameSubnet(Inet4Address left, Inet4Address right, int prefix) {
        if (left == null || right == null || prefix < 8 || prefix > 30) {
            return false;
        }
        int mask = -1 << (32 - prefix);
        return (toInt(left) & mask) == (toInt(right) & mask);
    }

    static int toInt(Inet4Address address) {
        byte[] bytes = address.getAddress();
        return ((bytes[0] & 0xff) << 24)
                | ((bytes[1] & 0xff) << 16)
                | ((bytes[2] & 0xff) << 8)
                | (bytes[3] & 0xff);
    }
}
