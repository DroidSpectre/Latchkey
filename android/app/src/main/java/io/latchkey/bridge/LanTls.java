package io.latchkey.bridge;

import java.net.Inet4Address;
import java.net.InetSocketAddress;
import java.security.MessageDigest;
import java.security.Principal;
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
import javax.net.ssl.X509ExtendedKeyManager;
import javax.net.ssl.X509TrustManager;

final class LanTls {
    private static final SecureRandom RNG = new SecureRandom();

    private LanTls() {
    }

    static SSLContext serverContext(LanIdentity.TlsIdentity identity) throws LanException {
        try {
            SSLContext context = SSLContext.getInstance("TLS");
            KeyManager manager = new IdentityKeyManager(identity);
            context.init(new KeyManager[]{manager}, null, RNG);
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
        try {
            SSLSocketFactory factory = context.getSocketFactory();
            SSLSocket socket = (SSLSocket) factory.createSocket();
            socket.setSoTimeout(timeoutMs);
            socket.connect(new InetSocketAddress(host, port), timeoutMs);
            SSLParameters parameters = socket.getSSLParameters();
            parameters.setProtocols(protocols(socket.getSupportedProtocols()));
            parameters.setEndpointIdentificationAlgorithm(null);
            socket.setSSLParameters(parameters);
            socket.startHandshake();
            return socket;
        } catch (Exception failure) {
            throw new LanException("could not connect to the LAN peer", failure);
        }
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

    private static final class IdentityKeyManager extends X509ExtendedKeyManager {
        private static final String ALIAS = "latchkey-lan";
        private final PrivateKey key;
        private final X509Certificate[] chain;

        IdentityKeyManager(LanIdentity.TlsIdentity identity) {
            this.key = identity.privateKey;
            this.chain = new X509Certificate[]{identity.certificate};
        }

        @Override
        public String[] getClientAliases(String keyType, Principal[] issuers) {
            return new String[]{ALIAS};
        }

        @Override
        public String chooseClientAlias(String[] keyType, Principal[] issuers,
                                       java.net.Socket socket) {
            return ALIAS;
        }

        @Override
        public String[] getServerAliases(String keyType, Principal[] issuers) {
            return new String[]{ALIAS};
        }

        @Override
        public String chooseServerAlias(String keyType, Principal[] issuers,
                                        java.net.Socket socket) {
            return ALIAS;
        }

        @Override
        public String chooseEngineClientAlias(String[] keyType, Principal[] issuers,
                                              javax.net.ssl.SSLEngine engine) {
            return ALIAS;
        }

        @Override
        public String chooseEngineServerAlias(String keyType, Principal[] issuers,
                                              javax.net.ssl.SSLEngine engine) {
            return ALIAS;
        }

        @Override
        public X509Certificate[] getCertificateChain(String alias) {
            return ALIAS.equals(alias) ? chain.clone() : null;
        }

        @Override
        public PrivateKey getPrivateKey(String alias) {
            return ALIAS.equals(alias) ? key : null;
        }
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
