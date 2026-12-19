package com.loingr.studio.engine;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.SecureRandom;
import java.security.Signature;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Builds a self-signed X.509 v3 certificate (DER) without BouncyCastle, for APK signing. */
public final class CertificateBuilder {
    private CertificateBuilder() {}

    private static final byte[] ALG_SHA256_RSA = {
            0x30, 0x0D, 0x06, 0x09, 0x2A, (byte) 0x86, 0x48, (byte) 0x86, (byte) 0xF7, 0x0D, 0x01, 0x01, 0x0B, 0x05, 0x00};
    private static final byte[] OID_CN = {0x06, 0x03, 0x55, 0x04, 0x03};
    private static final byte[] OID_O = {0x06, 0x03, 0x55, 0x04, 0x0A};

    public static byte[] selfSigned(KeyPair kp, String cn, String org, long notBeforeMs, long notAfterMs)
            throws GeneralSecurityException {
        byte[] serialBytes = new byte[16];
        new SecureRandom().nextBytes(serialBytes);
        serialBytes[0] &= 0x7F;
        serialBytes[0] |= 0x01;                                   // positive, never zero
        byte[] name = seq(rdn(OID_CN, cn), rdn(OID_O, org));
        byte[] validity = seq(time(notBeforeMs), time(notAfterMs));
        byte[] tbs = seq(
                tlv(0xA0, tlv(0x02, new byte[]{0x02})),             // version v3
                tlv(0x02, new BigInteger(1, serialBytes).toByteArray()),
                ALG_SHA256_RSA, name, validity, name,
                kp.getPublic().getEncoded());                      // SubjectPublicKeyInfo (already DER)
        Signature s = Signature.getInstance("SHA256withRSA");
        s.initSign(kp.getPrivate());
        s.update(tbs);
        byte[] sig = s.sign();
        byte[] bits = new byte[sig.length + 1];
        System.arraycopy(sig, 0, bits, 1, sig.length);
        return seq(tbs, ALG_SHA256_RSA, tlv(0x03, bits));
    }

    private static byte[] rdn(byte[] oid, String value) {
        byte[] v = tlv(0x0C, value.getBytes(StandardCharsets.UTF_8));
        return tlv(0x31, seq(oid, v));
    }

    private static byte[] time(long ms) {
        ZonedDateTime z = ZonedDateTime.ofInstant(Instant.ofEpochMilli(ms), ZoneOffset.UTC);
        if (z.getYear() < 2050) {
            return tlv(0x17, z.format(DateTimeFormatter.ofPattern("yyMMddHHmmss'Z'", Locale.ROOT)).getBytes(StandardCharsets.US_ASCII));
        }
        return tlv(0x18, z.format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss'Z'", Locale.ROOT)).getBytes(StandardCharsets.US_ASCII));
    }

    private static byte[] seq(byte[]... parts) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        for (byte[] p : parts) o.write(p, 0, p.length);
        return tlv(0x30, o.toByteArray());
    }

    private static byte[] tlv(int tag, byte[] c) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(tag);
        int n = c.length;
        if (n < 128) {
            o.write(n);
        } else if (n < 256) {
            o.write(0x81); o.write(n);
        } else if (n < 65536) {
            o.write(0x82); o.write(n >> 8); o.write(n & 0xFF);
        } else {
            o.write(0x83); o.write(n >> 16); o.write((n >> 8) & 0xFF); o.write(n & 0xFF);
        }
        o.write(c, 0, c.length);
        return o.toByteArray();
    }
}
