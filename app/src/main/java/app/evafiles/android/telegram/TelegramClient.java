package app.evafiles.android.telegram;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import org.drinkless.tdlib.Client;
import org.drinkless.tdlib.TdApi;
import org.json.JSONObject;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.*;

final class TelegramClient {
 static final int RANGE=512*1024, MAX_SCAN_PAGES=12;
 private final TelegramCredentials secrets;
 private final android.content.SharedPreferences groupCreation;
 private final File base, media;
 private final Handler main=new Handler(Looper.getMainLooper());
 final ExecutorService work=Executors.newSingleThreadExecutor();
 private volatile Client client;
 private volatile boolean proxyStarting, routeBusy, networkInitialized;
 private volatile TelegramProxyBook routeBook;
 private final java.util.concurrent.atomic.AtomicInteger proxyEpoch=new java.util.concurrent.atomic.AtomicInteger();
 private boolean telegramConnected;
 private long waitingSince;
 private final Runnable proxyRetry=this::nextProxy;
 volatile String auth="setup", status="";
 private volatile boolean attemptedSetup;private int scratchPending;private static final long SCRATCH_LIMIT=16L*1024*1024;
 private volatile long verifiedGroup,verifiedUser,checkedAt;
 TelegramClient(Context c){
  secrets=new TelegramCredentials(c);
  groupCreation=c.getSharedPreferences("eva-telegram-group-creation-v1",Context.MODE_PRIVATE);
  base=new File(c.getNoBackupFilesDir(),"telegram-user-v1");
  media=new File(c.getCacheDir(),"telegram-native-v1");
 }
 long group(){return secrets.group();}
 long user(){return secrets.user();}
 File index(){return new File(base,"index-v1.json");}
 synchronized void start()throws Exception{
  if(client!=null)return;
  final TelegramCredentials.Setup a=secrets.read();if(a==null)return;
  final TelegramProxyBook initial=secrets.readProxyBook();routeBook=initial;
  final TelegramProxy proxy=initial.active();proxyStarting=proxy!=null;
  if(!base.isDirectory()&&!base.mkdirs())throw new IOException("Нет доступа к приватному каталогу Telegram.");
  if(!media.isDirectory()&&!media.mkdirs())throw new IOException("Нет доступа к временному каталогу Telegram.");
  clearScratchStartup();
  try{
   TelegramNative.load();Client.execute(new TdApi.SetLogVerbosityLevel(0));
   auth="starting";client=Client.create(o->{
    if(o instanceof TdApi.UpdateConnectionState){
     final boolean ready=((TdApi.UpdateConnectionState)o).state instanceof TdApi.ConnectionStateReady;
     main.post(()->connectionChanged(ready));return;
    }
    if(o instanceof TdApi.UpdateAuthorizationState){
    TdApi.AuthorizationState state=((TdApi.UpdateAuthorizationState)o).authorizationState;
    if(state instanceof TdApi.AuthorizationStateWaitTdlibParameters){
     // Do not run a blocking rpc on the TDLib callback thread.
     main.post(()->{if(!attemptedSetup){attemptedSetup=true;Client now=client;if(now==null)return;
      if(proxy!=null)now.send(new TdApi.SetNetworkType(new TdApi.NetworkTypeNone()),ignored->{});
      now.send(new TdApi.SetTdlibParameters(false,base.getPath(),media.getPath(),a.dbKey,false,true,false,false,a.apiId,a.apiHash,"ru","EvaFiles Android",android.os.Build.VERSION.RELEASE,"0.1.6"),
       result->{if(result instanceof TdApi.Error){status="Telegram отклонил параметры подключения.";auth="error";return;}
        networkInitialized=true;
        TelegramProxyBook book=routeBook;
        if(proxy!=null||book.active()!=null)applyProxyRoute(now,book);
        else proxyStarting=false;});}});
    }else if(state instanceof TdApi.AuthorizationStateWaitPhoneNumber)auth="phone";
    else if(state instanceof TdApi.AuthorizationStateWaitCode)auth="code";
    else if(state instanceof TdApi.AuthorizationStateWaitPassword)auth="password";
    else if(state instanceof TdApi.AuthorizationStateReady)auth="ready";
    else if(state instanceof TdApi.AuthorizationStateWaitEmailAddress)auth="email";
    else if(state instanceof TdApi.AuthorizationStateWaitEmailCode)auth="email-code";
    else if(state instanceof TdApi.AuthorizationStateWaitOtherDeviceConfirmation)auth="other-device";
    else if(state instanceof TdApi.AuthorizationStateWaitRegistration)auth="registration";
    else if(state instanceof TdApi.AuthorizationStateClosed||state instanceof TdApi.AuthorizationStateClosing)auth="closed";
   }},null,null);
  }catch(LinkageError ex){status="TDLib не загрузилась на этом устройстве.";auth="error";throw new IOException(status);}
 }
 TelegramProxyBook proxyBook()throws Exception{
  TelegramProxyBook book=routeBook;return book!=null?book:secrets.readProxyBook();
 }
 void changeProxyBook(TelegramProxyBook book)throws Exception{
  secrets.storeProxyBook(book);routeBook=book;
  Client now=client;
  if(now!=null&&networkInitialized)applyProxyRoute(now,book);
  else status=book.active()==null?"Прокси выключен.":"Список прокси сохранён.";
 }
 private void connectionChanged(boolean ready){
  telegramConnected=ready;
  if(ready){main.removeCallbacks(proxyRetry);waitingSince=0;}
  else if(!routeBusy)armProxyRetry();
 }
 private void armProxyRetry(){
  TelegramProxyBook book=routeBook;
  if(book==null||!book.auto()||telegramConnected||routeBusy||client==null||!networkInitialized)return;
  long now=android.os.SystemClock.elapsedRealtime();
  if(waitingSince==0)waitingSince=now;
  main.removeCallbacks(proxyRetry);
  main.postDelayed(proxyRetry,Math.max(10,TelegramProxyBook.FAILOVER_MS-(now-waitingSince)));
 }
 private void nextProxy(){
  TelegramProxyBook book=routeBook; Client now=client;
  if(now==null||book==null||routeBusy)return;
  long waiting=android.os.SystemClock.elapsedRealtime()-waitingSince;
  if(!book.shouldAdvance(telegramConnected,waiting)){armProxyRetry();return;}
  TelegramProxyBook next=book.advance();routeBook=next;
  applyProxyRoute(now,next);
 }
 private void applyProxyRoute(Client now,TelegramProxyBook book){
  final int generation=proxyEpoch.incrementAndGet();
  final TelegramProxy proxy=book.active();
  routeBusy=true;proxyStarting=true;
  main.post(()->{main.removeCallbacks(proxyRetry);waitingSince=0;telegramConnected=false;});
  now.send(new TdApi.SetNetworkType(new TdApi.NetworkTypeNone()),paused->{
   if(generation!=proxyEpoch.get())return;
   if(paused instanceof TdApi.Error){routeFailed(generation);return;}
   TdApi.Function<?> f=proxy==null?new TdApi.DisableProxy():new TdApi.AddProxy(proxy.nativeProxy(),true,"EvaFiles");
   now.send(f,result->{
    if(generation!=proxyEpoch.get())return;
    if(result instanceof TdApi.Error){routeFailed(generation);return;}
    now.send(new TdApi.SetNetworkType(new TdApi.NetworkTypeOther()),network->{
     if(generation!=proxyEpoch.get())return;
     if(network instanceof TdApi.Error){routeFailed(generation);return;}
     proxyStarting=false;routeBusy=false;
     status=proxy==null?"Прокси выключен.":("Выбран "+proxy.address()+("auto".equals(book.mode)?" · Авто":"")+".");
     main.post(()->{waitingSince=0;armProxyRetry();});
    });
   });
  });
 }
 private void routeFailed(int generation){
  if(generation!=proxyEpoch.get())return;
  routeBusy=false;
  status="Не удалось включить выбранный прокси. Прямое подключение выключено.";
  main.post(()->{waitingSince=0;armProxyRetry();});
 }
 void configure(int id,String hash)throws Exception{secrets.store(id,hash);start();}
 void phone(String s)throws Exception{if(!"phone".equals(auth)||!s.matches("\\+[1-9][0-9]{6,14}"))throw new IOException("Нужен номер с кодом страны.");rpc(new TdApi.SetAuthenticationPhoneNumber(s,null));}
 void code(String s)throws Exception{if(!"code".equals(auth)||!s.matches("[0-9]{3,12}"))throw new IOException("Проверь код Telegram.");rpc(new TdApi.CheckAuthenticationCode(s));}
 void password(String s)throws Exception{if(!"password".equals(auth)||s.length()>256||s.isEmpty())throw new IOException("Проверь пароль Telegram.");rpc(new TdApi.CheckAuthenticationPassword(s));}
 void email(String s)throws Exception{if(!"email".equals(auth)||s.length()>128||!s.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+"))throw new IOException("Проверь адрес почты.");rpc(new TdApi.SetAuthenticationEmailAddress(s));}
 void emailCode(String s)throws Exception{if(!"email-code".equals(auth)||!s.matches("[0-9]{3,12}"))throw new IOException("Проверь код из почты.");rpc(new TdApi.CheckAuthenticationEmailCode(new TdApi.EmailAddressAuthenticationCode(s)));}
 private static class ServiceError extends IOException{final int code;ServiceError(int c){super("Telegram не выполнил запрос ("+c+").");code=c;}}
 private <T extends TdApi.Object> T rpc(TdApi.Function<T> req)throws IOException{return rpc(req,30);}
 @SuppressWarnings("unchecked") private <T extends TdApi.Object> T rpc(TdApi.Function<T> req,int timeout)throws IOException{
  Client now=client;if(now==null)throw new IOException("Telegram не настроен.");
  if(proxyStarting&&!(req instanceof TdApi.AddProxy)&&!(req instanceof TdApi.DisableProxy)&&!(req instanceof TdApi.SetNetworkType))throw new IOException("Сначала проверьте настройки прокси Telegram.");
  CompletableFuture<TdApi.Object> future=new CompletableFuture<>();
  now.send(req,future::complete,e->future.completeExceptionally(new IOException("Ошибка связи с Telegram.")));
  try{TdApi.Object out=future.get(timeout,TimeUnit.SECONDS);if(out instanceof TdApi.Error)throw new ServiceError(((TdApi.Error)out).code);return (T)out;}
  catch(InterruptedException e){Thread.currentThread().interrupt();throw new InterruptedIOException("Операция Telegram отменена.");}
  catch(ExecutionException|TimeoutException e){throw new IOException("Нет ответа от Telegram.");}
 }
 long verify(long g,boolean discover)throws IOException{
  if(!"ready".equals(auth))throw new IOException("Войди в выделенный аккаунт Telegram.");
  TdApi.User me=rpc(new TdApi.GetMe());
  if(!(me.type instanceof TdApi.UserTypeRegular)||me.id<=0|| (secrets.user()>0&&secrets.user()!=me.id))throw new IOException("Текущий аккаунт не соответствует локальному диску.");
  final long chatId=TelegramModel.chat(g);
  TdApi.Chat chat=null;
  for(int page=0;page<(discover?7:1);page++){
   try{chat=rpc(new TdApi.GetChat(chatId));break;}
   catch(ServiceError e){if(e.code!=400&&e.code!=404)throw e;if(!discover)throw new IOException("Закрытая группа недоступна этому аккаунту.");}
   // TDLib must learn accessible chat IDs first. Do not read history outside the bound group.
   // Metadata only, bounded; the caller manually types one exact ID.
   try{rpc(new TdApi.LoadChats(new TdApi.ChatListMain(),100));}catch(ServiceError done){if(done.code!=404)throw done;break;}
  }
  if(chat==null||chat.id!=chatId||!(chat.type instanceof TdApi.ChatTypeSupergroup)||((TdApi.ChatTypeSupergroup)chat.type).isChannel||chat.hasProtectedContent)
   throw new IOException("Нужна доступная закрытая форум-группа, в которой разрешено сохранять файлы.");
  TdApi.Supergroup group=rpc(new TdApi.GetSupergroup(((TdApi.ChatTypeSupergroup)chat.type).supergroupId));
  if(group.id!=g||group.isChannel||!group.isForum||(group.usernames!=null&&group.usernames.activeUsernames!=null&&group.usernames.activeUsernames.length>0)||
    !(group.status instanceof TdApi.ChatMemberStatusCreator||group.status instanceof TdApi.ChatMemberStatusAdministrator||group.status instanceof TdApi.ChatMemberStatusMember||
      (group.status instanceof TdApi.ChatMemberStatusRestricted&&((TdApi.ChatMemberStatusRestricted)group.status).isMember)))
   throw new IOException("Нужна отдельная закрытая супергруппа Telegram с темами.");
  verifiedGroup=g;verifiedUser=me.id;checkedAt=android.os.SystemClock.elapsedRealtime();return me.id;
 }
 void bind(long g)throws Exception{if(secrets.group()!=0&&secrets.group()!=g)throw new IOException("Профиль уже привязан к другой группе. Экспортируй свой индекс перед пересозданием профиля.");long u=verify(g,true);secrets.bind(g,u);}
 long pendingGroup(){return groupCreation.getLong("group",0L);}
 private void rememberCreation(long owner,long g,int phase)throws IOException{
  if(!groupCreation.edit().putLong("owner",owner).putLong("group",g).putInt("phase",phase).commit())
   throw new IOException("Не удалось сохранить состояние создания группы.");
 }
 private boolean ownGroupCard(long g,String text)throws IOException{
  String first=text.split("\n",2)[0];
  TdApi.FoundChatMessages page=rpc(new TdApi.SearchChatMessages(
   TelegramModel.chat(g),new TdApi.MessageTopicForum(1),first,null,0,0,20,new TdApi.SearchMessagesFilterEmpty()));
  for(TdApi.Message m:page.messages)if(m.chatId==TelegramModel.chat(g)&&m.isOutgoing&&m.sendingState==null&&inTopic(m,1)&&
   m.content instanceof TdApi.MessageText&&(text.equals(((TdApi.MessageText)m.content).text.text)||first.equals(((TdApi.MessageText)m.content).text.text)))return true;
  return false;
 }
 void createOrFinishGroup(String title)throws Exception{
  if(!"ready".equals(auth)||group()!=0)throw new IOException("Профиль уже привязан или вход не завершён.");
  TdApi.User me=rpc(new TdApi.GetMe());
  if(!(me.type instanceof TdApi.UserTypeRegular)||me.id<=0)throw new IOException("Нужен пользовательский аккаунт Telegram.");
  long g=pendingGroup();
  int phase=groupCreation.getInt("phase",0);
  if(g!=0&&groupCreation.getLong("owner",0L)!=me.id)
   throw new IOException("Незавершённая группа относится к другому аккаунту.");
  if(g<0)throw new IOException("Неясно, создалась ли группа. Проверьте чаты Telegram и привяжите группу по ID. Вторую группу приложение не создаст.");
  if(g==0){
   String name=title==null?"":title.trim();
   if(name.isEmpty()||name.codePointCount(0,name.length())>128||name.codePoints().anyMatch(Character::isISOControl))
    throw new IOException("Введите название группы (1–128 символов).");
   rememberCreation(me.id,-1L,0);
   TdApi.Chat made;
   try{made=rpc(new TdApi.CreateNewSupergroupChat(name,true,false,"",null,0,false),60);}
   catch(ServiceError ex){
    // A server-side error is a negative acknowledgement; network/timeouts remain ambiguous.
    if(ex.code>=400&&ex.code<500)rememberCreation(me.id,0L,0);
    throw ex;
   }
   if(!(made.type instanceof TdApi.ChatTypeSupergroup))throw new IOException("Telegram не подтвердил создание группы.");
   g=((TdApi.ChatTypeSupergroup)made.type).supergroupId;
   if(g<=0||made.id!=TelegramModel.chat(g))throw new IOException("Telegram вернул неожиданный ID группы.");
   rememberCreation(me.id,g,0);
  }
  if(verify(g,false)!=me.id)throw new IOException("Не подтверждён владелец группы.");
  if(findInbox(g)<=1){
   if(phase>=1)throw new IOException("Тема «Входящие» ещё не подтверждена. Проверьте её в Telegram и повторите завершение.");
   rememberCreation(me.id,g,1);phase=1;
   TdApi.ForumTopicInfo inbox;
   try{inbox=rpc(new TdApi.CreateForumTopic(TelegramModel.chat(g),TelegramModel.INBOX,false,new TdApi.ForumTopicIcon(0x6fb9f0,0L)),60);}
   catch(ServiceError ex){if(ex.code>=400&&ex.code<500)rememberCreation(me.id,g,0);throw ex;}
   if(inbox==null||inbox.chatId!=TelegramModel.chat(g)||inbox.forumTopicId<=1||!TelegramModel.INBOX.equals(inbox.name))
    throw new IOException("Не подтверждено создание темы «Входящие».");
  }
  String text="ID группы для EvaFiles: "+g+"\nСкопируйте только число после двоеточия в поле «ID группы».";
  if(!ownGroupCard(g,text)){
   if(phase>=2)throw new IOException("Карточка ID ещё не подтверждена. Проверьте тему «Основная» в Telegram и повторите завершение.");
   rememberCreation(me.id,g,2);
   // Null topic sends into General in a forum; no reply, mentions, invite, or credentials.
   TdApi.Message sent;
   try{sent=rpc(new TdApi.SendMessage(TelegramModel.chat(g),null,null,null,null,
    new TdApi.InputMessageText(new TdApi.FormattedText(text,new TdApi.TextEntity[0]),null,false)),60);}
   catch(ServiceError ex){if(ex.code>=400&&ex.code<500)rememberCreation(me.id,g,1);throw ex;}
   if(sent==null||sent.chatId!=TelegramModel.chat(g)||!sent.isOutgoing)
    throw new IOException("Не подтверждена карточка ID группы.");
   if(sent.sendingState!=null){
    boolean confirmed=false;
    for(int i=0;i<8;i++){
     Thread.sleep(900);
     if(ownGroupCard(g,text)){confirmed=true;break;}
    }
    if(!confirmed)throw new IOException("Группа и тема созданы. Telegram ещё не подтвердил карточку ID; повторите завершение немного позже.");
   }
  }
  bind(g);
  rememberCreation(me.id,0L,0);
  status="Приватная группа привязана. ID указан в основной теме.";
 }
 void verified(long g)throws IOException{
  if(g!=group()||g<=0)throw new IOException("Источник Telegram не привязан.");
  if(verifiedGroup!=g||verifiedUser!=user()||android.os.SystemClock.elapsedRealtime()-checkedAt>60_000L)verify(g,true);
 }
 TelegramCatalog sync()throws Exception{
  final long g=group(); verified(g);
  TelegramCatalog out=TelegramCatalog.read(index(),g,user());
  try{refreshWindows(out);}catch(ServiceError|org.json.JSONException e){status="Пока нет подтверждённого индекса Windows; входящие доступны отдельно.";}
  int topic=findInbox(g);if(topic>1&&topic!=out.inboxTopic){out.inboxTopic=topic;out.high=out.next=out.peak=0;}else if(topic<=1){out.inboxTopic=0;}
  if(out.inboxTopic>1)refreshInbox(out);refreshMapped(out);
  out.updateTime=System.currentTimeMillis();out.save(index());
  status=out.inboxTopic<=1?"В группе не найдена ровно одна тема «Входящие».":out.next>0?"Пока загружена часть метаданных. Следующая синхронизация продолжит.":"Метаданные обновлены; файлы не загружались.";
  return out;
 }
 private int findInbox(long g)throws IOException{
  TdApi.ForumTopics candidates=rpc(new TdApi.GetForumTopics(TelegramModel.chat(g),TelegramModel.INBOX,0,0,0,50));
  if(candidates.totalCount>50)return 0;
  int found=0;
  for(TdApi.ForumTopic topic:candidates.topics){
   TdApi.ForumTopicInfo i=topic.info;
   if(i!=null&&i.chatId==TelegramModel.chat(g)&&i.forumTopicId>1&&TelegramModel.INBOX.equals(i.name)){
    if(found!=0&&found!=i.forumTopicId)return 0;found=i.forumTopicId;
   }
  }return found;
 }
 private TdApi.FoundChatMessages search(long g,int topic,long from,boolean docs)throws IOException{
  return rpc(new TdApi.SearchChatMessages(TelegramModel.chat(g),new TdApi.MessageTopicForum(topic),"",null,from,0,60,
      docs?new TdApi.SearchMessagesFilterDocument():new TdApi.SearchMessagesFilterEmpty()));
 }
 private static boolean inTopic(TdApi.Message m,int i){return (i==1&&m.topicId==null)||m.topicId instanceof TdApi.MessageTopicForum&&((TdApi.MessageTopicForum)m.topicId).forumTopicId==i;}
 private void refreshWindows(TelegramCatalog out)throws Exception{
  long from=0;
  for(int i=0;i<4;i++){
   TdApi.FoundChatMessages p=search(out.group,1,from,true);
   TdApi.Message[] ms=p.messages.clone();Arrays.sort(ms,Comparator.comparingLong((TdApi.Message m)->m.id).reversed());
   for(TdApi.Message m:ms){
    long mid=TelegramModel.server(m.id);
    if(mid==0||m.chatId!=TelegramModel.chat(out.group)||!inTopic(m,1))continue;
    if(mid<=out.windowsMessage)return;
    if(!m.isOutgoing||m.forwardInfo!=null||m.sendingState!=null||!(m.content instanceof TdApi.MessageDocument))continue;
    TdApi.MessageDocument d=(TdApi.MessageDocument)m.content;
    if(!"teledisco-indice.json".equals(d.document.fileName)||d.caption==null||!d.caption.text.matches("#teledisco-v1 index rev [0-9]{1,15}"))continue;
    long length=d.document.document.size;if(length<2||length>TelegramCatalog.MAX_INDEX)continue;
    try{
     ByteArrayOutputStream bytes=new ByteArrayOutputStream((int)length);
     copyMedia(d.document.document.id,length,bytes); // only the small metadata document, never user attachment data
     JSONObject payload=new JSONObject(bytes.toString("UTF-8"));
     long rev=Long.parseLong(d.caption.text.substring("#teledisco-v1 index rev ".length()));
     if(payload.optLong("rev",-1)!=rev)continue;
     out.acceptWindows(payload);out.windowsMessage=mid;return;
    }catch(org.json.JSONException|IllegalArgumentException ignored){}catch(IOException bad){if(Thread.currentThread().isInterrupted())throw bad;}
   }
   if(p.nextFromMessageId<=0||p.nextFromMessageId==from)return;from=p.nextFromMessageId;
  }
 }
 private void refreshInbox(TelegramCatalog out)throws IOException{
  long from=out.next,peak=out.peak;boolean complete=false;
  for(int page=0;page<MAX_SCAN_PAGES;page++){
   TdApi.FoundChatMessages p=search(out.group,out.inboxTopic,from,false);
   long floor=Long.MAX_VALUE;
   for(TdApi.Message m:p.messages){
    if(m.chatId!=TelegramModel.chat(out.group)||!inTopic(m,out.inboxTopic))continue;
    long id=TelegramModel.server(m.id);if(id<=0)continue;
    floor=Math.min(floor,id);if(id<=out.high)continue; peak=Math.max(peak,id);
    Attachment a=importable(m);if(a==null||a.size<=0||a.size>TelegramCatalog.MAX_FILE)continue;
    out.addIncoming(id,a.name,a.mime,a.size,m.date*1000L);
   }
   if(p.nextFromMessageId<=0||floor<=out.high||p.messages.length==0){complete=true;break;}
   if(p.nextFromMessageId==from)break;
   from=p.nextFromMessageId;
  }
  if(complete){out.high=Math.max(out.high,peak);out.next=out.peak=0;}
  else{out.next=from;out.peak=peak;}
 }
 private void refreshMapped(TelegramCatalog out)throws IOException{
  ArrayList<Map.Entry<Integer,String>> topics=new ArrayList<>(out.mapped.entrySet());
  if(topics.isEmpty())return;
  int start=Math.floorMod(out.mappedOffset,topics.size());
  for(int ix=0;ix<Math.min(8,topics.size());ix++){
   Map.Entry<Integer,String> location=topics.get((start+ix)%topics.size());int topic=location.getKey();
   TelegramCatalog.Cursor cursor=out.topicCursors.computeIfAbsent(topic,k->new TelegramCatalog.Cursor());
   long from=cursor.next,peak=cursor.peak;boolean done=false;
   for(int page=0;page<3;page++){
    TdApi.FoundChatMessages p;
    try{p=search(out.group,topic,from,false);}catch(ServiceError e){if(e.code==400||e.code==404)break;throw e;}
    long floor=Long.MAX_VALUE;
    for(TdApi.Message m:p.messages){
     if(m.chatId!=TelegramModel.chat(out.group)||!inTopic(m,topic))continue;
     long id=TelegramModel.server(m.id);if(id<=0)continue;
     floor=Math.min(floor,id);if(id<=cursor.high)continue;peak=Math.max(peak,id);
     Attachment a=importable(m);if(a!=null&&a.size>0&&!out.indexedMessages.contains(id))
       out.addRaw(id,topic,location.getValue(),a.name,a.mime,a.size,m.date*1000L);
    }
    if(p.nextFromMessageId<=0||floor<=cursor.high||p.messages.length==0){done=true;break;}
    if(p.nextFromMessageId==from)break;from=p.nextFromMessageId;
   }
   if(done){cursor.high=Math.max(cursor.high,peak);cursor.next=cursor.peak=0;}else{cursor.next=from;cursor.peak=peak;}
  }
  out.mappedOffset=(start+Math.min(8,topics.size()))%topics.size();
 }
 private static Attachment importable(TdApi.Message m){
  Attachment a=attachment(m);
  if(a==null||a.size<=0||"teledisco-indice.json".equalsIgnoreCase(a.name))return null;
  if(m.isOutgoing&&m.forwardInfo==null&&m.content instanceof TdApi.MessageDocument){
   TdApi.FormattedText c=((TdApi.MessageDocument)m.content).caption;
   String text=c==null?"":c.text;
   if(text.startsWith("📁 /")||text.startsWith("🔒 Tele2Drive (encrypted file)")||text.startsWith("#teledisco-v1 index rev "))return null;
  }
  return a;
 }
 static final class Attachment{final int id;final long size;final String name,mime;Attachment(TdApi.File f,String n,String m,String fallback){id=f.id;size=f.size;name=TelegramModel.filename(n,fallback);mime=TelegramModel.mime(m);}}
 static Attachment attachment(TdApi.Message m){
  if(m.sendingState!=null||m.schedulingState!=null||m.selfDestructType!=null||!m.canBeSaved)return null;
  TdApi.MessageContent c=m.content;String k="Telegram-"+TelegramModel.server(m.id);
  if(c instanceof TdApi.MessageDocument){TdApi.Document a=((TdApi.MessageDocument)c).document;return new Attachment(a.document,a.fileName,a.mimeType,k);}
  if(c instanceof TdApi.MessageVideo){TdApi.Video a=((TdApi.MessageVideo)c).video;return new Attachment(a.video,a.fileName,a.mimeType,k+".mp4");}
  if(c instanceof TdApi.MessagePhoto){TdApi.Photo a=((TdApi.MessagePhoto)c).photo;TdApi.PhotoSize best=null;
   for(TdApi.PhotoSize s:a.sizes)if(best==null||(long)s.width*s.height>(long)best.width*best.height)best=s;
   return best==null?null:new Attachment(best.photo,"","image/jpeg",k+".jpg");}
  if(c instanceof TdApi.MessageAnimation){TdApi.Animation a=((TdApi.MessageAnimation)c).animation;return new Attachment(a.animation,a.fileName,a.mimeType,k+".mp4");}
  if(c instanceof TdApi.MessageAudio){TdApi.Audio a=((TdApi.MessageAudio)c).audio;return new Attachment(a.audio,a.fileName,a.mimeType,k+".mp3");}
  if(c instanceof TdApi.MessageVoiceNote){TdApi.VoiceNote a=((TdApi.MessageVoiceNote)c).voiceNote;return new Attachment(a.voice,"",a.mimeType,k+".ogg");}
  if(c instanceof TdApi.MessageVideoNote){TdApi.VideoNote a=((TdApi.MessageVideoNote)c).videoNote;return new Attachment(a.video,"","video/mp4",k+".mp4");}
  return null;
 }
 int resolve(long group,long server,long expected)throws IOException{
  verified(group);
  TdApi.Message m=rpc(new TdApi.GetMessage(TelegramModel.chat(group),TelegramModel.td(server)));
  if(m.chatId!=TelegramModel.chat(group)||TelegramModel.server(m.id)!=server)throw new IOException("Вложение не принадлежит этой группе.");
  Attachment a=attachment(m);if(a==null||a.size!=expected||a.id<=0)throw new IOException("Файл отсутствует или изменился.");
  return a.id;
 }
 private void copyMedia(int id,long size,OutputStream out)throws IOException{
  for(long at=0;at<size;){int take=(int)Math.min(RANGE,size-at);byte[] bytes=range(id,at,take,size);out.write(bytes);at+=take;}
 }
 private void clearScratchStartup()throws IOException{
  // This private directory belongs only to this fork. Delete stale client range remnants before TDLib starts.
  java.nio.file.Path root=media.toPath().toAbsolutePath().normalize();
  try(java.util.stream.Stream<java.nio.file.Path> paths=Files.walk(root,12)){
   java.nio.file.Path[] files=paths.sorted(Comparator.reverseOrder()).toArray(java.nio.file.Path[]::new);
   for(java.nio.file.Path f:files)if(!f.equals(root)&&f.normalize().startsWith(root))Files.deleteIfExists(f);
  }
 }
 private long scratchSize()throws IOException{
  java.nio.file.Path root=media.toPath().toAbsolutePath().normalize();long bytes=0;int count=0;
  try(java.util.stream.Stream<java.nio.file.Path> files=Files.walk(root,12)){
   Iterator<java.nio.file.Path> it=files.iterator();
   while(it.hasNext()){
    if(++count>1500)throw new IOException("Служебный кэш TDLib требует очистки.");
    java.nio.file.Path f=it.next();if(Files.isRegularFile(f,java.nio.file.LinkOption.NOFOLLOW_LINKS)){
      long n=Files.size(f);
      // For nonzero offsets TDLib may use a sparse temporary file. Fail closed on a logical-size overrun.
      if(n>SCRATCH_LIMIT-bytes)return SCRATCH_LIMIT+1;bytes+=n;
    }
   }
  }return bytes;
 }
 synchronized byte[] range(int id,long at,int count,long size)throws IOException{
  if(id<=0||count<1||count>RANGE||at<0||at>size-count)throw new IOException("Некорректный диапазон файла.");
  if(scratchPending>0){rpc(new TdApi.DeleteFile(scratchPending),5);scratchPending=0;}
  if(scratchSize()>SCRATCH_LIMIT-count)throw new IOException("Служебный кэш TDLib заполнен; запись остановлена.");
  scratchPending=id;

  try{
   final TdApi.File changed=rpc(new TdApi.DownloadFile(id,16,at,count,true),80);
   if(changed.id!=id||changed.local==null||changed.local.path==null||changed.local.path.isEmpty())throw new IOException("Не удалось получить диапазон.");
   // The TDLib download directory must never point to caller-owned files.
   final File actual=new File(changed.local.path).getCanonicalFile(), root=media.getCanonicalFile();
   if(!actual.toPath().startsWith(root.toPath())||actual.equals(root))throw new IOException("Неподдерживаемое расположение временного файла.");
   TdApi.Data result=rpc(new TdApi.ReadFilePart(id,at,count));
   if(result.data==null||result.data.length!=count)throw new IOException("Получена неполная часть файла.");
   return result.data;
  } finally {
   // Both methods are local download controls; no Telegram messages are changed.
   try{rpc(new TdApi.CancelDownloadFile(id,false),5);}catch(IOException ignored){}
   try{rpc(new TdApi.DeleteFile(id),5);scratchPending=0;}catch(IOException ignored){}
  }
 }
}
