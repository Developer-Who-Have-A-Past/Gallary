package com.ashish.gallery;

import java.io.*;
import java.security.GeneralSecurityException;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** AES-GCM in 64 KB chunks, so big videos never sit in memory. Use a fresh key for every stream. */
final class ChunkCrypto {
    private static final int CHUNK = 64 * 1024;

    private static Cipher cipher(int mode, SecretKey key, long index, boolean last) throws GeneralSecurityException {
        byte[] iv = new byte[12];
        for (int i = 0; i < 8; i++) iv[11 - i] = (byte) (index >>> (8 * i));
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(mode, key, new GCMParameterSpec(128, iv));
        c.updateAAD(new byte[]{(byte) (last ? 1 : 0)}); // detects a cut-off file
        return c;
    }

    private static int fill(InputStream in, byte[] buf) throws IOException {
        int n = 0;
        while (n < buf.length) {
            int r = in.read(buf, n, buf.length - n);
            if (r < 0) break;
            n += r;
        }
        return n;
    }

    static void encrypt(InputStream in, OutputStream out, SecretKey key) throws IOException, GeneralSecurityException {
        DataOutputStream d = new DataOutputStream(out);
        byte[] cur = new byte[CHUNK], next = new byte[CHUNK];
        int n = fill(in, cur);
        for (long i = 0; ; i++) {
            int m = n == CHUNK ? fill(in, next) : 0;
            boolean last = m == 0;
            byte[] enc = cipher(Cipher.ENCRYPT_MODE, key, i, last).doFinal(cur, 0, n);
            d.writeBoolean(last);
            d.writeInt(enc.length);
            d.write(enc);
            if (last) break;
            byte[] t = cur; cur = next; next = t;
            n = m;
        }
        d.flush();
    }

    static void decrypt(InputStream in, OutputStream out, SecretKey key) throws IOException, GeneralSecurityException {
        DataInputStream d = new DataInputStream(in);
        for (long i = 0; ; i++) {
            boolean last = d.readBoolean();
            int len = d.readInt();
            if (len < 16 || len > CHUNK + 16) throw new IOException("Damaged file");
            byte[] enc = new byte[len];
            d.readFully(enc);
            out.write(cipher(Cipher.DECRYPT_MODE, key, i, last).doFinal(enc));
            if (last) break;
        }
        out.flush();
    }
}
