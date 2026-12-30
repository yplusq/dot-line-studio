package com.dotline.studio.export;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Pure-Java APK Signature Scheme v2 signer (RSASSA-PKCS1-v1_5 with SHA-256, algo ID 0x0103).
 * Generates a self-signed X.509 certificate without BouncyCastle or sun.* APIs and persists
 * the device keypair so regenerated icon packs can cleanly update previously installed packs.
 */
public class ApkV2Signer {
    private static final int APK_SIG_SCHEME_V2_BLOCK_ID = 0x7109871a;
    private static final int SIGNATURE_RSA_PKCS1_V15_SHA256 = 0x0103;
    private static final int CHUNK_SIZE = 1048576; // 1 MiB
    private static final byte[] APK_SIG_BLOCK_MAGIC =
            "APK Sig Block 42".getBytes(StandardCharsets.US_ASCII);

    public static class SigningIdentity {
        public final PrivateKey privateKey;
        public final PublicKey publicKey;
        public final byte[] certDer;

        public SigningIdentity(PrivateKey privateKey, PublicKey publicKey, byte[] certDer) {
            this.privateKey = privateKey;
            this.publicKey = publicKey;
            this.certDer = certDer;
        }
    }

    public static SigningIdentity loadOrCreateIdentity(File storeFile) throws Exception {
        if (storeFile != null && storeFile.exists()) {
            try (DataInputStream dis = new DataInputStream(new FileInputStream(storeFile))) {
                int privLen = dis.readInt();
                byte[] privBytes = new byte[privLen];
                dis.readFully(privBytes);
                int pubLen = dis.readInt();
                byte[] pubBytes = new byte[pubLen];
                dis.readFully(pubBytes);
                int certLen = dis.readInt();
                byte[] certBytes = new byte[certLen];
                dis.readFully(certBytes);

                KeyFactory kf = KeyFactory.getInstance("RSA");
                PrivateKey priv = kf.generatePrivate(new PKCS8EncodedKeySpec(privBytes));
                PublicKey pub = kf.generatePublic(new X509EncodedKeySpec(pubBytes));
                return new SigningIdentity(priv, pub, certBytes);
            } catch (Exception ignored) {
                // Regenerate if corrupt
            }
        }

        KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
        kpg.initialize(2048, new SecureRandom());
        KeyPair kp = kpg.generateKeyPair();
        byte[] certDer = createSelfSignedCertDer(kp, "CN=DotLine Studio, O=DotLine, C=DE");

        if (storeFile != null) {
            File parent = storeFile.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            try (DataOutputStream dos = new DataOutputStream(new FileOutputStream(storeFile))) {
                byte[] privBytes = kp.getPrivate().getEncoded();
                byte[] pubBytes = kp.getPublic().getEncoded();
                dos.writeInt(privBytes.length);
                dos.write(privBytes);
                dos.writeInt(pubBytes.length);
                dos.write(pubBytes);
                dos.writeInt(certDer.length);
                dos.write(certDer);
            }
        }
        return new SigningIdentity(kp.getPrivate(), kp.getPublic(), certDer);
    }

