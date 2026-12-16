package com.termux.app.terminal;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.widget.EditText;

import androidx.annotation.Nullable;
import androidx.core.content.FileProvider;

import com.termux.BuildConfig;
import com.termux.R;
import com.termux.app.TermuxActivity;
import com.termux.shared.termux.TermuxConstants;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Share settings between devices: pick what to export into one file (sealed with a passphrase when
 * it holds SSH keys), send or save it, and on the other device pick what to apply from it.
 */
public final class SettingsTransfer {

    public static final int REQUEST_EXPORT_SETTINGS = 0x1B01;
    public static final int REQUEST_IMPORT_SETTINGS = 0x1B02;

    private static final String HOME = TermuxConstants.TERMUX_HOME_DIR_PATH;
    private static final String EXTENSION = ".ttbx";
    private static final String[] PREFS = {"tabbar_features", "tab_emojis", "claude_api_models"};

    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    /** A bundle waiting for Save as… to pick its place. */
    @Nullable private static byte[] sPendingExport;

    private SettingsTransfer() {}

    /** One thing that can be shared: some prefs, or some files under home. */
    static final class Item {
        final String id;
        final String label;
        @Nullable final String prefs;
        final List<String> paths;
        /** SSH keys: off by default, and the bundle must then be encrypted. */
        final boolean secret;
        final boolean defaultOn;
        String subtitle;

        Item(String id, String label, @Nullable String prefs, List<String> paths, boolean secret, boolean defaultOn) {
            this.id = id;
            this.label = label;
            this.prefs = prefs;
            this.paths = paths;
            this.secret = secret;
            this.defaultOn = defaultOn;
        }

        JSONObject toJson() throws Exception {
            JSONObject object = new JSONObject().put("id", id).put("label", label).put("secret", secret).put("on", defaultOn);
            if (prefs != null) object.put("prefs", prefs);
            object.put("paths", new JSONArray(paths));
            return object;
        }

        static Item fromJson(JSONObject object) {
            List<String> paths = new ArrayList<>();
            JSONArray array = object.optJSONArray("paths");
            if (array != null) for (int i = 0; i < array.length(); i++) paths.add(array.optString(i));
            String prefs = object.optString("prefs", null);
            return new Item(object.optString("id"), object.optString("label"), prefs, paths,
                object.optBoolean("secret"), object.optBoolean("on", true));
        }
    }

    // ---- What this device has ----

    private static List<Item> localItems(Context context) {
        List<Item> items = new ArrayList<>();
        addPrefs(context, items, "prefs:tabbar_features", R.string.settings_item_tabbar, "tabbar_features");
        addPrefs(context, items, "prefs:tab_emojis", R.string.settings_item_emojis, "tab_emojis");
        addPrefs(context, items, "prefs:claude_api_models", R.string.settings_item_ai_models, "claude_api_models");
        addFiles(context, items, "termux", R.string.settings_item_termux, false, true, ".termux/termux.properties", ".termux/colors.properties");
        addFiles(context, items, "font", R.string.settings_item_font, false, true, ".termux/font.ttf");
        addFiles(context, items, "snippets", R.string.settings_item_snippets, false, true, ".termux/snippets");
        addFiles(context, items, "forwards", R.string.settings_item_forwards, false, true, ".termux/forwards");
        addFiles(context, items, "ssh", R.string.settings_item_ssh, false, true, ".ssh/config", ".ssh/known_hosts");
        File[] sshFiles = new File(HOME, ".ssh").listFiles();
        if (sshFiles != null) {
            Arrays.sort(sshFiles);
            for (File file : sshFiles) {
                String path = ".ssh/" + file.getName();
                if (!file.isFile() || !SettingsBundle.isAllowedPath(path) || !SettingsBundle.looksLikePrivateKey(head(file))) continue;
                List<String> paths = new ArrayList<>();
                paths.add(path);
                if (new File(file.getPath() + ".pub").isFile() && SettingsBundle.isAllowedPath(path + ".pub")) paths.add(path + ".pub");
                Item item = new Item("key:" + file.getName(), context.getString(R.string.settings_item_key, file.getName()), null, paths, true, false);
                item.subtitle = context.getString(R.string.settings_key_subtitle);
                items.add(item);
            }
        }
        addFiles(context, items, "vpn", R.string.settings_item_vpn, false, true, "connect-vpn-termux.sh");
        addFiles(context, items, "bashrc", R.string.settings_item_bashrc, false, false, ".bashrc");
        return items;
    }

