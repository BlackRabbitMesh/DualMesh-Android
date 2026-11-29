package com.dualmesh.hub;

import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

final class PiCredentials {
    private static final String ALIAS="DualMeshPiAdmin";
    private static final Object KEY_LOCK=new Object();
    private final SharedPreferences prefs;
    PiCredentials(SharedPreferences prefs){this.prefs=prefs;}
    private SecretKey key() throws Exception{
        synchronized(KEY_LOCK){
            return openKey();
        }
    }
    private SecretKey openKey() throws Exception{
        KeyStore store=KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        if(store.containsAlias(ALIAS))return (SecretKey)store.getKey(ALIAS,null);
        KeyGenerator generator=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
        return generator.generateKey();
    }
    void save(String origin,String token) throws Exception{
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE,key());
        cipher.updateAAD(origin.getBytes(StandardCharsets.UTF_8));
        prefs.edit().putString(origin,Base64.encodeToString(cipher.getIV(),Base64.NO_WRAP)+":"+
                Base64.encodeToString(cipher.doFinal(token.getBytes(StandardCharsets.UTF_8)),Base64.NO_WRAP)).apply();
    }
    boolean has(String origin){return prefs.contains(origin);}
    String load(String origin) throws Exception{
        String[] saved=prefs.getString(origin,"").split(":",2);
        if(saved.length!=2)return "";
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE,key(),new GCMParameterSpec(128,Base64.decode(saved[0],Base64.NO_WRAP)));
        cipher.updateAAD(origin.getBytes(StandardCharsets.UTF_8));
        return new String(cipher.doFinal(Base64.decode(saved[1],Base64.NO_WRAP)),StandardCharsets.UTF_8);
    }
    void forget(String origin){prefs.edit().remove(origin).remove(origin+":auth").apply();}
    boolean requiresDeviceAuth(String origin){return prefs.getBoolean(origin+":auth",false);}
    void requireDeviceAuth(String origin,boolean required){prefs.edit().putBoolean(origin+":auth",required).apply();}
}