    public static void signAndWrite(AlignedZipWriter.Sections sections,
                                    SigningIdentity id,
                                    OutputStream out) throws Exception {
        byte[] contents = sections.contents;
        byte[] cd = sections.centralDirectory;
        byte[] eocdForDigest = sections.eocd.clone();

        // For v2 digest calculation, EOCD cd_offset must equal the APK Signing Block start offset
        putU32Le(eocdForDigest, 16, contents.length);

        byte[] contentDigest = computeContentDigestSha256(contents, cd, eocdForDigest);

        // digests sequence: lp( lp(uint32 algo, lp(digest)) )
        byte[] digestPair = concat(u32Le(SIGNATURE_RSA_PKCS1_V15_SHA256), lenPrefixed(contentDigest));
        byte[] digests = lenPrefixed(lenPrefixed(digestPair));

        // certificates sequence: lp( lp(certDer) )
        byte[] certificates = lenPrefixed(lenPrefixed(id.certDer));

        // additional_attributes: empty lp
        byte[] addAttrs = u32Le(0);

        byte[] signedData = concat(digests, certificates, addAttrs);

        // Sign signedData with SHA256withRSA
        Signature sig = Signature.getInstance("SHA256withRSA");
        sig.initSign(id.privateKey);
        sig.update(signedData);
        byte[] sigBytes = sig.sign();

        byte[] sigPair = concat(u32Le(SIGNATURE_RSA_PKCS1_V15_SHA256), lenPrefixed(sigBytes));
        byte[] signatures = lenPrefixed(lenPrefixed(sigPair));

        byte[] publicKey = lenPrefixed(id.publicKey.getEncoded());
        byte[] signer = concat(lenPrefixed(signedData), signatures, publicKey);
        byte[] signers = lenPrefixed(lenPrefixed(signer));

        // Build APK Signing Block: uint64 size + pairs + uint64 size + magic
        // pair = uint64 (4 + value.len) + uint32 id + value
        long pairSize = 8L + 4L + signers.length;
        long sizeField = pairSize + 8L + 16L;

        ByteBuffer sigBlock = ByteBuffer.allocate((int) (8L + sizeField))
                .order(ByteOrder.LITTLE_ENDIAN);
        sigBlock.putLong(sizeField);
        sigBlock.putLong(4L + signers.length);
        sigBlock.putInt(APK_SIG_SCHEME_V2_BLOCK_ID);
        sigBlock.put(signers);
        sigBlock.putLong(sizeField);
        sigBlock.put(APK_SIG_BLOCK_MAGIC);
        byte[] sigBlockBytes = sigBlock.array();

        // Update EOCD cd_offset to point past the signing block
        byte[] finalEocd = sections.eocd.clone();
        putU32Le(finalEocd, 16, contents.length + sigBlockBytes.length);

        out.write(contents);
        out.write(sigBlockBytes);
        out.write(cd);
        out.write(finalEocd);
    }

    private static byte[] computeContentDigestSha256(byte[]... sections) throws Exception {
        MessageDigest sha = MessageDigest.getInstance("SHA-256");
        ByteArrayOutputStream chunkDigests = new ByteArrayOutputStream();
        int totalChunks = 0;

        for (byte[] sec : sections) {
            int off = 0;
            while (off < sec.length) {
                int len = Math.min(CHUNK_SIZE, sec.length - off);
                sha.reset();
                sha.update((byte) 0xa5);
                sha.update(u32Le(len));
                sha.update(sec, off, len);
                chunkDigests.write(sha.digest());
                off += len;
                totalChunks++;
            }
        }
        sha.reset();
        sha.update((byte) 0x5a);
        sha.update(u32Le(totalChunks));
        sha.update(chunkDigests.toByteArray());
        return sha.digest();
    }

