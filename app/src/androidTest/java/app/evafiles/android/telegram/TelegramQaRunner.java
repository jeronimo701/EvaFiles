package app.evafiles.android.telegram;

import android.app.Instrumentation;
import android.os.Bundle;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import org.drinkless.tdlib.Client;
import org.drinkless.tdlib.TdApi;
import org.json.*;
import java.io.*;
import java.util.*;
import java.nio.file.Files;

public final class TelegramQaRunner extends Instrumentation {
 private Bundle args;
 @Override public void onCreate(Bundle b){args=b;super.onCreate(b);start();}
 private static void ok(boolean condition,String what){if(!condition)throw new AssertionError(what);}
 private static JSONObject root(JSONArray nodes, JSONObject map)throws Exception{
  return new JSONObject().put("app","xerife-teledisco").put("version",1).put("rev",1).put("nodes",nodes)
   .put("meta",new JSONObject().put("forumTopics",map));
 }
 private static JSONObject doc(String path,long group,long msg,int size)throws Exception{
  JSONObject part=new JSONObject().put("msgId",msg).put("size",size).put("chat",new JSONObject().put("type","channel").put("id",Long.toString(group)).put("hash","not trusted"));
  return new JSONObject().put("path",path).put("type","file").put("size",size).put("parts",new JSONArray().put(part));
 }

