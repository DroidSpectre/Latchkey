package io.latchkey.bridge;

import org.json.JSONObject;

import java.net.Inet4Address;
import java.net.InetSocketAddress;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import javax.net.ssl.KeyManager;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.SSLServerSocketFactory;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

final class LanTls {
    private static final SecureRandom RNG = new SecureRandom();

    private LanTls() {
    }

    static SSLContext serverContext(LanIdentity.TlsIdentity identity) throws LanException {
        try {
            // Software-key experiment (Dec 2026, build 125): serve TLS from
            // the software-generated identity via an in-memory PKCS12 store.
            // The platform KeyManagerFactory mechanism (build 119) is
            // retained; only the key source changes — one variable. The
            // "TLSv1.2" pin from build 121 was falsified live and is NOT
            // reintroduced (Micro-Debug: one variable per build).
            java.security.KeyStore store = java.security.KeyStore.getInstance("PKCS12");
            store.load(null, null);
            store.setKeyEntry("latchkey-lan", identity.privateKey, null,
                    new java.security.cert.Certificate[]{identity.certificate});
            javax.net.ssl.KeyManagerFactory factory =
                    javax.net.ssl.KeyManagerFactory.getInstance(
                            javax.net.ssl.KeyManagerFactory.getDefaultAlgorithm());
            factory.init(store, null);
            SSLContext context = SSLContext.getInstance("TLS");
            context.init(factory.getKeyManagers(), null, RNG);
            return context;
        } catch (Exception failure) {
            throw new LanException("could not start the LAN TLS server", failure);
        }
    }

    static SSLContext clientContext(byte[] fingerprint) throws LanException {
        try {
            SSLContext context = SSLContext.getInstance("TLS");
            context.init(null, new TrustManager[]{new PinningTrustManager(fingerprint)}, RNG);
            return context;
        } catch (Exception failure) {
            throw new LanException("could not start the LAN TLS client", failure);
        }
    }

    static SSLSocket connect(String host, int port, SSLContext context) throws LanException {
        return connect(host, port, context, 8000);
    }

    static SSLSocket connect(String host, int port, SSLContext context, int timeoutMs)
            throws LanException {
        String stage = "create-socket";
        try {
            SSLSocketFactory factory = context.getSocketFactory();
            SSLSocket socket = (SSLSocket) factory.createSocket();
            socket.setSoTimeout(timeoutMs);
            stage = "tcp-connect";
            socket.connect(new InetSocketAddress(host, port), timeoutMs);
            stage = "configure";
            SSLParameters parameters = socket.getSSLParameters();
            String[] enabled = protocols(socket.getSupportedProtocols());
            parameters.setProtocols(enabled);
            parameters.setEndpointIdentificationAlgorithm(null);
            socket.setSSLParameters(parameters);
            stage = "handshake";
            socket.startHandshake();
            EventLog.info("lan-tls", "connect-ok", "connected to " + host + ":" + port,
                    connectData(host, port, timeoutMs, enabled, socket));
            return socket;
        } catch (Exception failure) {
            JSONObject data = Json.obj();
            Json.put(data, "stage", stage);
            Json.put(data, "target", host + ":" + port);
            Json.put(data, "timeoutMs", timeoutMs);
            Json.put(data, "exception", failure.getClass().getName());
            Json.put(data, "cause", causeChain(failure));
            EventLog.warn("lan-tls", "connect-failed",
                    "LAN connect failed at " + stage, data);
            throw new LanException("could not connect to the LAN peer", failure);
        }
    }

    private static JSONObject connectData(String host, int port, int timeoutMs,
                                          String[] enabled, SSLSocket socket) {
        JSONObject data = Json.obj();
        Json.put(data, "target", host + ":" + port);
        Json.put(data, "timeoutMs", timeoutMs);
        Json.put(data, "enabledProtocols", String.join(",", enabled));
        try {
            Json.put(data, "protocol", socket.getSession().getProtocol());
            Json.put(data, "cipher", socket.getSession().getCipherSuite());
        } catch (Exception ignored) {
        }
        return data;
    }

    static String joinProtocols(String[] protocols) {
        if (protocols == null) return "";
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < protocols.length; i++) {
            if (i > 0) out.append(',');
            out.append(protocols[i]);
        }
        return out.toString();
    }

    static String causeChain(Throwable failure) {
        StringBuilder out = new StringBuilder();
        Throwable cursor = failure;
        int depth = 0;
        while (cursor != null && depth < 3) {
            if (out.length() > 0) out.append(" <- ");
            out.append(cursor.getClass().getSimpleName());
            String message = cursor.getMessage();
            if (message != null && message.length() > 0) {
                out.append(": ").append(truncate(message, 160));
            }
            cursor = cursor.getCause();
            depth++;
        }
        return out.toString();
    }

    private static String truncate(String value, int max) {
        if (value == null) return "";
        String clean = value.replace('\n', ' ').replace('\r', ' ')
                .replace('\t', ' ').trim();
        return clean.length() <= max ? clean : clean.substring(0, max) + "...";
    }

    static SSLServerSocket serverSocket(int port, Inet4Address bind, SSLContext context)
            throws LanException {
        try {
            SSLServerSocketFactory factory = context.getServerSocketFactory();
            SSLServerSocket socket = (SSLServerSocket) factory.createServerSocket();
            socket.setReuseAddress(true);
            socket.bind(new InetSocketAddress(bind, port), 32);
            socket.setEnabledProtocols(protocols(socket.getSupportedProtocols()));
            socket.setNeedClientAuth(false);
            return socket;
        } catch (Exception failure) {
            throw new LanException("could not listen on the LAN port", failure);
        }
    }

    static byte[] sha256(byte[] data) throws LanException {
        try {
            return MessageDigest.getInstance("SHA-256").digest(data);
        } catch (Exception failure) {
            throw new LanException("SHA-256 is unavailable", failure);
        }
    }

    private static String[] protocols(String[] supported) {
        List<String> out = new ArrayList<String>();
        for (String protocol : supported) {
            if ("TLSv1.2".equals(protocol) || "TLSv1.3".equals(protocol)) {
                out.add(protocol);
            }
        }
        if (out.isEmpty()) {
            out.add("TLSv1.2");
        }
        return out.toArray(new String[0]);
    }


    private static final class PinningTrustManager implements X509TrustManager {
        private final byte[] expected;

        PinningTrustManager(byte[] expected) {
            this.expected = expected == null ? new byte[0] : expected.clone();
        }

        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType)
                throws CertificateException {
            throw new CertificateException("client certificates are not used");
        }

        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType)
                throws CertificateException {
            if (chain == null || chain.length == 0) {
                throw new CertificateException("LAN peer did not present a certificate");
            }
            if (expected.length != 32) {
                throw new CertificateException("LAN certificate pin is missing");
            }
            X509Certificate certificate = chain[0];
            certificate.checkValidity();
            try {
                byte[] hash = MessageDigest.getInstance("SHA-256")
                        .digest(certificate.getPublicKey().getEncoded());
                if (!MessageDigest.isEqual(hash, expected)) {
                    throw new CertificateException("LAN certificate pin mismatch");
                }
            } catch (CertificateException failure) {
                throw failure;
            } catch (Exception failure) {
                throw new CertificateException("could not verify the LAN certificate");
            }
        }

        @Override
        public X509Certificate[] getAcceptedIssuers() {
            return new X509Certificate[0];
        }
    }
}