    // ---- Pure-Java DER Self-Signed X.509 v3 Certificate Generator ----
    private static byte[] createSelfSignedCertDer(KeyPair kp, String dnCommon) throws Exception {
        // sha256WithRSAEncryption OID: 1.2.840.113549.1.1.11
        byte[] sigAlgId = derSeq(concat(
                derOid(new byte[]{0x2a, (byte) 0x86, 0x48, (byte) 0x86, (byte) 0xf7, 0x0d, 0x01, 0x01, 0x0b}),
                new byte[]{0x05, 0x00}
        ));

        byte[] version = derTag(0xA0, derInt(BigInteger.valueOf(2))); // v3
        byte[] serialBytes = new byte[12];
        new SecureRandom().nextBytes(serialBytes);
        serialBytes[0] &= 0x7F;
        if (serialBytes[0] == 0) serialBytes[0] = 1;
        byte[] serial = derInt(new BigInteger(1, serialBytes));

        byte[] issuer = derSeq(concat(
                derSet(derSeq(concat(derOid(new byte[]{0x55, 0x04, 0x03}), derUtf8("DotLine Studio")))),
                derSet(derSeq(concat(derOid(new byte[]{0x55, 0x04, 0x0a}), derUtf8("DotLine")))),
                derSet(derSeq(concat(derOid(new byte[]{0x55, 0x04, 0x06}), derPrintable("DE"))))
        ));

        long now = System.currentTimeMillis();
        Date notBefore = new Date(now - 86400_000L);
        Date notAfter = new Date(now + 25L * 365L * 86400_000L);
        byte[] validity = derSeq(concat(derGenTime(notBefore), derGenTime(notAfter)));

        byte[] spki = kp.getPublic().getEncoded();

        byte[] tbs = derSeq(concat(version, serial, sigAlgId, issuer, validity, issuer, spki));

        Signature sig = Signature.getInstance("SHA256withRSA");
        sig.initSign(kp.getPrivate());
        sig.update(tbs);
        byte[] sigVal = sig.sign();
        byte[] sigBitStr = derBitString(sigVal);

        return derSeq(concat(tbs, sigAlgId, sigBitStr));
    }

    private static byte[] derSeq(byte[] content) { return derTag(0x30, content); }
    private static byte[] derSet(byte[] content) { return derTag(0x31, content); }
    private static byte[] derOid(byte[] oidBytes) { return derTag(0x06, oidBytes); }
    private static byte[] derUtf8(String s) { return derTag(0x0C, s.getBytes(StandardCharsets.UTF_8)); }
    private static byte[] derPrintable(String s) { return derTag(0x13, s.getBytes(StandardCharsets.US_ASCII)); }
    private static byte[] derInt(BigInteger v) { return derTag(0x02, v.toByteArray()); }
    private static byte[] derBitString(byte[] bytes) {
        return derTag(0x03, concat(new byte[]{0x00}, bytes));
    }
    private static byte[] derGenTime(Date d) {
        SimpleDateFormat sdf = new SimpleDateFormat("yyyyMMddHHmmss'Z'", Locale.US);
        sdf.setTimeZone(TimeZone.getTimeZone("UTC"));
        return derTag(0x18, sdf.format(d).getBytes(StandardCharsets.US_ASCII));
    }
    private static byte[] derTag(int tag, byte[] content) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(tag);
        int len = content.length;
        if (len < 128) {
            out.write(len);
        } else if (len < 256) {
            out.write(0x81);
            out.write(len);
        } else if (len < 65536) {
            out.write(0x82);
            out.write((len >>> 8) & 0xFF);
            out.write(len & 0xFF);
        } else {
            out.write(0x83);
            out.write((len >>> 16) & 0xFF);
            out.write((len >>> 8) & 0xFF);
            out.write(len & 0xFF);
        }
        out.write(content, 0, content.length);
        return out.toByteArray();
    }

    private static byte[] u32Le(int v) {
        ByteBuffer b = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(v);
        return b.array();
    }
    private static void putU32Le(byte[] arr, int off, int v) {
        arr[off] = (byte) (v & 0xFF);
        arr[off + 1] = (byte) ((v >>> 8) & 0xFF);
        arr[off + 2] = (byte) ((v >>> 16) & 0xFF);
        arr[off + 3] = (byte) ((v >>> 24) & 0xFF);
    }
    private static byte[] lenPrefixed(byte[] data) {
        return concat(u32Le(data.length), data);
    }
    private static byte[] concat(byte[]... parts) {
        int total = 0;
        for (byte[] p : parts) total += p.length;
        byte[] out = new byte[total];
        int pos = 0;
        for (byte[] p : parts) {
            System.arraycopy(p, 0, out, pos, p.length);
            pos += p.length;
        }
        return out;
    }
}
