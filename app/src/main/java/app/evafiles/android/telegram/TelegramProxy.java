package app.evafiles.android.telegram;
import java.util.Locale;
import org.drinkless.tdlib.TdApi;

final class TelegramProxy {
 final String kind, host, key, user;
 final int port;
 TelegramProxy(String k,String h,String p,String u,String secret) {
  if(!"socks5".equals(k)&&!"mtproto".equals(k))throw new IllegalArgumentException("Выберите тип прокси.");
  kind=k;host=h.trim();user=u;key=secret;
  if(host.isEmpty()||host.length()>253||!host.matches("[A-Za-z0-9._:\\[\\]\\-]+"))
   throw new IllegalArgumentException("Укажите адрес прокси без схемы и пути.");
  try{port=Integer.parseInt(p.trim());}catch(NumberFormatException e){throw new IllegalArgumentException("Проверьте порт прокси.");}
  if(port<1||port>65535)throw new IllegalArgumentException("Порт должен быть от 1 до 65535.");
  if(user.length()>255||key.length()>672)throw new IllegalArgumentException("Слишком длинные данные прокси.");
  if("mtproto".equals(kind)&&!key.matches("[A-Fa-f0-9]{32,512}|[A-Za-z0-9_+/\\-]{22,668}={0,2}"))
   throw new IllegalArgumentException("Секрет MTProto отсутствует или содержит недопустимые символы.");
 }

 boolean same(TelegramProxy p){return kind.equals(p.kind)&&host.equalsIgnoreCase(p.host)&&port==p.port&&user.equals(p.user)&&key.equals(p.key);}
 String address(){return label()+" · "+host+":"+port;}
 static TelegramProxy fromLink(String text){
  try{
   String s=text.trim();
   if(s.length()>2048)throw new IllegalArgumentException();
   if(s.regionMatches(true,0,"t.me/",0,5))s="https://"+s;
   java.net.URI link=java.net.URI.create(s);
   if(link.getUserInfo()!=null||link.getPort()!=-1||link.getRawFragment()!=null)throw new IllegalArgumentException();
   String host=link.getHost(),scheme=link.getScheme(),action;
   if(("https".equalsIgnoreCase(scheme)||"http".equalsIgnoreCase(scheme))&&"t.me".equalsIgnoreCase(host)){
    String path=link.getPath();action="/proxy".equals(path)?"proxy":"/socks".equals(path)?"socks":"";
   }else if("tg".equalsIgnoreCase(scheme)&&(link.getPath()==null||link.getPath().isEmpty()||"/".equals(link.getPath()))){
    action=host==null?"":host.toLowerCase(Locale.ROOT);
   }else throw new IllegalArgumentException();
   if(!"proxy".equals(action)&&!"socks".equals(action))throw new IllegalArgumentException();
   java.util.Map<String,String> q=new java.util.HashMap<>();
   String raw=link.getRawQuery();if(raw==null)throw new IllegalArgumentException();
   for(String piece:raw.split("&",-1)){
    int i=piece.indexOf('=');if(i<=0)throw new IllegalArgumentException();
    String k=java.net.URLDecoder.decode(piece.substring(0,i),"UTF-8");
    String v=java.net.URLDecoder.decode(piece.substring(i+1).replace("+","%2B"),"UTF-8");
    if(q.put(k,v)!=null)throw new IllegalArgumentException();
   }
   boolean mt="proxy".equals(action);
   String secret=q.getOrDefault(mt?"secret":"pass","");
   return new TelegramProxy(mt?"mtproto":"socks5",q.getOrDefault("server",""),q.getOrDefault("port",""),mt?"":q.getOrDefault("user",""),secret);
  }catch(Exception e){throw new IllegalArgumentException("Не удалось прочитать ссылку. Нужна t.me/proxy, t.me/socks или tg://.");}
 }
 String label(){return "socks5".equals(kind)?"SOCKS5":"MTProto";}
 TdApi.Proxy nativeProxy(){return new TdApi.Proxy(host,port,"socks5".equals(kind)
  ?new TdApi.ProxyTypeSocks5(user,key):new TdApi.ProxyTypeMtproto(key));}
}