    private static void addPrefs(Context context, List<Item> items, String id, int label, String name) {
        int count = context.getSharedPreferences(name, Context.MODE_PRIVATE).getAll().size();
        if (count == 0) return;
        Item item = new Item(id, context.getString(label), name, new ArrayList<>(), false, true);
        item.subtitle = context.getResources().getQuantityString(R.plurals.settings_count_settings, count, count);
        items.add(item);
    }

    private static void addFiles(Context context, List<Item> items, String id, int label, boolean secret, boolean on, String... paths) {
        List<String> present = new ArrayList<>();
        long size = 0;
        for (String path : paths) {
            File file = new File(HOME, path);
            if (file.isFile()) {
                present.add(path);
                size += file.length();
            }
        }
        if (present.isEmpty()) return;
        Item item = new Item(id, context.getString(label), null, present, secret, on);
        item.subtitle = describe(context, id, present, size);
        items.add(item);
    }

    private static String describe(Context context, String id, List<String> paths, long size) {
        try {
            if (id.equals("ssh")) {
                int hosts = 0;
                for (String line : Files.readAllLines(new File(HOME, ".ssh/config").toPath(), StandardCharsets.UTF_8))
                    if (line.trim().toLowerCase(Locale.ROOT).startsWith("host ")) hosts++;
                return context.getResources().getQuantityString(R.plurals.settings_count_hosts, hosts, hosts);
            }
            if (id.equals("forwards") || id.equals("snippets")) {
                int lines = 0;
                for (String line : Files.readAllLines(new File(HOME, paths.get(0)).toPath(), StandardCharsets.UTF_8))
                    if (!line.trim().isEmpty() && !line.trim().startsWith("#")) lines++;
                return context.getResources().getQuantityString(R.plurals.settings_count_entries, lines, lines);
            }
        } catch (Exception ignored) {}
        return android.text.format.Formatter.formatShortFileSize(context, size);
    }

    private static byte[] head(File file) {
        try (InputStream in = new java.io.FileInputStream(file)) {
            byte[] buffer = new byte[80];
            int read = in.read(buffer);
            return read <= 0 ? new byte[0] : Arrays.copyOf(buffer, read);
        } catch (Exception e) {
            return null;
        }
    }

    // ---- Export ----

    /** The export panel: a checkbox for everything that can be shared. */
    public static void showExport(TermuxActivity activity) {
        showExport(activity, null, false);
    }

