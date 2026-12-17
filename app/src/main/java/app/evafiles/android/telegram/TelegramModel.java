package app.evafiles.android.telegram;

import java.util.Locale;

/** Portable, storage-agnostic contract shared with Tele2Drive's server message pointers. */
public final class TelegramModel {
 public static final long GROUP_OFFSET=1_000_000_000_000L, TD_SHIFT=1L<<20;
 public static final String INBOX="Входящие";
 public enum Bucket { PHOTO("Фото"), VIDEO("Видео"), DOC("Документы"), ARCHIVE("Архивы"), OTHER("Другое");
  public final String label;Bucket(String n){label=n;} }
 public static long group(String input){
  if(input==null||!input.trim().matches("-?[0-9]{1,15}"))throw new IllegalArgumentException("Нужен числовой ID закрытой супергруппы.");
  long v=Long.parseLong(input.trim());if(v<=-GROUP_OFFSET)v=-v-GROUP_OFFSET;
  if(v<=0||v>=GROUP_OFFSET)throw new IllegalArgumentException("Нужен числовой ID закрытой супергруппы.");
  return v;
 }
 public static long chat(long group){if(group<=0||group>=GROUP_OFFSET)throw new IllegalArgumentException("Неизвестная группа.");return -GROUP_OFFSET-group;}
 public static long td(long id){if(id<=0||id>Integer.MAX_VALUE)throw new IllegalArgumentException("Неизвестное сообщение.");return id<<20;}
 public static long server(long tdId){if(tdId<=0||(tdId&(TD_SHIFT-1))!=0||(tdId>>20)>Integer.MAX_VALUE)return 0;return tdId>>20;}
 public static Bucket bucket(String name,String mime){
  String n=name.toLowerCase(Locale.ROOT),m=mime.toLowerCase(Locale.ROOT);
  if(m.startsWith("image/")||n.matches(".+\\.(jpe?g|png|webp|gif|heic|heif|bmp|tiff?)"))return Bucket.PHOTO;
  if(m.startsWith("video/")||n.matches(".+\\.(mp4|mkv|webm|mov|avi|m4v|3gp)"))return Bucket.VIDEO;
  if(n.matches(".+\\.(zip|7z|rar|tar|gz|bz2|xz|tgz)")||m.matches("application/(zip|gzip|x-7z-compressed|x-rar-compressed|vnd.rar|x-tar)"))return Bucket.ARCHIVE;
  if(m.startsWith("text/")||m.matches("application/(pdf|rtf|msword|vnd\\..*officedocument.*|epub\\+zip)")||n.matches(".+\\.(txt|md|csv|pdf|docx?|xlsx?|pptx?|odt|ods|epub|fb2|rtf)"))return Bucket.DOC;
  return Bucket.OTHER;
 }
 public static String filename(String name,String fallback){
  String n=name==null?"":name.replaceAll("[/\\\\\\u0000-\\u001f\\u007f\\u202a-\\u202e\\u2066-\\u2069]","_").trim();
  n=n.replaceAll("^[. ]+|[. ]+$","");if(n.length()>150)n=n.substring(0,150);
  return n.isEmpty()?fallback:n;
 }
 public static String mime(String m){return m!=null&&m.length()<=100&&m.matches("[a-zA-Z0-9][a-zA-Z0-9_+.\\-]*/[a-zA-Z0-9][a-zA-Z0-9_+.\\-]*")?m:"application/octet-stream";}
 private TelegramModel(){}
}
