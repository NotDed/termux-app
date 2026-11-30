package com.termux.app.terminal;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * The file format of a settings export, without Android types so it can be unit tested: a zip of
 * named entries, optionally sealed with a passphrase (PBKDF2 + AES-256-GCM).
 */
final class SettingsBundle {

    static final byte[] MAGIC = "TTBX1".getBytes(StandardCharsets.US_ASCII);
    private static final byte KDF_SHA256 = 1;
    private static final byte KDF_SHA1 = 2;
    private static final int ITERATIONS = 210_000;
    private static final int SALT_BYTES = 16;
    private static final int IV_BYTES = 12;
    /** Largest bundle or entry read, so a bad file can't use up memory. */
    static final int MAX_BYTES = 20 * 1024 * 1024;

    /** Files under home that may be exported and imported. SSH keys match {@link #SSH_KEY_PATH}. */
    static final Set<String> FIXED_PATHS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
        ".termux/termux.properties", ".termux/colors.properties", ".termux/font.ttf",
        ".termux/snippets", ".termux/forwards",
        ".ssh/config", ".ssh/known_hosts",
        "connect-vpn-termux.sh", ".bashrc")));
    private static final Pattern SSH_KEY_PATH = Pattern.compile("^\\.ssh/[A-Za-z0-9_-][A-Za-z0-9._-]{0,63}$");
    private static final Set<String> NEVER = new HashSet<>(Arrays.asList(".ssh/authorized_keys", ".ssh/config", ".ssh/known_hosts"));

    private SettingsBundle() {}

    /** Whether {@code path} (relative to home) is something a bundle may write. */
    static boolean isAllowedPath(String path) {
        if (path == null || path.isEmpty() || path.startsWith("/") || path.contains("..") || path.contains("\\")) return false;
        if (FIXED_PATHS.contains(path)) return true;
        return SSH_KEY_PATH.matcher(path).matches() && !NEVER.contains(path) && !path.contains(".bak") && !path.endsWith(".old");
    }

    /** Whether the file starts like an SSH or PEM private key. */
    static boolean looksLikePrivateKey(byte[] head) {
        if (head == null) return false;
        String text = new String(head, 0, Math.min(head.length, 80), StandardCharsets.US_ASCII);
        return text.startsWith("-----BEGIN ") && text.contains("PRIVATE KEY-----");
    }

    static boolean isEncrypted(byte[] data) {
        if (data == null || data.length < MAGIC.length) return false;
        for (int i = 0; i < MAGIC.length; i++) if (data[i] != MAGIC[i]) return false;
        return true;
    }

    static byte[] zip(Map<String, byte[]> entries) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue());
                zip.closeEntry();
            }
        }
        return bytes.toByteArray();
    }

    static Map<String, byte[]> unzip(byte[] data) throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        long total = 0;
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(data))) {
            ZipEntry entry;
            byte[] buffer = new byte[64 * 1024];
            while ((entry = zip.getNextEntry()) != null) {
                if (entry.isDirectory()) continue;
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                int read;
                while ((read = zip.read(buffer)) > 0) {
                    total += read;
                    if (total > MAX_BYTES) throw new IOException("Too large");
                    out.write(buffer, 0, read);
                }
                entries.put(entry.getName(), out.toByteArray());
            }
        }
        if (entries.isEmpty()) throw new IOException("Not a settings file");
        return entries;
    }

    static byte[] encrypt(byte[] plain, char[] passphrase) throws GeneralSecurityException {
        SecureRandom random = new SecureRandom();
        byte[] salt = new byte[SALT_BYTES];
        byte[] iv = new byte[IV_BYTES];
        random.nextBytes(salt);
        random.nextBytes(iv);
        byte kdf = KDF_SHA256;
        SecretKeySpec key;
        try {
            key = deriveKey(passphrase, salt, kdf);
        } catch (GeneralSecurityException e) {
            kdf = KDF_SHA1;
            key = deriveKey(passphrase, salt, kdf);
        }
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, iv));
        cipher.updateAAD(MAGIC);
        byte[] sealed = cipher.doFinal(plain);
        byte[] out = new byte[MAGIC.length + 1 + SALT_BYTES + IV_BYTES + sealed.length];
        int at = 0;
        System.arraycopy(MAGIC, 0, out, at, MAGIC.length);
        at += MAGIC.length;
        out[at++] = kdf;
        System.arraycopy(salt, 0, out, at, SALT_BYTES);
        at += SALT_BYTES;
        System.arraycopy(iv, 0, out, at, IV_BYTES);
        at += IV_BYTES;
        System.arraycopy(sealed, 0, out, at, sealed.length);
        return out;
    }

    /** Throws for a wrong passphrase or a damaged file. */
    static byte[] decrypt(byte[] data, char[] passphrase) throws GeneralSecurityException {
        int header = MAGIC.length + 1 + SALT_BYTES + IV_BYTES;
        if (!isEncrypted(data) || data.length < header + 16) throw new GeneralSecurityException("Not an encrypted settings file");
        byte kdf = data[MAGIC.length];
        byte[] salt = Arrays.copyOfRange(data, MAGIC.length + 1, MAGIC.length + 1 + SALT_BYTES);
        byte[] iv = Arrays.copyOfRange(data, MAGIC.length + 1 + SALT_BYTES, header);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, deriveKey(passphrase, salt, kdf), new GCMParameterSpec(128, iv));
        cipher.updateAAD(MAGIC);
        return cipher.doFinal(data, header, data.length - header);
    }

    private static SecretKeySpec deriveKey(char[] passphrase, byte[] salt, byte kdf) throws GeneralSecurityException {
        String algorithm;
        if (kdf == KDF_SHA256) algorithm = "PBKDF2WithHmacSHA256";
        else if (kdf == KDF_SHA1) algorithm = "PBKDF2WithHmacSHA1";
        else throw new GeneralSecurityException("Unknown key format");
        PBEKeySpec spec = new PBEKeySpec(passphrase, salt, ITERATIONS, 256);
        try {
            return new SecretKeySpec(SecretKeyFactory.getInstance(algorithm).generateSecret(spec).getEncoded(), "AES");
        } finally {
            spec.clearPassword();
        }
    }

}