    /** @param ticked Ids of the items to tick, or {@code null} for the usual ones. */
    private static void showExport(TermuxActivity activity, @Nullable Set<String> ticked, boolean encrypted) {
        List<Item> items = localItems(activity);
        TabBarPopup panel = new TabBarPopup(activity, activity.getString(R.string.title_settings_export));
        if (items.isEmpty()) {
            panel.addMessage(TabBarPopup.Kind.INFO, activity.getString(R.string.msg_settings_nothing), null, null);
            panel.addButtons(new TabBarPopup.Button(activity.getString(R.string.action_ok), TabBarPopup.Button.PRIMARY, panel::dismiss));
            panel.showModal(true, null);
            return;
        }
        Set<Item> chosen = new HashSet<>();
        boolean[] encrypt = {encrypted};
        TabBarPopup.Row[] encryptRow = new TabBarPopup.Row[1];
        Runnable updateEncrypt = () -> {
            boolean secrets = false;
            for (Item item : chosen) secrets |= item.secret;
            if (secrets) {
                encrypt[0] = true;
                encryptRow[0].setChecked(true);
            }
            encryptRow[0].setEnabled(!secrets);
        };

        panel.addHeader(activity.getString(R.string.settings_header_choose));
        boolean keysHeader = false;
        for (Item item : items) {
            if (item.secret && !keysHeader) {
                panel.addHeader(activity.getString(R.string.settings_header_keys));
                keysHeader = true;
            }
            boolean on = ticked == null ? item.defaultOn : ticked.contains(item.id);
            if (on) chosen.add(item);
            panel.addCheckRow(item.label, item.subtitle, on, checked -> {
                if (checked) chosen.add(item);
                else chosen.remove(item);
                updateEncrypt.run();
            });
        }
        panel.addHeader(activity.getString(R.string.settings_header_protect));
        encryptRow[0] = panel.addSwitchRow(activity.getString(R.string.settings_encrypt), activity.getString(R.string.settings_encrypt_desc),
            false, encrypted, checked -> encrypt[0] = checked);
        updateEncrypt.run();
        Runnable reopen = () -> {
            Set<String> ids = new HashSet<>();
            for (Item item : chosen) ids.add(item.id);
            showExport(activity, ids, encrypt[0]);
        };
        panel.addFooter(activity.getString(R.string.msg_settings_never));
        panel.addButtons(
            new TabBarPopup.Button(activity.getString(R.string.action_settings_save), TabBarPopup.Button.TEXT, () -> {
                if (chosen.isEmpty()) return;
                panel.navigate(reopen, () -> askPassphraseThen(activity, encrypt[0], passphrase -> build(activity, items, chosen, passphrase, false)));
            }),
            new TabBarPopup.Button(activity.getString(R.string.action_settings_share), TabBarPopup.Button.PRIMARY, () -> {
                if (chosen.isEmpty()) return;
                panel.navigate(reopen, () -> askPassphraseThen(activity, encrypt[0], passphrase -> build(activity, items, chosen, passphrase, true)));
            }));
        panel.showModal(true, null);
    }

    private interface OnPassphrase {
        void run(@Nullable char[] passphrase);
    }

    /** Ask for a new passphrase twice when {@code encrypt}, then continue. */
    private static void askPassphraseThen(TermuxActivity activity, boolean encrypt, OnPassphrase then) {
        if (!encrypt) {
            then.run(null);
            return;
        }
        TabBarPopup panel = new TabBarPopup(activity, activity.getString(R.string.title_settings_passphrase));
        panel.addMessage(TabBarPopup.Kind.INFO, activity.getString(R.string.msg_settings_passphrase_new), null, null);
        EditText first = panel.addInput(activity.getString(R.string.hint_settings_passphrase), null, true, null);
        EditText second = panel.addInput(activity.getString(R.string.hint_settings_passphrase_again), null, true, null);
        panel.addButtons(
            new TabBarPopup.Button(activity.getString(R.string.action_cancel), TabBarPopup.Button.TEXT, panel::cancel),
            new TabBarPopup.Button(activity.getString(R.string.action_continue), TabBarPopup.Button.PRIMARY, () -> {
                String a = first.getText().toString();
                String b = second.getText().toString();
                if (a.length() < 8) {
                    first.setError(activity.getString(R.string.msg_settings_passphrase_short));
                    return;
                }
                if (!a.equals(b)) {
                    second.setError(activity.getString(R.string.msg_settings_passphrase_mismatch));
                    return;
                }
                panel.dismiss();
                then.run(a.toCharArray());
            }));
        panel.showModal(true, first);
    }

