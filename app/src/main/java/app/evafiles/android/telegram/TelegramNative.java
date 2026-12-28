package app.evafiles.android.telegram;
final class TelegramNative {
 private static boolean loaded;
 static synchronized void load() {
  if(loaded)return;
  System.loadLibrary("tdjni");
  loaded=true;
 }
}