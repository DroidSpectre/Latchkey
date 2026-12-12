package io.latchkey.bridge;

import org.json.JSONObject;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECFieldFp;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.ECPoint;
import java.security.spec.ECPublicKeySpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;
import java.util.Base64;
import java.util.Date;

import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.security.auth.x500.X500Principal;

final class LanIdentity {
    static final String TLS_ALIAS = "latchkey_lan_tls_v1";
    static final String KEK_ALIAS = "latchkey_lan_ecdh_v1";
    static final String PREFS = "latchkey-lan-identity";
    static final String PREF_ECDH = "ecdh";
    static final byte[] ECDH_AAD =
            "LATCHKEY/LAN/ECDH/1".getBytes(StandardCharsets.UTF_8);

    private static final X500Principal TLS_SUBJECT = new X500Principal("CN=Latchkey LAN");
    private static final SecureRandom RNG = new SecureRandom();
    private static ECParameterSpec ecParameters;

    static final class EcIdentity {
        final PrivateKey privateKey;
        final PublicKey publicKey;
        final byte[] point;

        EcIdentity(PrivateKey privateKey, PublicKey publicKey, byte[] point) {
            this.privateKey = privateKey;
            this.publicKey = publicKey;
            this.point = point;
        }
    }

    static final class TlsIdentity {
        final PrivateKey privateKey;
        final X509Certificate certificate;
        final byte[] spkiHash;
        final String fingerprint;

        TlsIdentity(PrivateKey privateKey, X509Certificate certificate,
                    byte[] spkiHash, String fingerprint) {
            this.privateKey = privateKey;
            this.certificate = certificate;
            this.spkiHash = spkiHash;
            this.fingerprint = fingerprint;
        }
    }

    private LanIdentity() {
    }

