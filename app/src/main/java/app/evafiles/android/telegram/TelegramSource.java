package app.evafiles.android.telegram;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import java.io.*;

public final class TelegramSource {
 private static TelegramSource current;
 final TelegramClient client;
 final Context app;
 private TelegramPreviewCache cache;
 private TelegramCatalog active;
 private boolean syncing;
 private TelegramSource(Context c){app=c.getApplicationContext();client=new TelegramClient(app);}
 public static synchronized TelegramSource get(Context c){if(current==null)current=new TelegramSource(c);return current;}
 synchronized TelegramCatalog data()throws IOException{
  long g=client.group(),u=client.user();
  if(g==0||u==0)throw new IOException("Источник Telegram ещё не подключён.");
  if(active==null||active.group!=g||active.user!=u)active=TelegramCatalog.read(client.index(),g,u);
  return active;
 }
 synchronized TelegramPreviewCache previews()throws IOException{
  if(cache==null)cache=new TelegramPreviewCache(new File(app.getCacheDir(),"telegram-previews-v1"),240L*1024*1024);
  return cache;
 }
 private final java.util.ArrayList<Runnable> syncWaiters=new java.util.ArrayList<>();
 private volatile String syncError;
 public String lastSyncError(){return syncError;}
 public synchronized void sync(Runnable done){
  if(client.group()==0){if(done!=null)new Handler(Looper.getMainLooper()).post(done);return;}
  if(done!=null)syncWaiters.add(done);
  if(syncing)return;
  syncing=true;syncError=null;
  client.work.execute(()->{
   try{
    client.start();
    for(int i=0;i<60&&("starting".equals(client.auth)||"setup".equals(client.auth));i++)Thread.sleep(350);
    TelegramCatalog now=client.sync();
    synchronized(this){active=now;}
   }catch(InterruptedException ex){Thread.currentThread().interrupt();syncError="Обновление Telegram прервано.";}
   catch(Exception ex){client.status=ex instanceof IOException?ex.getMessage():"Не удалось обновить метаданные Telegram.";syncError=client.status;}
   finally{
    java.util.ArrayList<Runnable> callbacks;
    synchronized(this){syncing=false;callbacks=new java.util.ArrayList<>(syncWaiters);syncWaiters.clear();}
    Handler main=new Handler(Looper.getMainLooper());
    for(Runnable callback:callbacks)main.post(callback);
   }
  });
 }
 // Payload path is always explicitly opened by caller. Cached parts never cause implicit Telegram sends.
 final class Payload {
  final long group;
  final TelegramCatalog.Entry item;
  int partIndex=-1,id;
  long cachedStart=-1;
  byte[] cached;
  Payload(long g,TelegramCatalog.Entry e){group=g;item=e;}
  synchronized int read(long offset,byte[] to,int dest,int count)throws IOException{
   if(count<=0||offset>=item.size)return 0;if(offset<0)throw new IOException("Недопустимый диапазон.");
   int copied=0;
   while(count>0&&offset<item.size){
    if(cached==null||offset<cachedStart||offset>=cachedStart+cached.length){
     TelegramCatalog.Piece chosen=null;int n=-1;
     for(int i=0;i<item.pieces.size();i++){TelegramCatalog.Piece p=item.pieces.get(i);if(offset>=p.start&&offset<p.start+p.size){chosen=p;n=i;break;}}
     if(chosen==null)throw new IOException("Сегмент отсутствует.");
     if(n!=partIndex){id=client.resolve(group,chosen.msg,chosen.size);partIndex=n;}
     int len=(int)Math.min(TelegramClient.RANGE,chosen.start+chosen.size-offset);
     cached=client.range(id,offset-chosen.start,len,chosen.size);cachedStart=offset;
    }
    int at=(int)(offset-cachedStart), n=Math.min(count,cached.length-at);
    System.arraycopy(cached,at,to,dest+copied,n);offset+=n;count-=n;copied+=n;
   }
   return copied;
  }
  void copy(OutputStream out)throws IOException{copy(out,null);}
  void copy(OutputStream out,java.util.function.LongConsumer progress)throws IOException{
   byte[] b=new byte[64*1024];for(long at=0;at<item.size;){if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Скачивание отменено.");
    int n=read(at,b,0,b.length);if(n==0)throw new IOException("Неполное вложение.");out.write(b,0,n);at+=n;if(progress!=null)progress.accept(at);}
  }
  synchronized void close(){cached=null;}
 }
}
