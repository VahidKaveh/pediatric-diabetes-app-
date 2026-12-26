package ir.example.diabetesapp;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Sync-token storage backed by the Android Keystore: a hardware-backed
 * AES-256-GCM key (where the device supports it) encrypts the token;
 * only ciphertext + IV sit in SharedPreferences. The token itself is
 * never in the APK, the source package, or plain localStorage.
 * Plugin name "SecureToken" is what client/src/platform.ts calls.
 */
@CapacitorPlugin(name = "SecureToken")
public class SecureTokenPlugin extends Plugin {
    private static final String PREFS = "secure-token";
    private static final String KEY_ALIAS = "diabetes-sync-token";
    private static final String PREF_CIPHER = "cipher";
    private static final String PREF_IV = "iv";

    private SecretKey key() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias(KEY_ALIAS)) {
            return ((KeyStore.SecretKeyEntry) ks.getEntry(KEY_ALIAS, null)).getSecretKey();
        }
        KeyGenerator gen = KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        gen.init(new KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build());
        return gen.generateKey();
    }

    private SharedPreferences prefs() {
        return getContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    @PluginMethod
    public void get(PluginCall call) {
        JSObject ret = new JSObject();
        try {
            String cipherB64 = prefs().getString(PREF_CIPHER, null);
            String ivB64 = prefs().getString(PREF_IV, null);
            if (cipherB64 == null || ivB64 == null) {
                ret.put("token", "");
                call.resolve(ret);
                return;
            }
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key(),
                    new GCMParameterSpec(128, Base64.decode(ivB64, Base64.NO_WRAP)));
            byte[] plain = cipher.doFinal(Base64.decode(cipherB64, Base64.NO_WRAP));
            ret.put("token", new String(plain, StandardCharsets.UTF_8));
            call.resolve(ret);
        } catch (Exception e) {
            // Unreadable ciphertext (key invalidated etc.): report empty
            // so the family re-pairs instead of the app crashing.
            ret.put("token", "");
            call.resolve(ret);
        }
    }

    @PluginMethod
    public void set(PluginCall call) {
        String token = call.getString("token", "");
        try {
            if (token == null || token.isEmpty()) {
                prefs().edit().remove(PREF_CIPHER).remove(PREF_IV).apply();
                call.resolve();
                return;
            }
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key());
            byte[] encrypted = cipher.doFinal(token.getBytes(StandardCharsets.UTF_8));
            prefs().edit()
                    .putString(PREF_CIPHER, Base64.encodeToString(encrypted, Base64.NO_WRAP))
                    .putString(PREF_IV, Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP))
                    .apply();
            call.resolve();
        } catch (Exception e) {
            call.reject("ذخیره امن توکن انجام نشد");
        }
    }

    @PluginMethod
    public void remove(PluginCall call) {
        prefs().edit().remove(PREF_CIPHER).remove(PREF_IV).apply();
        call.resolve();
    }
}