 private static TdApi.Object waitResult(java.util.concurrent.CompletableFuture<TdApi.Object> f)throws Exception{
  return f.get(12,java.util.concurrent.TimeUnit.SECONDS);
 }
 private static java.util.concurrent.CompletableFuture<TdApi.Object> request(Client c,TdApi.Function<?> fn){
  java.util.concurrent.CompletableFuture<TdApi.Object> f=new java.util.concurrent.CompletableFuture<>();
  c.send(fn,f::complete);return f;
 }
 private static void offlineProxy(File base)throws Exception{
  ok(base.mkdirs(),"synthetic proxy profile");
  Client c=Client.create(o->{},null,null);
  try{
   request(c,new TdApi.SetNetworkType(new TdApi.NetworkTypeNone()));
   TdApi.Object params=waitResult(request(c,new TdApi.SetTdlibParameters(false,base.getAbsolutePath(),base.getAbsolutePath(),
    new byte[0],false,false,false,false,444444,"00000000000000000000000000000000","en","EvaFiles test","15","test")));
   ok(params instanceof TdApi.Ok,"synthetic offline TDLib parameters");
   ok(waitResult(request(c,new TdApi.SetNetworkType(new TdApi.NetworkTypeNone()))) instanceof TdApi.Ok,"network disabled");
   TelegramProxy a=new TelegramProxy("socks5","127.0.0.1","1090","synthetic","dummy");
   TelegramProxy b=new TelegramProxy("mtproto","127.0.0.1","1091","","11111111111111111111111111111111");
   ok(waitResult(request(c,new TdApi.AddProxy(a.nativeProxy(),true,"QA SOCKS"))) instanceof TdApi.AddedProxy,"TDLib accepts SOCKS5");
   ok(waitResult(request(c,new TdApi.AddProxy(b.nativeProxy(),true,"QA MTProto"))) instanceof TdApi.AddedProxy,"TDLib accepts MTProto");
   TelegramProxy tls=TelegramProxy.fromLink("https://t.me/proxy?server=127.0.0.1&port=1092&secret=ee111111111111111111111111111111116578616d706c652e74657374");
   ok(tls.kind.equals("mtproto")&&tls.key.startsWith("ee")&&tls.port==1092,"full Fake TLS URL import");
   ok(waitResult(request(c,new TdApi.AddProxy(tls.nativeProxy(),true,"QA Fake TLS"))) instanceof TdApi.AddedProxy,"native TDLib accepts Fake TLS secret");
   TelegramProxy socks=TelegramProxy.fromLink("tg://socks?server=localhost&port=1080&user=test&pass=demo%20password");
   ok(socks.kind.equals("socks5")&&socks.key.equals("demo password"),"SOCKS link auth fields");
   TelegramProxyBook book=TelegramProxyBook.fromLegacy(a).append(tls).append(socks).withMode("auto",0);
   book=TelegramProxyBook.decode(book.json());
   ok(!book.shouldAdvance(false,29999)&&book.shouldAdvance(false,30000)&&!book.shouldAdvance(true,40000),"30 second Telegram-state timer");
   ok(book.advance().active().same(tls)&&book.advance().advance().active().same(socks)&&book.advance().advance().advance().active().same(a),"round robin exact routes");
   ok(book.withMode("manual",1).advance().active().same(tls)&&book.withMode("off",1).active()==null,"manual and explicit off");
   for(String link:new String[]{"https://evil.example/proxy?server=localhost&port=9&secret=bad","https://t.me/socks?server=local&server=other&port=1080","tg://proxy?server=localhost&port=0&secret=wrong"}){
    try{TelegramProxy.fromLink(link);throw new AssertionError("bad link accepted");}catch(IllegalArgumentException expected){}
   }

   ok(waitResult(request(c,new TdApi.DisableProxy())) instanceof TdApi.Ok,"disable proxy");
   try{new TelegramProxy("mtproto","127.0.0.1","0","","x");throw new AssertionError("invalid port accepted");}catch(IllegalArgumentException expected){}
  }finally{waitResult(request(c,new TdApi.Close()));}
 }
 @Override public void onStart(){
  Bundle out=new Bundle();File folder=null;
  try{
   Context context=getTargetContext();
   TelegramNative.load();TdApi.Object version=Client.execute(new TdApi.GetOption("version"));
   ok(version instanceof TdApi.OptionValueString,"real TDLib/JNI load and version");
   ok(TelegramModel.group("-1000123456789")==123456789L&&TelegramModel.server(TelegramModel.td(412))==412,"Windows ↔ TDLib IDs");
   ok(TelegramModel.server(TelegramModel.td(412)+1)==0,"reject local/scheduled IDs");
   long group=123456789L,user=42L;
   TelegramCatalog c=new TelegramCatalog(group,user);
   JSONObject map=new JSONObject().put("/работа",new JSONObject().put("path","/Работа").put("topicId",70).put("groupId",Long.toString(group)));
   JSONObject payload=root(new JSONArray().put(doc("/Работа/Отчёт.pdf",group,801,19)),map);
   c.acceptWindows(payload);
   c.addIncoming(900,"фото.jpg","image/jpeg",70,10);
   c.addIncoming(901,"видео.mp4","video/mp4",100,11);
   c.addIncoming(902,"смета.pdf","application/pdf",40,12);
   c.addIncoming(903,"пакет.zip","application/zip",30,13);
   c.addIncoming(904,"голос.ogg","audio/ogg",25,14);
   c.addRaw(905,70,"/Работа","ещё фото.jpg","image/jpeg",56,15);
   c.addRaw(801,70,"/Работа","duplicated.pdf","application/pdf",19,16);
   c.addIncoming(900,"фото.jpg","image/jpeg",70,10);c.high=900;c.next=TelegramModel.td(812);c.peak=905;
   ok(c.subdirectories("/Входящие").size()==5,"canonical inbox 5 folders");
   ok(c.children("/Входящие/Фото").size()==1&&c.children("/Входящие/Видео").size()==1&&c.children("/Входящие/Документы").size()==1&&c.children("/Входящие/Архивы").size()==1&&c.children("/Входящие/Другое").size()==1,"five exclusive categories");
   ok(c.children("/Работа").size()==2,"mapped attachment shows in existing folder, indexed message dedup");
   try{c.acceptWindows(root(new JSONArray().put(doc("/Чужая/смета.pdf",98,801,19)),map));throw new AssertionError("different group accepted");}catch(IOException expected){}
   ok(c.children("/Работа").size()==2,"failed snapshot preserved last valid view");
   JSONObject virtualFile=doc("/Telegram/Избранное/Ссылка.bmp",group,900,19);
   virtualFile.getJSONArray("parts").getJSONObject(0).put("chat",new JSONObject().put("type","self"));
   JSONObject virtualDir=new JSONObject().put("path","/Telegram/Избранное").put("type","dir");
   JSONObject combined=root(new JSONArray().put(virtualDir).put(virtualFile).put(doc("/Работа/Отчёт.pdf",group,801,19)),map);
   c.acceptWindows(combined);
   ok(c.children("/Работа").size()==2,"virtual Saved Messages import does not hide private forum files");
   ok(c.item("w:/Telegram/Избранное/Ссылка.bmp")==null&&!c.subdirectories("/").contains("/Telegram"),"foreign references and empty virtual directory not exposed");
   ok(c.item("m:900")!=null&&!c.windows.toString().contains("Ссылка.bmp"),"foreign message ID does not shadow local files and is not cached");

   folder=Files.createTempDirectory(context.getCacheDir().toPath(),"tg-qa-").toFile();
   offlineProxy(new File(folder,"native"));

   File f=new File(folder,"index.json");c.save(f);TelegramCatalog loaded=TelegramCatalog.read(f,group,user);
   ok(loaded.high==900&&loaded.next==TelegramModel.td(812)&&loaded.peak==905,"resume cursor and peak survive restart");
   ok(loaded.children("/Работа").size()==2&&loaded.children("/Входящие/Фото").size()==1,"atomic catalog restart");
   try(TelegramPreviewCache cache=new TelegramPreviewCache(new File(folder,"previews"),32L*1024)){
    try(TelegramPreviewCache.Lease lease=cache.acquire(group,801,32,o->o.write(new byte[32]))){
     ok(lease.file().length()==32&&cache.clear()==32,"leased bytes not evicted"); }
    ok(cache.clear()==0,"ordinary cache cleared");
   }
   out.putString("stream","PASS: TDLib ABI and offline SOCKS5/MTProto/Fake TLS setup, proxy links/rotation; group/message IDs; five categories; same-group index; mapped catch-up; stable dedup; resume state; preview LRU\n");
   finish(0,out);
  }catch(Throwable e){out.putString("stream","FAIL: "+e+"\n");finish(-1,out);}
  finally{if(folder!=null)try{try(java.util.stream.Stream<java.nio.file.Path> stream=Files.walk(folder.toPath())){for(java.nio.file.Path p:stream.sorted(Comparator.reverseOrder()).toArray(java.nio.file.Path[]::new))Files.deleteIfExists(p);}}catch(IOException ignored){}}
 }
}