    static EcIdentity loadOrCreateEc(Context context) throws LanException {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String stored = prefs.getString(PREF_ECDH, null);
        if (stored != null && stored.length() > 0) {
            try {
                byte[] blob = Base64.getDecoder().decode(stored);
                byte[] plain = unwrap(blob);
                EcIdentity identity = decodeEc(plain);
                Arrays.fill(plain, (byte) 0);
                return identity;
            } catch (Exception failure) {
                EventLog.error("lan", "identity-unwrap-failed",
                        "could not unwrap the LAN identity");
                throw new LanException("LAN identity could not be unwrapped", failure);
            }
        }
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
            generator.initialize(new ECGenParameterSpec("secp256r1"), RNG);
            KeyPair pair = generator.generateKeyPair();
            ECPublicKey publicKey = (ECPublicKey) pair.getPublic();
            byte[] point = encodePoint(publicKey);
            byte[] plain = encodeEc(pair.getPrivate(), publicKey);
            byte[] blob = wrap(plain);
            Arrays.fill(plain, (byte) 0);
            String encoded = Base64.getEncoder().encodeToString(blob);
            long now = System.currentTimeMillis();
            boolean committed = prefs.edit()
                    .putString(PREF_ECDH, encoded)
                    .putLong("created", now)
                    .commit();
            if (!committed) {
                throw new LanException("could not persist the LAN identity");
            }
            return new EcIdentity(pair.getPrivate(), publicKey, point);
        } catch (LanException failure) {
            throw failure;
        } catch (Exception failure) {
            throw new LanException("could not create the LAN identity", failure);
        }
    }

    static TlsIdentity loadOrCreateTls() throws LanException {
        try {
            KeyStore keyStore = KeyStore.getInstance("AndroidKeyStore");
            keyStore.load(null);
            // Cert-cutoff gate (Dec 2026): delete+recreate ONLY certs issued
            // before the LAN TLS fix (notBefore < 2026-12-12). Newer certs are
            // kept stable so the SPKI pin does not churn on every load
            // (122 deleted unconditionally — fingerprints changed per start).
            boolean needCreate = !keyStore.containsAlias(TLS_ALIAS);
            if (!needCreate) {
                Certificate existing = keyStore.getCertificate(TLS_ALIAS);
                if (existing instanceof X509Certificate) {
                    long notBefore = ((X509Certificate) existing).getNotBefore().getTime();
                    if (notBefore < 1797033600000L) { // 2026-12-12T00:00:00Z
                        keyStore.deleteEntry(TLS_ALIAS);
                        needCreate = true;
                    }
                } else {
                    needCreate = true;
                }
            }
            if (needCreate) {
                KeyPairGenerator generator = KeyPairGenerator.getInstance(
                        KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore");
                long now = System.currentTimeMillis();
                KeyGenParameterSpec.Builder builder = new KeyGenParameterSpec.Builder(
                        TLS_ALIAS,
                        KeyProperties.PURPOSE_SIGN | KeyProperties.PURPOSE_VERIFY)
                        .setAlgorithmParameterSpec(new ECGenParameterSpec("secp256r1"))
                        .setDigests(KeyProperties.DIGEST_SHA256,
                                KeyProperties.DIGEST_SHA384,
                                KeyProperties.DIGEST_SHA512)
                        .setCertificateSubject(new X500Principal("CN=Latchkey LAN"))
                        .setCertificateSerialNumber(new BigInteger(64, RNG).add(BigInteger.ONE))
                        .setCertificateNotBefore(new Date(now - 24L * 60L * 60L * 1000L))
                        .setCertificateNotAfter(new Date(now + 10L * 365L * 24L * 60L * 60L * 1000L))
                        // NOTE: setKeyUsage / setSubjectAlternativeNames do NOT
                        // exist in the android-35 stub jar this pipeline
                        // compiles against (verified by javac). SAN/EKU via
                        // KeyGenParameterSpec requires a newer compile SDK
                        // or BouncyCastle ASN.1 (not vendored). The load-bearing
                        // change here is delete+recreate with explicit
                        // KeyUsage.Sign via PURPOSE flags (already set above):
                        // fresh cert, same alias, new fingerprint (re-pair once).
                        ;
                KeyGenParameterSpec spec = builder.build();
                generator.initialize(spec);
                generator.generateKeyPair();
                keyStore.load(null);
            }
            PrivateKey privateKey = (PrivateKey) keyStore.getKey(TLS_ALIAS, null);
            Certificate certificate = keyStore.getCertificate(TLS_ALIAS);
            if (privateKey == null || !(certificate instanceof X509Certificate)) {
                throw new LanException("LAN TLS identity is unavailable");
            }
            X509Certificate x509 = (X509Certificate) certificate;
            byte[] spki = x509.getPublicKey().getEncoded();
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(spki);
            String fingerprint = hex(hash);
            JSONObject certData = Json.obj();
            Json.put(certData, "subject", x509.getSubjectX500Principal().getName());
            Json.put(certData, "notBefore", x509.getNotBefore().getTime());
            Json.put(certData, "notAfter", x509.getNotAfter().getTime());
            Json.put(certData, "publicKeyAlgorithm",
                    x509.getPublicKey().getAlgorithm());
            Json.put(certData, "hasSAN", x509.getSubjectAlternativeNames() != null);
            Json.put(certData, "extendedKeyUsage",
                    x509.getExtendedKeyUsage() == null ? "" : x509.getExtendedKeyUsage().toString());
            Json.put(certData, "keyUsage",
                    x509.getKeyUsage() == null ? "" : java.util.Arrays.toString(x509.getKeyUsage()));
            Json.put(certData, "fingerprintPrefix", fingerprint.substring(0, 8));
            EventLog.info("lan", "tls-identity",
                    "LAN TLS identity loaded", certData);
            return new TlsIdentity(privateKey, x509, hash, fingerprint);
        } catch (LanException failure) {
            throw failure;
        } catch (Exception failure) {
            throw new LanException("could not create the LAN TLS identity", failure);
        }
    }

    static byte[] encodePoint(ECPublicKey key) {
        byte[] out = new byte[65];
        out[0] = 0x04;
        copyCoordinate(key.getW().getAffineX(), out, 1);
        copyCoordinate(key.getW().getAffineY(), out, 33);
        return out;
    }

    private static void copyCoordinate(BigInteger value, byte[] out, int offset) {
        byte[] bytes = value.toByteArray();
        int start = 0;
        if (bytes.length > 32 && bytes[0] == 0) {
            start = 1;
        }
        int length = bytes.length - start;
        if (length > 32) {
            throw new IllegalArgumentException("coordinate is too large");
        }
        System.arraycopy(bytes, start, out, offset + 32 - length, length);
    }

    static ECPublicKey decodePoint(byte[] point) throws LanException {
        if (point == null || point.length != 65 || point[0] != 0x04) {
            throw new LanException("invalid ECDH public key");
        }
        ECParameterSpec params = parameters();
        BigInteger x = new BigInteger(1, Arrays.copyOfRange(point, 1, 33));
        BigInteger y = new BigInteger(1, Arrays.copyOfRange(point, 33, 65));
        BigInteger p = ((ECFieldFp) params.getCurve().getField()).getP();
        if (x.signum() < 0 || y.signum() < 0 || x.compareTo(p) >= 0 || y.compareTo(p) >= 0) {
            throw new LanException("ECDH public key is outside the curve");
        }
        BigInteger left = y.multiply(y).mod(p);
        BigInteger right = x.multiply(x).multiply(x)
                .add(params.getCurve().getA().multiply(x))
                .add(params.getCurve().getB())
                .mod(p);
        if (!left.equals(right)) {
            throw new LanException("ECDH public key is not on the curve");
        }
        try {
            KeyFactory factory = KeyFactory.getInstance("EC");
            return (ECPublicKey) factory.generatePublic(
                    new ECPublicKeySpec(new ECPoint(x, y), params));
        } catch (Exception failure) {
            throw new LanException("could not decode the ECDH public key", failure);
        }
    }

    static byte[] agree(PrivateKey mine, PublicKey peer) throws LanException {
        try {
            KeyAgreement agreement = KeyAgreement.getInstance("ECDH");
            agreement.init(mine);
            agreement.doPhase(peer, true);
            return agreement.generateSecret();
        } catch (Exception failure) {
            throw new LanException("ECDH agreement failed", failure);
        }
    }

    static ECParameterSpec parameters() throws LanException {
        if (ecParameters == null) {
            try {
                java.security.AlgorithmParameters parameters =
                        java.security.AlgorithmParameters.getInstance("EC");
                parameters.init(new ECGenParameterSpec("secp256r1"));
                ecParameters = parameters.getParameterSpec(ECParameterSpec.class);
            } catch (Exception failure) {
                throw new LanException("P-256 parameters are unavailable", failure);
            }
        }
        return ecParameters;
    }

    static String fingerprint(byte[] spki) throws LanException {
        try {
            return hex(MessageDigest.getInstance("SHA-256").digest(spki));
        } catch (Exception failure) {
            throw new LanException("could not fingerprint the certificate", failure);
        }
    }

    static void rotate(Context context) throws LanException {
        try {
            KeyStore keyStore = KeyStore.getInstance("AndroidKeyStore");
            keyStore.load(null);
            if (keyStore.containsAlias(TLS_ALIAS)) {
                keyStore.deleteEntry(TLS_ALIAS);
            }
            if (keyStore.containsAlias(KEK_ALIAS)) {
                keyStore.deleteEntry(KEK_ALIAS);
            }
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit().clear().commit();
        } catch (Exception failure) {
            throw new LanException("could not reset the LAN identity", failure);
        }
    }

    private static byte[] encodeEc(PrivateKey privateKey, PublicKey publicKey) {
        byte[] priv = privateKey.getEncoded();
        byte[] pub = publicKey.getEncoded();
        byte[] out = new byte[8 + priv.length + pub.length];
        putInt(out, 0, priv.length);
        System.arraycopy(priv, 0, out, 4, priv.length);
        putInt(out, 4 + priv.length, pub.length);
        System.arraycopy(pub, 0, out, 8 + priv.length, pub.length);
        return out;
    }

    private static EcIdentity decodeEc(byte[] plain) throws Exception {
        if (plain == null || plain.length < 8) {
            throw new IllegalArgumentException("LAN identity is empty");
        }
        int privLength = readInt(plain, 0);
        if (privLength <= 0 || 4 + privLength + 4 > plain.length) {
            throw new IllegalArgumentException("LAN identity is malformed");
        }
        int pubLength = readInt(plain, 4 + privLength);
        if (pubLength <= 0 || 8 + privLength + pubLength != plain.length) {
            throw new IllegalArgumentException("LAN identity is malformed");
        }
        byte[] priv = Arrays.copyOfRange(plain, 4, 4 + privLength);
        byte[] pub = Arrays.copyOfRange(plain, 8 + privLength, plain.length);
        KeyFactory factory = KeyFactory.getInstance("EC");
        PrivateKey privateKey = factory.generatePrivate(new PKCS8EncodedKeySpec(priv));
        ECPublicKey publicKey = (ECPublicKey) factory.generatePublic(
                new X509EncodedKeySpec(pub));
        Arrays.fill(priv, (byte) 0);
        return new EcIdentity(privateKey, publicKey, encodePoint(publicKey));
    }

    private static void putInt(byte[] out, int offset, int value) {
        out[offset] = (byte) (value >>> 24);
        out[offset + 1] = (byte) (value >>> 16);
        out[offset + 2] = (byte) (value >>> 8);
        out[offset + 3] = (byte) value;
    }

    private static int readInt(byte[] in, int offset) {
        return ((in[offset] & 0xff) << 24)
                | ((in[offset + 1] & 0xff) << 16)
                | ((in[offset + 2] & 0xff) << 8)
                | (in[offset + 3] & 0xff);
    }

    private static SecretKey getOrCreateKek() throws Exception {
        KeyStore keyStore = KeyStore.getInstance("AndroidKeyStore");
        keyStore.load(null);
        if (!keyStore.containsAlias(KEK_ALIAS)) {
            KeyGenerator generator = KeyGenerator.getInstance(
                    KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
            KeyGenParameterSpec spec = new KeyGenParameterSpec.Builder(
                    KEK_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .setUserAuthenticationRequired(false)
                    .build();
            generator.init(spec);
            generator.generateKey();
            keyStore.load(null);
        }
        return (SecretKey) keyStore.getKey(KEK_ALIAS, null);
    }

    private static byte[] wrap(byte[] plain) throws Exception {
        SecretKey kek = getOrCreateKek();
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, kek);
        cipher.updateAAD(ECDH_AAD);
        byte[] iv = cipher.getIV();
        byte[] ciphertext = cipher.doFinal(plain);
        byte[] out = new byte[iv.length + ciphertext.length];
        System.arraycopy(iv, 0, out, 0, iv.length);
        System.arraycopy(ciphertext, 0, out, iv.length, ciphertext.length);
        return out;
    }

    private static byte[] unwrap(byte[] blob) throws Exception {
        if (blob == null || blob.length <= Crypto.NONCE_BYTES) {
            throw new IllegalArgumentException("wrapped LAN identity is too short");
        }
        SecretKey kek = getOrCreateKek();
        byte[] iv = Arrays.copyOfRange(blob, 0, Crypto.NONCE_BYTES);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, kek,
                new GCMParameterSpec(Crypto.TAG_BITS, iv));
        cipher.updateAAD(ECDH_AAD);
        return cipher.doFinal(blob, Crypto.NONCE_BYTES, blob.length - Crypto.NONCE_BYTES);
    }

    private static String hex(byte[] bytes) {
        StringBuilder out = new StringBuilder(bytes.length * 2);
        for (byte value : bytes) {
            String hex = Integer.toHexString(value & 0xff);
            if (hex.length() == 1) {
                out.append('0');
            }
            out.append(hex);
        }
        return out.toString();
    }
}
