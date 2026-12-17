package app.evafiles.android.telegram;

import android.util.AtomicFile;
import org.json.*;
import java.io.*;
import java.util.*;
import java.nio.charset.StandardCharsets;

final class TelegramCatalog {
 static final long MAX_STATE=16L*1024*1024, MAX_INDEX=5L*1024*1024, MAX_FILE=4L*1024*1024*1024;
 static final int MAX_NODES=8_000, MAX_INBOX=4_000, MAX_PARTS=4_096;
 static final class Piece {
  final long msg,start;final long size;
  Piece(long mid,long off,long len){msg=mid;start=off;size=len;}
 }
 static final class Entry {
  final String name,mime,folder,key;final long size,modified;final List<Piece> pieces;
  Entry(String n,String t,String f,String k,long s,long date,List<Piece> parts){name=n;mime=t;folder=f;key=k;size=s;modified=date;pieces=Collections.unmodifiableList(new ArrayList<>(parts));}
 }
 long high,next,peak,windowsMessage; int inboxTopic;
 final long group,user;
 final Map<Long,Entry> incoming=new LinkedHashMap<>();
 final Map<String,Entry> files=new LinkedHashMap<>();
 final Set<String> dirs=new LinkedHashSet<>();
 long updateTime;int mappedOffset;
 final Map<Integer,String> mapped=new LinkedHashMap<>();
 final Map<Integer,Cursor> topicCursors=new LinkedHashMap<>();
 final Map<Long,Integer> rawTopics=new HashMap<>();
 final Set<Long> indexedMessages=new HashSet<>();
 static final class Cursor{long high,next,peak;}
 TelegramCatalog(long g,long u){group=g;user=u;dirs.add("/");}
 static void readBounded(InputStream in,OutputStream out,long limit)throws IOException{
  byte[] b=new byte[65536];long total=0;for(int n;(n=in.read(b))!=-1;){total+=n;if(total>limit)throw new IOException("Превышен безопасный размер индекса.");out.write(b,0,n);}
 }
 static TelegramCatalog read(File path,long group,long user)throws IOException{
  TelegramCatalog c=new TelegramCatalog(group,user);
  AtomicFile af=new AtomicFile(path);if(!af.getBaseFile().exists()&&!new File(path+".bak").exists())return c;
  try(InputStream in=af.openRead();ByteArrayOutputStream out=new ByteArrayOutputStream()){
   readBounded(in,out,MAX_STATE);
   JSONObject j=new JSONObject(out.toString("UTF-8"));
   if(j.getInt("format")!=1||j.getLong("group")!=group||j.getLong("user")!=user)throw new IOException("Локальный индекс не соответствует выбранному Telegram-профилю.");
   c.high=j.getLong("high"); c.next=j.getLong("next"); c.peak=j.getLong("peak");c.windowsMessage=j.getLong("windowsMessage");c.inboxTopic=j.getInt("inboxTopic");c.updateTime=j.optLong("updated");
   JSONArray a=j.getJSONArray("incoming");if(a.length()>MAX_INBOX)throw new IOException("Локальный индекс слишком большой.");
   for(int i=0;i<a.length();i++){JSONObject r=a.getJSONObject(i);long id=r.getLong("id");TelegramModel.td(id);long size=r.getLong("size");if(size<0||size>MAX_FILE)continue;
    String name=TelegramModel.filename(r.optString("name"),"Файл "+id), mime=TelegramModel.mime(r.optString("mime"));
    c.addRaw(id,r.optInt("topic"),r.optString("folder",""),name,mime,size,r.optLong("date"));}
      JSONObject raw=j.optJSONObject("windows"); if(raw!=null)c.acceptWindows(raw);
   c.mappedOffset=j.optInt("mappedOffset");
   JSONArray cursors=j.optJSONArray("topicCursors");
   if(cursors!=null&&cursors.length()<=300)for(int i=0;i<cursors.length();i++){
    JSONObject t=cursors.getJSONObject(i);int id=t.getInt("id");
    if(c.mapped.containsKey(id)){Cursor v=new Cursor();v.high=t.getLong("high");v.next=t.getLong("next");v.peak=t.getLong("peak");c.topicCursors.put(id,v);}
   }
   return c;
  }catch(JSONException|IllegalArgumentException x){throw new IOException("Локальный индекс повреждён; автоматическая перезапись отменена.");}
 }
 JSONObject windows;
 void save(File path)throws IOException{
  try{
   JSONObject j=new JSONObject().put("format",1).put("group",group).put("user",user).put("high",high).put("next",next).put("peak",peak).put("windowsMessage",windowsMessage).put("inboxTopic",inboxTopic).put("updated",updateTime).putOpt("windows",windows);
   JSONArray rows=new JSONArray();for(Map.Entry<Long,Entry> e:incoming.entrySet()){Entry r=e.getValue();rows.put(new JSONObject().put("id",e.getKey()).put("name",r.name).put("mime",r.mime).put("size",r.size).put("date",r.modified).put("folder",r.folder).put("topic",rawTopics.getOrDefault(e.getKey(),0)));}
   j.put("incoming",rows).put("mappedOffset",mappedOffset);
   JSONArray cursors=new JSONArray();for(Map.Entry<Integer,Cursor> e:topicCursors.entrySet()){Cursor x=e.getValue();cursors.put(new JSONObject().put("id",e.getKey()).put("high",x.high).put("next",x.next).put("peak",x.peak));}j.put("topicCursors",cursors);
   byte[] bytes=j.toString().getBytes(StandardCharsets.UTF_8);if(bytes.length>MAX_STATE)throw new IOException("Индекс не помещается в локальный лимит.");
   AtomicFile af=new AtomicFile(path);FileOutputStream out=af.startWrite();try{out.write(bytes);af.finishWrite(out);}catch(IOException ex){af.failWrite(out);throw ex;}
  }catch(JSONException ex){throw new IOException("Не удалось сохранить локальный индекс.");}
 }
 void addIncoming(long id,String name,String mime,long size,long date){
  addRaw(id,0,"/"+TelegramModel.INBOX+"/"+TelegramModel.bucket(name,mime).label,name,mime,size,date);
 }
 void addRaw(long id,int topic,String folder,String name,String mime,long size,long date){
  if(id<=0||size<=0||size>MAX_FILE)return;
  if(!incoming.containsKey(id)&&incoming.size()>=MAX_INBOX){long oldest=Collections.min(incoming.keySet());if(id<oldest)return;incoming.remove(oldest);rawTopics.remove(oldest);}
  if(folder.isEmpty()||topic==0)folder="/"+TelegramModel.INBOX+"/"+TelegramModel.bucket(name,mime).label;
  incoming.put(id,new Entry(name,mime,folder,"m:"+id,size,date,Collections.singletonList(new Piece(id,0,size))));
  rawTopics.put(id,topic);
 }
 static String validatedPath(String p)throws IOException{
  if(p==null||!p.startsWith("/")||p.length()>850||p.endsWith("/")||p.contains("\\")||p.contains("//"))throw new IOException("Отклонён путь в индексе.");
  String[] parts=p.substring(1).split("/");
  if(parts.length>24)throw new IOException("Отклонён слишком глубокий путь в индексе.");
  for(String s:parts)if(s.trim().isEmpty()||s.equals(".")||s.equals("..")||s.length()>200||s.codePoints().anyMatch(c->c<32||c==127))throw new IOException("Отклонено имя в индексе.");
  return p;
 }
 void acceptWindows(JSONObject j)throws IOException{
  try{
   if(!"xerife-teledisco".equals(j.optString("app"))||j.optInt("version")!=1||j.optLong("rev",-1)<0)throw new IOException("Неподдерживаемая версия индекса Windows.");
   JSONArray all=j.getJSONArray("nodes");if(all.length()>MAX_NODES)throw new IOException("Слишком большой индекс Windows.");
   JSONArray safeNodes=new JSONArray();
   Map<String,Entry> stage=new LinkedHashMap<>();Set<String> folders=new LinkedHashSet<>();folders.add("/");Set<Long> mappedMessages=new HashSet<>();
   for(int i=0;i<all.length();i++){
    JSONObject n=all.getJSONObject(i);String p=n.getString("path");
    if("/".equals(p))continue; p=validatedPath(p);
    if(p.equals("/"+TelegramModel.INBOX)||p.startsWith("/"+TelegramModel.INBOX+"/"))continue; // canonical inbox comes from its messages
    String type=n.getString("type");
    boolean virtual=p.equals("/Telegram")||p.startsWith("/Telegram/");
     if(type.equals("dir")){
      if(!virtual){addParent(folders,p);safeNodes.put(n);}
      continue;
     }
    if(!type.equals("file")||stage.containsKey(p))throw new IOException("Противоречивый узел в индексе.");
    JSONArray parts=n.getJSONArray("parts");long total=n.getLong("size"), offset=0;
    if(total<0||total>MAX_FILE||parts.length()>MAX_PARTS)throw new IOException("Неподдерживаемый размер в индексе.");
    List<Piece> pieces=new ArrayList<>(parts.length());boolean encrypted=false,external=false;
    for(int k=0;k<parts.length();k++){
     JSONObject part=parts.getJSONObject(k);JSONObject chat=part.optJSONObject("chat");
          if(chat!=null){
       String kind=chat.optString("type");
       boolean belongs="channel".equals(kind)&&TelegramModel.group(chat.optString("id"))==group;
       if(!belongs){
        if(!virtual||!("self".equals(kind)||"user".equals(kind)||"chat".equals(kind)||"channel".equals(kind)))
         throw new IOException("Индекс указывает на другой чат.");
        external=true;
       }
      }
     if(part.has("cx"))encrypted=true;
     long id=part.getLong("msgId"), sz=part.getLong("size");TelegramModel.td(id);
     if(sz<0||sz>total-offset)throw new IOException("Части индекса не соответствуют размеру файла.");
     pieces.add(new Piece(id,offset,sz));offset+=sz;
    }
    if(offset!=total)throw new IOException("Неполный файл в индексе.");
    if(external)continue;
     for(Piece piece:pieces)mappedMessages.add(piece.msg);
     safeNodes.put(n);
     if(encrypted)continue;
    String label=TelegramModel.filename(p.substring(p.lastIndexOf('/')+1),"Файл"),
     parent=parent(p), mime=android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(label.substring(label.lastIndexOf('.')+1).toLowerCase(Locale.ROOT));
    stage.put(p,new Entry(label,TelegramModel.mime(mime),parent,"w:"+p,total,n.optLong("mtime"),pieces));addParent(folders,parent);
   }
   for(String name:stage.keySet())if(folders.contains(name))throw new IOException("Путь обозначает и файл, и папку.");
   Map<Integer,String> topicMap=new LinkedHashMap<>();Set<String> topicPaths=new HashSet<>();
   JSONObject meta=j.optJSONObject("meta"), forum=meta==null?null:meta.optJSONObject("forumTopics");
   if(forum!=null&&forum.length()<=300){
    Iterator<String> k=forum.keys();
    while(k.hasNext()){
     JSONObject a=forum.optJSONObject(k.next());if(a==null||a.optBoolean("off"))continue;
     try{
      String target=validatedPath(a.optString("path"));
      int id=a.optInt("topicId");
      if(id<=1||TelegramModel.group(a.optString("groupId"))!=group||topicMap.containsKey(id)||!topicPaths.add(target))continue;
      if(!target.equals("/"+TelegramModel.INBOX)&&!target.startsWith("/"+TelegramModel.INBOX+"/")&&!stage.containsKey(target)){
       topicMap.put(id,target);addParent(folders,target);
      }
     }catch(IllegalArgumentException|IOException ignored){}
    }
   }
   JSONObject checked=new JSONObject(j.toString()).put("nodes",safeNodes);
    files.clear();files.putAll(stage);dirs.clear();dirs.addAll(folders);windows=checked;
   indexedMessages.clear();indexedMessages.addAll(mappedMessages);
   topicCursors.keySet().retainAll(topicMap.keySet());mapped.clear();mapped.putAll(topicMap);
  }catch(JSONException|IllegalArgumentException x){throw new IOException("Некорректный индекс Windows.");}
 }
 static String parent(String p){int at=p.lastIndexOf('/');return at<=0?"/":p.substring(0,at);}
 private static void addParent(Set<String> target,String p){while(!p.equals("/")&&target.add(p))p=parent(p);}
 List<Entry> children(String folder){
  ArrayList<Entry> out=new ArrayList<>();
  for(Entry a:files.values())if(a.folder.equals(folder))out.add(a);
  for(Map.Entry<Long,Entry> pair:incoming.entrySet()){
   Entry a=pair.getValue();int topic=rawTopics.getOrDefault(pair.getKey(),0);
   String target=topic==0?a.folder:mapped.get(topic);
   if(folder.equals(target)&&!indexedMessages.contains(pair.getKey()))out.add(a);
  }
  out.sort(Comparator.comparingLong((Entry i)->i.modified).reversed().thenComparing(i->i.name));return out;
 }
 Set<String> subdirectories(String p){
  Set<String> out=new LinkedHashSet<>();
  if(p.equals("/"))out.add("/"+TelegramModel.INBOX);
  for(String d:dirs)if(!d.equals("/")&&parent(d).equals(p))out.add(d);
  if(p.equals("/"+TelegramModel.INBOX))for(TelegramModel.Bucket b:TelegramModel.Bucket.values())out.add(p+"/"+b.label);
  return out;
 }
 Entry item(String key){if(key.startsWith("m:"))try{long id=Long.parseLong(key.substring(2));int t=rawTopics.getOrDefault(id,0);return !indexedMessages.contains(id)&&(t==0||mapped.containsKey(t))?incoming.get(id):null;}catch(NumberFormatException e){return null;}
  return key.startsWith("w:")?files.get(key.substring(2)):null;}
}