    private static void build(TermuxActivity activity, List<Item> all, Set<Item> chosen, @Nullable char[] passphrase, boolean share) {
        TabBarPopup progress = progress(activity, R.string.msg_settings_building);
        EXECUTOR.execute(() -> {
            byte[] bundle = null;
            String error = null;
            try {
                Map<String, byte[]> entries = new LinkedHashMap<>();
                JSONArray manifestItems = new JSONArray();
                for (Item item : all) {
                    if (!chosen.contains(item)) continue;
                    manifestItems.put(item.toJson());
                    if (item.prefs != null)
                        entries.put("prefs/" + item.prefs + ".json", prefsToJson(activity, item.prefs).toString().getBytes(StandardCharsets.UTF_8));
                    for (String path : item.paths) {
                        File file = new File(HOME, path);
                        if (file.isFile() && file.length() <= SettingsBundle.MAX_BYTES)
                            entries.put("files/" + path, Files.readAllBytes(file.toPath()));
                    }
                }
                JSONObject manifest = new JSONObject()
                    .put("format", 1)
                    .put("app", BuildConfig.VERSION_NAME)
                    .put("device", Build.MODEL)
                    .put("created", System.currentTimeMillis())
                    .put("items", manifestItems);
                Map<String, byte[]> ordered = new LinkedHashMap<>();
                ordered.put("manifest.json", manifest.toString().getBytes(StandardCharsets.UTF_8));
                ordered.putAll(entries);
                bundle = SettingsBundle.zip(ordered);
                if (passphrase != null) bundle = SettingsBundle.encrypt(bundle, passphrase);
            } catch (Exception e) {
                error = String.valueOf(e.getMessage());
            } finally {
                if (passphrase != null) Arrays.fill(passphrase, '\0');
            }
            byte[] done = bundle;
            String failure = error;
            MAIN.post(() -> {
                progress.dismiss();
                if (done == null) {
                    message(activity, TabBarPopup.Kind.ERROR, activity.getString(R.string.msg_settings_export_failed, failure));
                } else if (share) {
                    share(activity, done);
                } else {
                    sPendingExport = done;
                    Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE)
                        .setType("application/octet-stream")
                        .putExtra(Intent.EXTRA_TITLE, fileName());
                    try {
                        activity.startActivityForResult(intent, REQUEST_EXPORT_SETTINGS);
                    } catch (Exception e) {
                        sPendingExport = null;
                        message(activity, TabBarPopup.Kind.ERROR, activity.getString(R.string.msg_paste_image_no_app));
                    }
                }
            });
        });
    }

    private static void share(TermuxActivity activity, byte[] bundle) {
        try {
            File dir = new File(activity.getCacheDir(), "settings-export");
            dir.mkdirs();
            File[] old = dir.listFiles();
            if (old != null) for (File file : old) file.delete();
            File file = new File(dir, fileName());
            try (OutputStream out = new FileOutputStream(file)) {
                out.write(bundle);
            }
            Uri uri = FileProvider.getUriForFile(activity, TermuxConstants.TERMUX_PACKAGE_NAME + ".settingsexport", file);
            Intent send = new Intent(Intent.ACTION_SEND)
                .setType("application/octet-stream")
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            activity.startActivity(Intent.createChooser(send, activity.getString(R.string.action_settings_share)));
        } catch (Exception e) {
            message(activity, TabBarPopup.Kind.ERROR, activity.getString(R.string.msg_settings_export_failed, String.valueOf(e.getMessage())));
        }
    }

    private static String fileName() {
        String device = Build.MODEL == null ? "device" : Build.MODEL.replaceAll("[^A-Za-z0-9]+", "-").replaceAll("^-|-$", "");
        if (device.isEmpty()) device = "device";
        return "termux-settings-" + device + "-" + new SimpleDateFormat("yyyyMMdd", Locale.ROOT).format(new Date()) + EXTENSION;
    }

    private static JSONObject prefsToJson(Context context, String name) throws Exception {
        JSONObject object = new JSONObject();
        for (Map.Entry<String, ?> entry : context.getSharedPreferences(name, Context.MODE_PRIVATE).getAll().entrySet()) {
            Object value = entry.getValue();
            JSONObject typed = new JSONObject();
            if (value instanceof Boolean) typed.put("t", "b");
            else if (value instanceof Integer) typed.put("t", "i");
            else if (value instanceof Long) typed.put("t", "l");
            else if (value instanceof Float) typed.put("t", "f");
            else if (value instanceof String) typed.put("t", "s");
            else if (value instanceof Set) {
                typed.put("t", "ss");
                value = new JSONArray((Set<?>) value);
            } else continue;
            typed.put("v", value);
            object.put(entry.getKey(), typed);
        }
        return object;
    }

    // ---- Import ----

    public static void startImport(TermuxActivity activity) {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT)
            .setType("*/*")
            .addCategory(Intent.CATEGORY_OPENABLE);
        try {
            activity.startActivityForResult(Intent.createChooser(intent, activity.getString(R.string.title_settings_import)), REQUEST_IMPORT_SETTINGS);
        } catch (Exception e) {
            message(activity, TabBarPopup.Kind.ERROR, activity.getString(R.string.msg_paste_image_no_app));
        }
    }

    public static boolean onActivityResult(TermuxActivity activity, int requestCode, int resultCode, @Nullable Intent data) {
        if (requestCode == REQUEST_EXPORT_SETTINGS) {
            byte[] bundle = sPendingExport;
            sPendingExport = null;
            if (resultCode != Activity.RESULT_OK || data == null || data.getData() == null || bundle == null) return true;
            Uri uri = data.getData();
            EXECUTOR.execute(() -> {
                String error = null;
                try (OutputStream out = activity.getContentResolver().openOutputStream(uri, "w")) {
                    if (out == null) throw new java.io.IOException("Can't write there");
                    out.write(bundle);
                } catch (Exception e) {
                    error = String.valueOf(e.getMessage());
                }
                String failure = error;
                MAIN.post(() -> {
                    if (failure != null) message(activity, TabBarPopup.Kind.ERROR, activity.getString(R.string.msg_settings_export_failed, failure));
                    else message(activity, TabBarPopup.Kind.INFO, activity.getString(R.string.msg_settings_saved));
                });
            });
            return true;
        }
        if (requestCode == REQUEST_IMPORT_SETTINGS) {
            if (resultCode != Activity.RESULT_OK || data == null || data.getData() == null) return true;
            Uri uri = data.getData();
            EXECUTOR.execute(() -> {
                byte[] bytes = null;
                try (InputStream in = activity.getContentResolver().openInputStream(uri)) {
                    if (in != null) {
                        ByteArrayOutputStream out = new ByteArrayOutputStream();
                        byte[] buffer = new byte[64 * 1024];
                        int read;
                        while ((read = in.read(buffer)) > 0) {
                            if (out.size() + read > SettingsBundle.MAX_BYTES) throw new java.io.IOException("Too large");
                            out.write(buffer, 0, read);
                        }
                        bytes = out.toByteArray();
                    }
                } catch (Exception ignored) {}
                byte[] file = bytes;
                MAIN.post(() -> {
                    if (file == null) message(activity, TabBarPopup.Kind.ERROR, activity.getString(R.string.msg_settings_not_bundle));
                    else if (SettingsBundle.isEncrypted(file)) askUnlock(activity, file, null);
                    else open(activity, file);
                });
            });
            return true;
        }
        return false;
    }

    private static void askUnlock(TermuxActivity activity, byte[] file, @Nullable String error) {
        TabBarPopup panel = new TabBarPopup(activity, activity.getString(R.string.title_settings_passphrase));
        if (error != null) panel.addMessage(TabBarPopup.Kind.ERROR, error, null, null);
        else panel.addMessage(TabBarPopup.Kind.INFO, activity.getString(R.string.msg_settings_passphrase_enter), null, null);
        EditText input = panel.addInput(activity.getString(R.string.hint_settings_passphrase), null, true, null);
        Runnable unlock = () -> {
            char[] passphrase = input.getText().toString().toCharArray();
            panel.dismiss();
            TabBarPopup progress = progress(activity, R.string.msg_settings_unlocking);
            EXECUTOR.execute(() -> {
                byte[] plain = null;
                try {
                    plain = SettingsBundle.decrypt(file, passphrase);
                } catch (Exception ignored) {
                } finally {
                    Arrays.fill(passphrase, '\0');
                }
                byte[] zip = plain;
                MAIN.post(() -> {
                    progress.dismiss();
                    if (zip == null) askUnlock(activity, file, activity.getString(R.string.msg_settings_wrong_passphrase));
                    else open(activity, zip);
                });
            });
        };
        panel.addButtons(
            new TabBarPopup.Button(activity.getString(R.string.action_cancel), TabBarPopup.Button.TEXT, panel::cancel),
            new TabBarPopup.Button(activity.getString(R.string.action_continue), TabBarPopup.Button.PRIMARY, unlock));
        panel.showModal(true, input);
    }

    /** The import checklist: what the file holds, and whether each one replaces something here. */
    private static void open(TermuxActivity activity, byte[] zip) {
        Map<String, byte[]> entries;
        List<Item> items = new ArrayList<>();
        JSONObject manifest;
        try {
            entries = SettingsBundle.unzip(zip);
            byte[] manifestBytes = entries.get("manifest.json");
            if (manifestBytes == null) throw new java.io.IOException();
            manifest = new JSONObject(new String(manifestBytes, StandardCharsets.UTF_8));
            JSONArray array = manifest.getJSONArray("items");
            for (int i = 0; i < array.length(); i++) {
                Item item = Item.fromJson(array.getJSONObject(i));
                if (item.prefs != null && !Arrays.asList(PREFS).contains(item.prefs)) continue;
                List<String> safe = new ArrayList<>();
                for (String path : item.paths)
                    if (SettingsBundle.isAllowedPath(path) && entries.containsKey("files/" + path)) safe.add(path);
                item.paths.clear();
                item.paths.addAll(safe);
                if (item.prefs == null && item.paths.isEmpty()) continue;
                if (item.prefs != null && !entries.containsKey("prefs/" + item.prefs + ".json")) continue;
                items.add(item);
            }
        } catch (Exception e) {
            message(activity, TabBarPopup.Kind.ERROR, activity.getString(R.string.msg_settings_not_bundle));
            return;
        }
        if (items.isEmpty()) {
            message(activity, TabBarPopup.Kind.INFO, activity.getString(R.string.msg_settings_nothing));
            return;
        }

        TabBarPopup panel = new TabBarPopup(activity, activity.getString(R.string.title_settings_import));
        String device = manifest.optString("device", "");
        panel.addHeader(activity.getString(R.string.settings_header_from, device.isEmpty() ? "?" : device,
            new SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(new Date(manifest.optLong("created")))));
        Set<Item> chosen = new HashSet<>();
        for (Item item : items) {
            boolean on = !item.secret && !item.id.equals("bashrc");
            if (on) chosen.add(item);
            boolean replaces = item.prefs != null
                ? activity.getSharedPreferences(item.prefs, Context.MODE_PRIVATE).getAll().size() > 0
                : anyExists(item.paths);
            panel.addCheckRow(item.label, activity.getString(replaces ? R.string.settings_replaces : R.string.settings_new), on, checked -> {
                if (checked) chosen.add(item);
                else chosen.remove(item);
            });
        }
        panel.addFooter(activity.getString(R.string.msg_settings_backups));
        panel.addButtons(
            new TabBarPopup.Button(activity.getString(R.string.action_cancel), TabBarPopup.Button.TEXT, panel::cancel),
            new TabBarPopup.Button(activity.getString(R.string.action_settings_apply), TabBarPopup.Button.PRIMARY, () -> {
                if (chosen.isEmpty()) return;
                panel.dismiss();
                apply(activity, entries, items, chosen);
            }));
        panel.showModal(true, null);
    }

    private static boolean anyExists(List<String> paths) {
        for (String path : paths) if (new File(HOME, path).exists()) return true;
        return false;
    }

    private static void apply(TermuxActivity activity, Map<String, byte[]> entries, List<Item> items, Set<Item> chosen) {
        EXECUTOR.execute(() -> {
            int applied = 0;
            List<String> failed = new ArrayList<>();
            String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(new Date());
            for (Item item : items) {
                if (!chosen.contains(item)) continue;
                try {
                    if (item.prefs != null) {
                        mergePrefs(activity, item.prefs, new JSONObject(new String(entries.get("prefs/" + item.prefs + ".json"), StandardCharsets.UTF_8)));
                    }
                    for (String path : item.paths) writeFile(path, entries.get("files/" + path), stamp);
                    applied++;
                } catch (Exception e) {
                    failed.add(item.label);
                }
            }
            int count = applied;
            MAIN.post(() -> {
                activity.reloadStyling();
                if (activity.getTabBarController() != null) activity.getTabBarController().applyFeatures();
                if (failed.isEmpty())
                    message(activity, TabBarPopup.Kind.INFO, activity.getResources().getQuantityString(R.plurals.msg_settings_applied, count, count));
                else
                    message(activity, TabBarPopup.Kind.WARN, activity.getString(R.string.msg_settings_some_failed, android.text.TextUtils.join(", ", failed)));
            });
        });
    }

    private static void mergePrefs(Context context, String name, JSONObject values) throws Exception {
        SharedPreferences.Editor editor = context.getSharedPreferences(name, Context.MODE_PRIVATE).edit();
        java.util.Iterator<String> keys = values.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            JSONObject typed = values.optJSONObject(key);
            if (typed == null) continue;
            switch (typed.optString("t")) {
                case "b": editor.putBoolean(key, typed.getBoolean("v")); break;
                case "i": editor.putInt(key, typed.getInt("v")); break;
                case "l": editor.putLong(key, typed.getLong("v")); break;
                case "f": editor.putFloat(key, (float) typed.getDouble("v")); break;
                case "s": editor.putString(key, typed.getString("v")); break;
                case "ss": {
                    Set<String> set = new HashSet<>();
                    JSONArray array = typed.getJSONArray("v");
                    for (int i = 0; i < array.length(); i++) set.add(array.getString(i));
                    editor.putStringSet(key, set);
                    break;
                }
                default: break;
            }
        }
        if (!editor.commit()) throw new java.io.IOException("Could not save " + name);
    }

    /** Write one file, backing up the one it replaces, with owner-only permissions. */
    private static void writeFile(String path, byte[] content, String stamp) throws Exception {
        if (!SettingsBundle.isAllowedPath(path) || content == null) throw new java.io.IOException("Not allowed: " + path);
        File file = new File(HOME, path);
        File parent = file.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) throw new java.io.IOException("Can't create " + parent);
        if (path.startsWith(".ssh/")) android.system.Os.chmod(parent.getPath(), 0700);
        if (file.isFile()) {
            if (Arrays.equals(Files.readAllBytes(file.toPath()), content)) return;
            Files.copy(file.toPath(), new File(file.getPath() + ".bak-" + stamp).toPath());
        }
        File temp = new File(file.getPath() + ".tmp");
        try (OutputStream out = new FileOutputStream(temp)) {
            out.write(content);
        }
        android.system.Os.chmod(temp.getPath(), path.endsWith(".sh") ? 0700 : 0600);
        if (!temp.renameTo(file)) {
            temp.delete();
            throw new java.io.IOException("Can't write " + path);
        }
    }

    // ---- Helpers ----

    private static TabBarPopup progress(TermuxActivity activity, int text) {
        TabBarPopup panel = new TabBarPopup(activity, null);
        panel.addMessage(TabBarPopup.Kind.INFO, activity.getString(text), null, null);
        panel.showModal(false, null);
        return panel;
    }

    private static void message(TermuxActivity activity, TabBarPopup.Kind kind, String text) {
        TabBarPopup panel = new TabBarPopup(activity, activity.getString(R.string.title_settings_transfer));
        panel.addMessage(kind, text, null, null);
        panel.addButtons(new TabBarPopup.Button(activity.getString(R.string.action_ok), TabBarPopup.Button.PRIMARY, panel::dismiss));
        panel.showModal(true, null);
    }

}
