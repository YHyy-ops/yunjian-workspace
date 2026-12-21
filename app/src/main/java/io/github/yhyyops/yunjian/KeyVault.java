package io.github.yhyyops.yunjian;

import static io.github.yhyyops.yunjian.Support.*;

import android.content.*;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.security.KeyStore;
import java.util.Arrays;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import org.json.JSONObject;

/** The activity sends only the login name across the JavaScript bridge. */
final class KeyVault implements Hub.Session {
    private final SharedPreferences prefs;
    private static final String ALIAS = "yunjian.account.v1";
    private static final String STORE = "AndroidKeyStore";

    KeyVault(Context context) {
        prefs = context.getSharedPreferences("account", Context.MODE_PRIVATE);
    }

    private KeyStore keystore() throws Exception {
        KeyStore store = KeyStore.getInstance(STORE);
        store.load(null);
        return store;
    }

    private SecretKey key(boolean create) throws Exception {
        SecretKey result = (SecretKey) keystore().getKey(ALIAS, null);
        if (result != null) return result;
        require(create, 401, "无法读取本机密钥，请重新连接 GitHub");
        KeyGenerator gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE);
        gen.init(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build());
        return gen.generateKey();
    }

    public synchronized JSONObject identity() {
        return json("login", prefs.getString("login", ""), "id", prefs.getLong("id", 0));
    }

    public synchronized void connect(JSONObject account, String token) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key(true));
        String login = account.getString("login");
        cipher.updateAAD(login.getBytes(UTF8));
        byte[] clear = token.getBytes(UTF8);
        try {
            String encrypted = Base64.encodeToString(cipher.doFinal(clear), Base64.NO_WRAP);
            String iv = Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP);
            require(prefs.edit().clear().putString("login", login).putLong("id", account.getLong("id"))
                    .putString("iv", iv).putString("encrypted", encrypted).commit(), 500, "无法安全保存账号");
        } finally { Arrays.fill(clear, (byte)0); }
    }

    public synchronized String secret() {
        String encrypted = prefs.getString("encrypted", "");
        if (encrypted.isEmpty()) return "";
        try {
            byte[] iv = Base64.decode(prefs.getString("iv", ""), Base64.NO_WRAP);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key(false), new GCMParameterSpec(128, iv));
            cipher.updateAAD(prefs.getString("login", "").getBytes(UTF8));
            byte[] plain = cipher.doFinal(Base64.decode(encrypted, Base64.NO_WRAP));
            try { return new String(plain, UTF8); } finally { Arrays.fill(plain, (byte)0); }
        } catch (Exception e) { throw new Problem(401, "无法解锁 GitHub 凭据，请先断开再重新连接"); }
    }

    public synchronized void signOut() throws Exception {
        require(prefs.edit().clear().commit(), 500, "无法清除登录信息");
        KeyStore store = keystore();
        if (store.containsAlias(ALIAS)) store.deleteEntry(ALIAS);
    }
}
