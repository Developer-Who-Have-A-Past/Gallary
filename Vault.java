package com.ashish.gallery;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.provider.MediaStore;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Size;
import java.io.*;
import java.security.*;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Private album. Each entry has three files in app-private storage:
 * .key (file keys wrapped by an Android Keystore key), .enc (media), .inf (name, folder, thumbnail).
 */
final class Vault {
    static final class Entry {
        String id, name, mime, path;
        byte[] thumb;
        Bitmap bitmap() { return thumb.length == 0 ? null : BitmapFactory.decodeByteArray(thumb, 0, thumb.length); }
    }

    private static File dir(Context c) {
        File d = new File(c.getFilesDir(), "vault");
        d.mkdirs();
        return d;
    }

    private static SecretKey master() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias("vault")) return (SecretKey) ks.getKey("vault", null);
        KeyGenerator g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        g.init(new KeyGenParameterSpec.Builder("vault", KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build());
        return g.generateKey();
    }

    // 64 random bytes: first half for the media, second half for the info file.
    private static SecretKey[] keys(Context c, String id) throws Exception {
        try (DataInputStream in = new DataInputStream(new FileInputStream(new File(dir(c), id + ".key")))) {
            byte[] iv = new byte[12];
            in.readFully(iv);
            byte[] wrapped = new byte[in.available()];
            in.readFully(wrapped);
            Cipher ci = Cipher.getInstance("AES/GCM/NoPadding");
            ci.init(Cipher.DECRYPT_MODE, master(), new GCMParameterSpec(128, iv));
            byte[] raw = ci.doFinal(wrapped);
            return new SecretKey[]{new SecretKeySpec(raw, 0, 32, "AES"), new SecretKeySpec(raw, 32, 32, "AES")};
        }
    }

    private static void newKeys(Context c, String id) throws Exception {
        byte[] raw = new byte[64];
        new SecureRandom().nextBytes(raw);
        Cipher ci = Cipher.getInstance("AES/GCM/NoPadding");
        ci.init(Cipher.ENCRYPT_MODE, master());
        try (FileOutputStream out = new FileOutputStream(new File(dir(c), id + ".key"))) {
            out.write(ci.getIV());
            out.write(ci.doFinal(raw));
        }
    }

    private static byte[] sha(InputStream in) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (DigestInputStream d = new DigestInputStream(in, md)) {
            byte[] b = new byte[65536];
            while (d.read(b) >= 0) { }
        }
        return md.digest();
    }

    /** The unredacted file, so hiding a photo does not strip its location data. */
    private static InputStream original(Context c, Media m) throws IOException {
        Uri u = m.uri();
        if (c.checkSelfPermission(android.Manifest.permission.ACCESS_MEDIA_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED)
            u = MediaStore.setRequireOriginal(u);
        return c.getContentResolver().openInputStream(u);
    }

    /** Encrypts a copy and verifies it. The caller deletes the original only after this succeeds. */
    static String add(Context c, Media m) throws Exception {
        String id = UUID.randomUUID().toString();
        try {
            newKeys(c, id);
            SecretKey[] k = keys(c, id);
            File enc = new File(dir(c), id + ".enc");
            try (InputStream in = original(c, m);
                 FileOutputStream out = new FileOutputStream(enc)) {
                ChunkCrypto.encrypt(in, out, k[0]);
                out.getFD().sync();
            }
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            try (FileInputStream in = new FileInputStream(enc);
                 DigestOutputStream out = new DigestOutputStream(new OutputStream() {
                     @Override public void write(int b) { }
                     @Override public void write(byte[] b, int o, int l) { }
                 }, md)) {
                ChunkCrypto.decrypt(new BufferedInputStream(in), out, k[0]);
            }
            if (!MessageDigest.isEqual(md.digest(), sha(original(c, m))))
                throw new IOException("Verification failed");

            ByteArrayOutputStream thumb = new ByteArrayOutputStream();
            try {
                c.getContentResolver().loadThumbnail(m.uri(), new Size(384, 384), null)
                        .compress(Bitmap.CompressFormat.JPEG, 85, thumb);
            } catch (IOException ignored) { }
            ByteArrayOutputStream info = new ByteArrayOutputStream();
            DataOutputStream d = new DataOutputStream(info);
            d.writeUTF(m.name);
            d.writeUTF(m.mime);
            d.writeUTF(m.path);
            d.writeInt(thumb.size());
            thumb.writeTo(d);
            try (FileOutputStream out = new FileOutputStream(new File(dir(c), id + ".inf"))) {
                ChunkCrypto.encrypt(new ByteArrayInputStream(info.toByteArray()), out, k[1]);
                out.getFD().sync();
            }
            return id;
        } catch (Exception e) {
            remove(c, id);
            throw e;
        }
    }

    static List<Entry> list(Context c) {
        List<Entry> out = new ArrayList<>();
        File[] files = dir(c).listFiles((d, n) -> n.endsWith(".inf"));
        if (files == null) return out;
        Arrays.sort(files, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        for (File f : files) {
            try (FileInputStream in = new FileInputStream(f)) {
                Entry e = new Entry();
                e.id = f.getName().replace(".inf", "");
                ByteArrayOutputStream plain = new ByteArrayOutputStream();
                ChunkCrypto.decrypt(in, plain, keys(c, e.id)[1]);
                DataInputStream d = new DataInputStream(new ByteArrayInputStream(plain.toByteArray()));
                e.name = d.readUTF();
                e.mime = d.readUTF();
                e.path = d.readUTF();
                e.thumb = new byte[d.readInt()];
                d.readFully(e.thumb);
                out.add(e);
            } catch (Exception ignored) { }
        }
        return out;
    }

    static void decrypt(Context c, String id, OutputStream out) throws Exception {
        try (InputStream in = new BufferedInputStream(new FileInputStream(new File(dir(c), id + ".enc")))) {
            ChunkCrypto.decrypt(in, out, keys(c, id)[0]);
        }
    }

    /** Puts the file back into the public gallery, then removes the private copy. */
    static void restore(Context c, Entry e) throws Exception {
        boolean video = e.mime.startsWith("video");
        boolean standard = e.path.startsWith("DCIM/") || e.path.startsWith("Pictures/") || (video && e.path.startsWith("Movies/"));
        ContentValues v = new ContentValues();
        v.put(MediaStore.MediaColumns.DISPLAY_NAME, e.name);
        v.put(MediaStore.MediaColumns.MIME_TYPE, e.mime);
        v.put(MediaStore.MediaColumns.RELATIVE_PATH, standard ? e.path : "Pictures/Restored/");
        v.put(MediaStore.MediaColumns.IS_PENDING, 1);
        ContentResolver r = c.getContentResolver();
        Uri u = r.insert(video ? MediaStore.Video.Media.EXTERNAL_CONTENT_URI : MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
        try {
            try (OutputStream out = r.openOutputStream(u)) { decrypt(c, e.id, out); }
            v.clear();
            v.put(MediaStore.MediaColumns.IS_PENDING, 0);
            r.update(u, v, null, null);
        } catch (Exception ex) {
            r.delete(u, null, null);
            throw ex;
        }
        remove(c, e.id);
    }

    static void remove(Context c, String id) {
        for (String ext : new String[]{".enc", ".inf", ".key"}) new File(dir(c), id + ext).delete();
    }

    /** Deletes decrypted temporary video files. */
    static void wipeTemp(Context c) {
        File[] files = c.getCacheDir().listFiles((d, n) -> n.startsWith("private-"));
        if (files != null) for (File f : files) f.delete();
    }
}
