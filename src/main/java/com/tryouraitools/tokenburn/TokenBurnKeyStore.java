package com.tryouraitools.tokenburn;

import com.intellij.credentialStore.CredentialAttributes;
import com.intellij.credentialStore.Credentials;
import com.intellij.ide.passwordSafe.PasswordSafe;

public final class TokenBurnKeyStore {

    private static final CredentialAttributes ATTR =
            new CredentialAttributes("com.tryouraitools.tokenburn.ProApiKey", "pro_api_key");

    private TokenBurnKeyStore() {}

    public static void saveKey(String key) {
        if (key == null || key.isBlank()) {
            PasswordSafe.getInstance().set(ATTR, null);
        } else {
            PasswordSafe.getInstance().set(ATTR, new Credentials("pro_api_key", key.trim()));
        }
    }

    public static String loadKey() {
        return PasswordSafe.getInstance().getPassword(ATTR);
    }
}
