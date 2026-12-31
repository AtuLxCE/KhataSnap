package np.paisaledger;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

final class OpenAiSettings {
    enum Status { UNTESTED, CONNECTED, FAILED }

    private static final String ALIAS = "khatasnap-openai-api-key";
    private final SharedPreferences prefs;

    OpenAiSettings(Context context) {
        prefs = context.getSharedPreferences("openai_connection", Context.MODE_PRIVATE);
    }

    String url() { return prefs.getString("endpoint", ""); }
    String model() { return prefs.getString("model", ""); }
    boolean hasKey() { return prefs.contains("key"); }
    Status status() { return Status.valueOf(prefs.getString("status", Status.UNTESTED.name())); }

    String apiKey() throws GeneralSecurityException, IOException {
        if (!hasKey()) return "";
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, key(false), new GCMParameterSpec(128, decode(prefs.getString("iv", ""))));
        return new String(cipher.doFinal(decode(prefs.getString("key", ""))), StandardCharsets.UTF_8);
    }

    void save(String url, String model, String replacement, Status status) throws GeneralSecurityException, IOException {
        SharedPreferences.Editor edit = prefs.edit().putString("endpoint", url).putString("model", model)
            .putString("status", status.name());
        if (!replacement.isEmpty()) {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key(true));
            edit.putString("iv", encode(cipher.getIV()));
            edit.putString("key", encode(cipher.doFinal(replacement.getBytes(StandardCharsets.UTF_8))));
        }
        if (!edit.commit()) throw new IOException("Could not save the connection.");
    }

    void recordTest(Status status) {
        prefs.edit().putString("status", status.name()).apply();
    }

    void clear() throws IOException {
        if (!prefs.edit().clear().commit()) throw new IOException("Could not clear the connection.");
    }

    private static SecretKey key(boolean create) throws GeneralSecurityException, IOException {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        if (store.getKey(ALIAS, null) instanceof SecretKey key) return key;
        if (!create) throw new GeneralSecurityException("API key unavailable");
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(ALIAS,
            KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build());
        return generator.generateKey();
    }

    private static byte[] decode(String data) { return Base64.decode(data, Base64.NO_WRAP); }
    private static String encode(byte[] data) { return Base64.encodeToString(data, Base64.NO_WRAP); }
}
