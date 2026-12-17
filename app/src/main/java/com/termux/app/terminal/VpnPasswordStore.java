package com.termux.app.terminal;

import android.app.Activity;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.hardware.biometrics.BiometricManager;
import android.hardware.biometrics.BiometricPrompt;
import android.os.Build;
import android.os.CancellationSignal;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyPermanentlyInvalidatedException;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import androidx.annotation.Nullable;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * The user's VPN password, encrypted with an Android Keystore key that only works for a few seconds after
 * a fingerprint or screen-lock check. The password is never logged or shown, and can't leave this device.
 */
final class VpnPasswordStore {

    private static final String KEYSTORE = "AndroidKeyStore";
    private static final String ALIAS = "termux_vpn_password";
    private static final String PREFS_NAME = "vpn_password";
    private static final String KEY_CIPHERTEXT = "password";
    private static final int GCM_TAG_BITS = 128;
    /** How long the key works after the check. */
    private static final int VALID_SECONDS = 10;

    /** What happened when using the saved password. */
    enum Result { OK, CANCELLED, INVALIDATED, FAILED }

    interface OnPassword {
        void done(Result result, @Nullable String password);
    }

    private VpnPasswordStore() {}

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    /** Whether a password can be saved: Android 10+ with a screen lock. */
    static boolean isAvailable(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false;
        KeyguardManager keyguard = (KeyguardManager) context.getSystemService(Context.KEYGUARD_SERVICE);
        return keyguard != null && keyguard.isDeviceSecure();
    }

    static boolean hasPassword(Context context) {
        return prefs(context).contains(KEY_CIPHERTEXT);
    }

    static void clear(Context context) {
        prefs(context).edit().remove(KEY_CIPHERTEXT).apply();
        try {
            KeyStore keyStore = KeyStore.getInstance(KEYSTORE);
            keyStore.load(null);
            if (keyStore.containsAlias(ALIAS)) keyStore.deleteEntry(ALIAS);
        } catch (Exception ignored) {}
    }

    /** Ask for the fingerprint or screen lock, then save {@code password}. Reports OK or why not. */
    static void save(Activity activity, String title, String password, OnPassword onDone) {
        authenticate(activity, title, ok -> {
            if (!ok) {
                onDone.done(Result.CANCELLED, null);
                return;
            }
            try {
                Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey());
                byte[] ciphertext = cipher.doFinal(password.getBytes(StandardCharsets.UTF_8));
                String stored = Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP) + ":" +
                    Base64.encodeToString(ciphertext, Base64.NO_WRAP);
                prefs(activity).edit().putString(KEY_CIPHERTEXT, stored).apply();
                onDone.done(Result.OK, null);
            } catch (KeyPermanentlyInvalidatedException e) {
                clear(activity);
                onDone.done(Result.INVALIDATED, null);
            } catch (Exception e) {
                onDone.done(Result.FAILED, null);
            }
        });
    }

    /** Ask for the fingerprint or screen lock, then give the saved password. Don't keep it around. */
    static void load(Activity activity, String title, OnPassword onDone) {
        String stored = prefs(activity).getString(KEY_CIPHERTEXT, null);
        if (stored == null) {
            onDone.done(Result.FAILED, null);
            return;
        }
        authenticate(activity, title, ok -> {
            if (!ok) {
                onDone.done(Result.CANCELLED, null);
                return;
            }
            try {
                int colon = stored.indexOf(':');
                byte[] iv = Base64.decode(stored.substring(0, colon), Base64.NO_WRAP);
                byte[] ciphertext = Base64.decode(stored.substring(colon + 1), Base64.NO_WRAP);
                Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), new GCMParameterSpec(GCM_TAG_BITS, iv));
                onDone.done(Result.OK, new String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8));
            } catch (KeyPermanentlyInvalidatedException e) {
                clear(activity);
                onDone.done(Result.INVALIDATED, null);
            } catch (Exception e) {
                onDone.done(Result.FAILED, null);
            }
        });
    }

    private interface OnAuth {
        void done(boolean ok);
    }

    @SuppressWarnings("deprecation")
    private static void authenticate(Activity activity, String title, OnAuth onDone) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            onDone.done(false);
            return;
        }
        BiometricPrompt.Builder builder = new BiometricPrompt.Builder(activity).setTitle(title);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
            builder.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG |
                BiometricManager.Authenticators.DEVICE_CREDENTIAL);
        else
            builder.setDeviceCredentialAllowed(true);
        try {
            builder.build().authenticate(new CancellationSignal(), activity.getMainExecutor(),
                new BiometricPrompt.AuthenticationCallback() {
                    @Override
                    public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result) {
                        onDone.done(true);
                    }

                    @Override
                    public void onAuthenticationError(int errorCode, CharSequence errString) {
                        onDone.done(false);
                    }
                });
        } catch (Exception e) {
            onDone.done(false);
        }
    }

    @SuppressWarnings("deprecation")
    private static SecretKey getOrCreateKey() throws Exception {
        KeyStore keyStore = KeyStore.getInstance(KEYSTORE);
        keyStore.load(null);
        if (keyStore.containsAlias(ALIAS)) {
            return ((KeyStore.SecretKeyEntry) keyStore.getEntry(ALIAS, null)).getSecretKey();
        }
        KeyGenParameterSpec.Builder spec = new KeyGenParameterSpec.Builder(ALIAS,
            KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setUserAuthenticationRequired(true);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
            spec.setUserAuthenticationParameters(VALID_SECONDS,
                KeyProperties.AUTH_BIOMETRIC_STRONG | KeyProperties.AUTH_DEVICE_CREDENTIAL);
        else
            spec.setUserAuthenticationValidityDurationSeconds(VALID_SECONDS);
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE);
        generator.init(spec.build());
        return generator.generateKey();
    }

}
