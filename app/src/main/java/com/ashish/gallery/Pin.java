package com.ashish.gallery;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/** Salted PBKDF2 hash; the PIN itself is never stored. */
final class Pin {
    static byte[] salt() {
        byte[] s = new byte[16];
        new SecureRandom().nextBytes(s);
        return s;
    }

    static byte[] hash(String pin, byte[] salt) throws GeneralSecurityException {
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(new PBEKeySpec(pin.toCharArray(), salt, 120_000, 256)).getEncoded();
    }

    static boolean matches(String pin, byte[] salt, byte[] expected) throws GeneralSecurityException {
        return MessageDigest.isEqual(hash(pin, salt), expected);
    }
}
