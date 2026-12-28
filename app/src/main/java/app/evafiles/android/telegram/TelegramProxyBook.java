package app.evafiles.android.telegram;

import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

final class TelegramProxyBook {
 static final long FAILOVER_MS=30_000L;
 final String mode;
 final List<TelegramProxy> entries;
 final int selected;
 TelegramProxyBook(String mode,List<TelegramProxy> e,int i){
  if(e.size()>20||!"off".equals(mode)&&!"manual".equals(mode)&&!"auto".equals(mode))throw new IllegalArgumentException("Неверный список прокси.");
  this.mode=e.isEmpty()?"off":mode;entries=Collections.unmodifiableList(new ArrayList<>(e));
  selected=e.isEmpty()?0:Math.max(0,Math.min(i,e.size()-1));
 }
 static TelegramProxyBook fromLegacy(TelegramProxy p){return p==null?new TelegramProxyBook("off",Collections.emptyList(),0):new TelegramProxyBook("manual",Collections.singletonList(p),0);}
 TelegramProxy active(){return "off".equals(mode)||entries.isEmpty()?null:entries.get(selected);}
 TelegramProxyBook withMode(String mode,int i){return new TelegramProxyBook(mode,entries,i);}
 TelegramProxyBook advance(){return auto()?withMode("auto",(selected+1)%entries.size()):this;}
 boolean auto(){return "auto".equals(mode)&&entries.size()>1;}
 boolean shouldAdvance(boolean ready,long waitingMs){return auto()&&!ready&&waitingMs>=FAILOVER_MS;}
 TelegramProxyBook append(TelegramProxy p){
  ArrayList<TelegramProxy> next=new ArrayList<>(entries);
  for(int i=0;i<next.size();i++)if(next.get(i).same(p))return withMode("manual",i);
  if(next.size()>=20)throw new IllegalArgumentException("Не больше 20 прокси.");
  next.add(p);return new TelegramProxyBook("manual",next,next.size()-1);
 }
 TelegramProxyBook remove(int i){
  ArrayList<TelegramProxy> next=new ArrayList<>(entries);
  next.remove(i);return new TelegramProxyBook(mode,next,selected>i?selected-1:selected);
 }
 JSONObject json()throws Exception{
  JSONArray list=new JSONArray();for(TelegramProxy p:entries)list.put(new JSONObject()
   .put("kind",p.kind).put("host",p.host).put("port",p.port).put("user",p.user).put("key",p.key));
  return new JSONObject().put("mode",mode).put("selected",selected).put("list",list);
 }
 static TelegramProxyBook decode(JSONObject j)throws Exception{
  JSONArray list=j.getJSONArray("list");if(list.length()>20)throw new IllegalArgumentException("Неверный список прокси.");
  ArrayList<TelegramProxy> e=new ArrayList<>();
  for(int i=0;i<list.length();i++){JSONObject q=list.getJSONObject(i);e.add(new TelegramProxy(q.getString("kind"),q.getString("host"),
   q.getString("port"),q.optString("user"),q.optString("key")));}
  return new TelegramProxyBook(j.getString("mode"),e,j.getInt("selected"));
 }
}
