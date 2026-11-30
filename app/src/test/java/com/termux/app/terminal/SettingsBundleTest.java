package com.termux.app.terminal;

import org.junit.Assert;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

public class SettingsBundleTest {

    @Test
    public void roundTrip() throws Exception {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("manifest.json", "{}".getBytes(StandardCharsets.UTF_8));
        entries.put("files/.ssh/config", "Host a\n".getBytes(StandardCharsets.UTF_8));
        byte[] zip = SettingsBundle.zip(entries);
        byte[] sealed = SettingsBundle.encrypt(zip, "correct horse".toCharArray());
        Assert.assertTrue(SettingsBundle.isEncrypted(sealed));
        Assert.assertFalse(SettingsBundle.isEncrypted(zip));
        Map<String, byte[]> back = SettingsBundle.unzip(SettingsBundle.decrypt(sealed, "correct horse".toCharArray()));
        Assert.assertEquals("Host a\n", new String(back.get("files/.ssh/config"), StandardCharsets.UTF_8));
    }

    @Test(expected = java.security.GeneralSecurityException.class)
    public void wrongPassphrase() throws Exception {
        byte[] sealed = SettingsBundle.encrypt(new byte[]{1, 2, 3}, "right one".toCharArray());
        SettingsBundle.decrypt(sealed, "wrong one".toCharArray());
    }

    @Test
    public void allowedPaths() {
        Assert.assertTrue(SettingsBundle.isAllowedPath(".ssh/config"));
        Assert.assertTrue(SettingsBundle.isAllowedPath(".ssh/id_ed25519"));
        Assert.assertTrue(SettingsBundle.isAllowedPath(".ssh/id_ed25519.pub"));
        Assert.assertTrue(SettingsBundle.isAllowedPath(".termux/termux.properties"));
        Assert.assertFalse(SettingsBundle.isAllowedPath("../x"));
        Assert.assertFalse(SettingsBundle.isAllowedPath(".ssh/../.bashrc"));
        Assert.assertFalse(SettingsBundle.isAllowedPath("/etc/x"));
        Assert.assertFalse(SettingsBundle.isAllowedPath(".ssh/authorized_keys"));
        Assert.assertFalse(SettingsBundle.isAllowedPath(".ssh/sub/key"));
        Assert.assertFalse(SettingsBundle.isAllowedPath(".profile"));
    }

    @Test
    public void privateKeys() {
        Assert.assertTrue(SettingsBundle.looksLikePrivateKey("-----BEGIN OPENSSH PRIVATE KEY-----\nabc".getBytes(StandardCharsets.US_ASCII)));
        Assert.assertTrue(SettingsBundle.looksLikePrivateKey("-----BEGIN RSA PRIVATE KEY-----".getBytes(StandardCharsets.US_ASCII)));
        Assert.assertFalse(SettingsBundle.looksLikePrivateKey("ssh-ed25519 AAAA".getBytes(StandardCharsets.US_ASCII)));
    }

}
