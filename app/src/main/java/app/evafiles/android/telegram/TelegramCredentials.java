package app.evafiles.android.telegram;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import org.json.JSONObject;
import java.security.KeyStore;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;

final class TelegramCredentials {
 private static final String ALIAS="evafiles_telegram_user_v1";
 private final SharedPreferences prefs;
 TelegramCredentials(Context c){prefs=c.getSharedPreferences("telegram_private_v1",Context.MODE_PRIVATE);}
 static final class Setup{final int apiId;final String apiHash;final byte[] dbKey;Setup(int i,String h,byte[] k){apiId=i;apiHash=h;dbKey=k;}}
 private javax.crypto.SecretKey secret()throws Exception{
  KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
  if(ks.containsAlias(ALIAS))return (javax.crypto.SecretKey)ks.getKey(ALIAS,null);
  KeyGenerator g=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
  g.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
   .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
  return g.generateKey();
 }
 synchronized Setup read()throws Exception{
  String iv=prefs.getString("setup_iv",null), data=prefs.getString("setup",null);
  if(iv==null||data==null)return null;
  Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
  c.init(Cipher.DECRYPT_MODE,secret(),new GCMParameterSpec(128,Base64.decode(iv,Base64.NO_WRAP)));
  JSONObject j=new JSONObject(new String(c.doFinal(Base64.decode(data,Base64.NO_WRAP)),java.nio.charset.StandardCharsets.UTF_8));
  return new Setup(j.getInt("apiId"),j.getString("apiHash"),Base64.decode(j.getString("dbKey"),Base64.NO_WRAP));
 }
 synchronized void store(int id,String hash)throws Exception{
  if(id<=0||hash==null||!hash.matches("[a-fA-F0-9]{32}"))throw new IllegalArgumentException("Проверь API ID и API hash из своего приложения Telegram.");
  Setup previous=read();if(previous!=null)throw new IllegalArgumentException("Ключи в этом профиле уже сохранены.");
  byte[] seed=new byte[32];new java.security.SecureRandom().nextBytes(seed);
  JSONObject j=new JSONObject().put("apiId",id).put("apiHash",hash).put("dbKey",Base64.encodeToString(seed,Base64.NO_WRAP));
  Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,secret());
  String iv=Base64.encodeToString(c.getIV(),Base64.NO_WRAP), b=Base64.encodeToString(c.doFinal(j.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)),Base64.NO_WRAP);
  if(!prefs.edit().putString("setup_iv",iv).putString("setup",b).commit())throw new java.io.IOException("Не удалось сохранить защищённую настройку Telegram.");
 }
 synchronized TelegramProxy readProxy()throws Exception{
  String iv=prefs.getString("proxy_iv",null),data=prefs.getString("proxy",null);
  if(iv==null||data==null)return null;
  Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
  c.init(Cipher.DECRYPT_MODE,secret(),new GCMParameterSpec(128,Base64.decode(iv,Base64.NO_WRAP)));
  JSONObject j=new JSONObject(new String(c.doFinal(Base64.decode(data,Base64.NO_WRAP)),java.nio.charset.StandardCharsets.UTF_8));
  return new TelegramProxy(j.getString("kind"),j.getString("host"),j.getString("port"),j.optString("user"),j.optString("key"));
 }
 synchronized void storeProxy(TelegramProxy p)throws Exception{
  SharedPreferences.Editor e=prefs.edit();
  if(p==null)e.remove("proxy_iv").remove("proxy");
  else{
   JSONObject j=new JSONObject().put("kind",p.kind).put("host",p.host).put("port",Integer.toString(p.port)).put("user",p.user).put("key",p.key);
   Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,secret());
   e.putString("proxy_iv",Base64.encodeToString(c.getIV(),Base64.NO_WRAP))
    .putString("proxy",Base64.encodeToString(c.doFinal(j.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)),Base64.NO_WRAP));
  }
  if(!e.commit())throw new java.io.IOException("Не удалось сохранить настройку прокси.");
 }
 synchronized TelegramProxyBook readProxyBook()throws Exception{
  String iv=prefs.getString("proxy_book_iv",null),data=prefs.getString("proxy_book",null);
  if(iv==null||data==null)return TelegramProxyBook.fromLegacy(readProxy());
  Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
  c.init(Cipher.DECRYPT_MODE,secret(),new GCMParameterSpec(128,Base64.decode(iv,Base64.NO_WRAP)));
  return TelegramProxyBook.decode(new JSONObject(new String(c.doFinal(Base64.decode(data,Base64.NO_WRAP)),java.nio.charset.StandardCharsets.UTF_8)));
 }
 synchronized void storeProxyBook(TelegramProxyBook book)throws Exception{
  Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,secret());
  String iv=Base64.encodeToString(c.getIV(),Base64.NO_WRAP), data=Base64.encodeToString(c.doFinal(book.json().toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)),Base64.NO_WRAP);
  if(!prefs.edit().putString("proxy_book_iv",iv).putString("proxy_book",data).remove("proxy_iv").remove("proxy").commit())
   throw new java.io.IOException("Не удалось сохранить список прокси.");
 }
 long group(){return prefs.getLong("group",0L);}
 long user(){return prefs.getLong("owner",0L);}
 void bind(long g,long u)throws java.io.IOException{
  if(!prefs.edit().putLong("group",g).putLong("owner",u).commit())throw new java.io.IOException("Не удалось сохранить привязку.");
 }
}
