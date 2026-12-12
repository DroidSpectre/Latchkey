package io.latchkey.bridge;

import org.json.JSONObject;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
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
    // Software TLS identity (Dec 2026 experiment, build 125): the keypair is
    // generated in software (default provider, NOT AndroidKeyStore) and the
    // private key is persisted wrapped by this dedicated KEK, mirroring the
    // ECDH identity storage above. The legacy AndroidKeyStore TLS alias is
    // left dormant (not deleted) so rollback to build 124 stays possible;
    // loadOrCreateTls delegates here and never falls back silently.
    static final String TLS_SOFT_PREF = "tls_soft";
    static final String TLS_KEK_ALIAS = "latchkey_lan_tls_kek_v1";
    static final byte[] TLS_AAD =
            "LATCHKEY/LAN/TLS/1".getBytes(StandardCharsets.UTF_8);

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

    static TlsIdentity loadOrCreateTls(Context context) throws LanException {
        return loadOrCreateTlsSoftware(context);
    }

    static TlsIdentity loadOrCreateTlsSoftware(Context context) throws LanException {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String stored = prefs.getString(TLS_SOFT_PREF, null);
        if (stored != null && stored.length() > 0) {
            try {
                byte[] blob = Base64.getDecoder().decode(stored);
                byte[] plain = unwrapTls(blob);
                TlsIdentity identity = decodeTlsSoft(plain);
                Arrays.fill(plain, (byte) 0);
                logTlsIdentity(identity);
                return identity;
            } catch (Exception failure) {
                EventLog.error("lan", "tls-soft-unwrap-failed",
                        "could not unwrap the software LAN TLS identity");
                throw new LanException("software LAN TLS identity could not be unwrapped",
                        failure);
            }
        }
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
            generator.initialize(new ECGenParameterSpec("secp256r1"), RNG);
            KeyPair pair = generator.generateKeyPair();
            long now = System.currentTimeMillis();
            Date notBefore = new Date(now - 24L * 60L * 60L * 1000L);
            Date notAfter = new Date(now + 10L * 365L * 24L * 60L * 60L * 1000L);
            byte[] certDer = buildSelfSignedCert(pair.getPrivate(), pair.getPublic(),
                    notBefore, notAfter);
            CertificateFactory factory = CertificateFactory.getInstance("X.509");
            X509Certificate cert = (X509Certificate) factory.generateCertificate(
                    new ByteArrayInputStream(certDer));
            cert.verify(cert.getPublicKey());
            byte[] plain = encodeTlsSoft(pair.getPrivate(), pair.getPublic(), certDer);
            byte[] blob = wrapTls(plain);
            Arrays.fill(plain, (byte) 0);
            String encoded = Base64.getEncoder().encodeToString(blob);
            boolean committed = prefs.edit()
                    .putString(TLS_SOFT_PREF, encoded)
                    .commit();
            if (!committed) {
                throw new LanException("could not persist the software LAN TLS identity");
            }
            TlsIdentity identity = decodeTlsSoft(encodeTlsSoft(
                    pair.getPrivate(), pair.getPublic(), certDer));
            logTlsIdentity(identity);
            return identity;
        } catch (LanException failure) {
            throw failure;
        } catch (Exception failure) {
            throw new LanException("could not create the LAN TLS identity", failure);
        }
    }

    private static void logTlsIdentity(TlsIdentity identity) throws LanException {
        try {
            byte[] spki = identity.certificate.getPublicKey().getEncoded();
            String fingerprint = hex(MessageDigest.getInstance("SHA-256").digest(spki));
            JSONObject certData = Json.obj();
            Json.put(certData, "subject",
                    identity.certificate.getSubjectX500Principal().getName());
            Json.put(certData, "notBefore", identity.certificate.getNotBefore().getTime());
            Json.put(certData, "notAfter", identity.certificate.getNotAfter().getTime());
            Json.put(certData, "publicKeyAlgorithm",
                    identity.certificate.getPublicKey().getAlgorithm());
            Json.put(certData, "hasSAN",
                    identity.certificate.getSubjectAlternativeNames() != null);
            Json.put(certData, "extendedKeyUsage",
                    identity.certificate.getExtendedKeyUsage() == null
                            ? "" : identity.certificate.getExtendedKeyUsage().toString());
            Json.put(certData, "keyUsage",
                    identity.certificate.getKeyUsage() == null
                            ? "" : Arrays.toString(identity.certificate.getKeyUsage()));
            Json.put(certData, "fingerprintPrefix", fingerprint.substring(0, 8));
            EventLog.info("lan", "tls-identity", "LAN TLS identity loaded", certData);
        } catch (Exception failure) {
            throw new LanException("could not describe the LAN TLS identity", failure);
        }
    }

    private static byte[] encodeTlsSoft(PrivateKey privateKey, PublicKey publicKey,
                                        byte[] certDer) {
        byte[] priv = privateKey.getEncoded();
        byte[] pub = publicKey.getEncoded();
        byte[] out = new byte[12 + priv.length + pub.length + certDer.length];
        putInt(out, 0, priv.length);
        System.arraycopy(priv, 0, out, 4, priv.length);
        putInt(out, 4 + priv.length, pub.length);
        System.arraycopy(pub, 0, out, 8 + priv.length, pub.length);
        putInt(out, 8 + priv.length + pub.length, certDer.length);
        System.arraycopy(certDer, 0, out, 12 + priv.length + pub.length, certDer.length);
        return out;
    }

    private static TlsIdentity decodeTlsSoft(byte[] plain) throws Exception {
        if (plain == null || plain.length < 12) {
            throw new IllegalArgumentException("software LAN TLS identity is empty");
        }
        int privLength = readInt(plain, 0);
        if (privLength <= 0 || 4 + privLength + 4 > plain.length) {
            throw new IllegalArgumentException("software LAN TLS identity is malformed");
        }
        int pubLength = readInt(plain, 4 + privLength);
        if (pubLength <= 0 || 8 + privLength + pubLength + 4 > plain.length) {
            throw new IllegalArgumentException("software LAN TLS identity is malformed");
        }
        int certLength = readInt(plain, 8 + privLength + pubLength);
        if (certLength <= 0
                || 12 + privLength + pubLength + certLength != plain.length) {
            throw new IllegalArgumentException("software LAN TLS identity is malformed");
        }
        byte[] priv = Arrays.copyOfRange(plain, 4, 4 + privLength);
        byte[] pub = Arrays.copyOfRange(plain, 8 + privLength,
                8 + privLength + pubLength);
        byte[] certDer = Arrays.copyOfRange(plain,
                12 + privLength + pubLength, plain.length);
        KeyFactory keyFactory = KeyFactory.getInstance("EC");
        PrivateKey privateKey = keyFactory.generatePrivate(new PKCS8EncodedKeySpec(priv));
        PublicKey publicKey = keyFactory.generatePublic(new X509EncodedKeySpec(pub));
        CertificateFactory certFactory = CertificateFactory.getInstance("X.509");
        X509Certificate cert = (X509Certificate) certFactory.generateCertificate(
                new ByteArrayInputStream(certDer));
        Arrays.fill(priv, (byte) 0);
        byte[] spki = cert.getPublicKey().getEncoded();
        if (!Arrays.equals(spki, pub)) {
            throw new IllegalArgumentException(
                    "software LAN TLS certificate does not match its key");
        }
        byte[] hash = MessageDigest.getInstance("SHA-256").digest(spki);
        return new TlsIdentity(privateKey, cert, hash, hex(hash));
    }

    // Hand-built DER self-signed cert (no BouncyCastle; SAN/EKU builder APIs
    // are absent from the android-35 stub — javac-verified in build 122).
    // SANs are static (127.0.0.1 + localhost): LAN binds dynamic addresses,
    // but our client pins by SPKI hash and disables endpoint identification,
    // so SAN mismatch is inert by design. Do not "fix" into per-bind regen.
    static byte[] buildSelfSignedCert(PrivateKey privateKey, PublicKey publicKey,
                                      Date notBefore, Date notAfter) throws Exception {
        byte[] serial = new byte[16];
        RNG.nextBytes(serial);
        serial[0] &= 0x7F;
        if (serial[0] == 0) {
            serial[0] = 1;
        }
        byte[] name = derSeq(derSet(derSeq(derOid(2, 5, 4, 3), derUtf8("Latchkey LAN"))));
        byte[] algId = derSeq(derOid(1, 2, 840, 10045, 4, 3, 2));
        byte[] basicConstraints = derSeq(derOid(2, 5, 29, 19),
                derBoolean(true), derOctetString(derSeq()));
        byte[] keyUsageBits = new byte[]{(byte) 0x07, (byte) 0x80};
        byte[] keyUsage = derSeq(derOid(2, 5, 29, 15), derBoolean(true),
                derOctetString(derTlv(0x03, keyUsageBits)));
        byte[] sanValue = derSeq(derImplicit(7, new byte[]{127, 0, 0, 1}),
                derImplicit(2, "localhost".getBytes(StandardCharsets.US_ASCII)));
        byte[] subjectAltName = derSeq(derOid(2, 5, 29, 17), derOctetString(sanValue));
        byte[] extendedKeyUsage = derSeq(derOid(2, 5, 29, 37),
                derOctetString(derSeq(derOid(1, 3, 6, 1, 5, 5, 7, 3, 1))));
        byte[] extensions = derExplicit(3,
                derSeq(basicConstraints, keyUsage, subjectAltName, extendedKeyUsage));
        byte[] tbs = derSeq(
                derExplicit(0, derInteger(BigInteger.valueOf(2))),
                derInteger(new BigInteger(1, serial)),
                algId,
                name,
                derSeq(derUtcTime(notBefore), derUtcTime(notAfter)),
                name,
                publicKey.getEncoded(),
                extensions);
        Signature signer = Signature.getInstance("SHA256withECDSA");
        signer.initSign(privateKey);
        signer.update(tbs);
        byte[] signature = signer.sign();
        return derSeq(tbs, algId, derBitString(signature));
    }

    private static byte[] derConcat(byte[]... parts) {
        int total = 0;
        for (byte[] part : parts) {
            total += part.length;
        }
        byte[] out = new byte[total];
        int offset = 0;
        for (byte[] part : parts) {
            System.arraycopy(part, 0, out, offset, part.length);
            offset += part.length;
        }
        return out;
    }

    private static byte[] derLength(int length) {
        if (length < 128) {
            return new byte[]{(byte) length};
        }
        if (length < 256) {
            return new byte[]{(byte) 0x81, (byte) length};
        }
        return new byte[]{(byte) 0x82, (byte) (length >> 8), (byte) length};
    }

    private static byte[] derTlv(int tag, byte[] value) {
        return derConcat(new byte[]{(byte) tag}, derLength(value.length), value);
    }

    private static byte[] derSeq(byte[]... parts) {
        return derTlv(0x30, derConcat(parts));
    }

    private static byte[] derSet(byte[]... parts) {
        return derTlv(0x31, derConcat(parts));
    }

    private static byte[] derOid(int... arcs) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(arcs[0] * 40 + arcs[1]);
        for (int i = 2; i < arcs.length; i++) {
            int value = arcs[i];
            if (value == 0) {
                out.write(0);
            } else {
                int groups = (32 - Integer.numberOfLeadingZeros(value) + 6) / 7;
                for (int j = groups - 1; j >= 0; j--) {
                    out.write(((value >> (7 * j)) & 0x7F) | (j > 0 ? 0x80 : 0x00));
                }
            }
        }
        return derTlv(0x06, out.toByteArray());
    }

    private static byte[] derUtf8(String value) {
        return derTlv(0x0C, value.getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] derBoolean(boolean value) {
        return derTlv(0x01, new byte[]{value ? (byte) 0xFF : (byte) 0x00});
    }

    private static byte[] derBitString(byte[] value) {
        return derTlv(0x03, derConcat(new byte[]{0}, value));
    }

    private static byte[] derOctetString(byte[] value) {
        return derTlv(0x04, value);
    }

    private static byte[] derInteger(BigInteger value) {
        return derTlv(0x02, value.toByteArray());
    }

    private static byte[] derUtcTime(Date when) {
        java.text.SimpleDateFormat format = new java.text.SimpleDateFormat(
                "yyMMddHHmmss'Z'", java.util.Locale.US);
        format.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        return derTlv(0x17, format.format(when).getBytes(StandardCharsets.US_ASCII));
    }

    private static byte[] derExplicit(int number, byte[] value) {
        return derTlv(0xA0 + number, value);
    }

    private static byte[] derImplicit(int number, byte[] value) {
        return derTlv(0x80 + number, value);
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
            if (keyStore.containsAlias(TLS_KEK_ALIAS)) {
                keyStore.deleteEntry(TLS_KEK_ALIAS);
            }
            // Prefs clear below also removes TLS_SOFT_PREF (software TLS blob).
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

    private static SecretKey getOrCreateTlsKek() throws Exception {
        KeyStore keyStore = KeyStore.getInstance("AndroidKeyStore");
        keyStore.load(null);
        if (!keyStore.containsAlias(TLS_KEK_ALIAS)) {
            KeyGenerator generator = KeyGenerator.getInstance(
                    KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
            KeyGenParameterSpec spec = new KeyGenParameterSpec.Builder(
                    TLS_KEK_ALIAS,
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
        return (SecretKey) keyStore.getKey(TLS_KEK_ALIAS, null);
    }

    private static byte[] wrapTls(byte[] plain) throws Exception {
        SecretKey kek = getOrCreateTlsKek();
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, kek);
        cipher.updateAAD(TLS_AAD);
        byte[] iv = cipher.getIV();
        byte[] ciphertext = cipher.doFinal(plain);
        byte[] out = new byte[iv.length + ciphertext.length];
        System.arraycopy(iv, 0, out, 0, iv.length);
        System.arraycopy(ciphertext, 0, out, iv.length, ciphertext.length);
        return out;
    }

    private static byte[] unwrapTls(byte[] blob) throws Exception {
        if (blob == null || blob.length <= Crypto.NONCE_BYTES) {
            throw new IllegalArgumentException(
                    "wrapped software LAN TLS identity is too short");
        }
        SecretKey kek = getOrCreateTlsKek();
        byte[] iv = Arrays.copyOfRange(blob, 0, Crypto.NONCE_BYTES);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, kek,
                new GCMParameterSpec(Crypto.TAG_BITS, iv));
        cipher.updateAAD(TLS_AAD);
        return cipher.doFinal(blob, Crypto.NONCE_BYTES, blob.length - Crypto.NONCE_BYTES);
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
