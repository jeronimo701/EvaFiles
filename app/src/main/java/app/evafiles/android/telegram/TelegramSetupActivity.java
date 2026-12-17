package app.evafiles.android.telegram;

import android.app.Activity;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.ViewGroup;
import android.os.*;
import android.text.InputType;
import android.widget.*;
import android.view.WindowManager;
import java.io.IOException;
import java.util.Locale;

public final class TelegramSetupActivity extends Activity {
 private TelegramSource source;
 private TelegramClient client;
 private final Handler timer=new Handler(Looper.getMainLooper());
 private String last="", notice="";
 private boolean busy;
 private TextView status;
 private TextView proxyLine;
 private LinearLayout layout;
 private final Runnable pulse=new Runnable(){public void run(){if(isDestroyed()||isFinishing())return;String state=client.auth+":"+client.group()+":"+client.pendingGroup();if(!state.equals(last))draw();else{updateProxyLabel();update();}timer.postDelayed(this,500);}};
 @Override public void onCreate(Bundle b){
  super.onCreate(b);getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
  source=TelegramSource.get(this);client=source.client;draw();run(client::start);
 }
 @Override public void onResume(){super.onResume();timer.post(pulse);}
 @Override public void onPause(){timer.removeCallbacks(pulse);super.onPause();}
 @Override protected void onDestroy(){timer.removeCallbacks(pulse);super.onDestroy();}
 private int dp(int n){return (int)(n*getResources().getDisplayMetrics().density+.5f);}
 private static final int FG=0xfffaf2ff, MUTED=0xffd9cce3, LINE=0xff776282;
 private GradientDrawable glass(int top,int bottom,int radius,int stroke) {
  GradientDrawable d=new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{top,bottom});
  d.setCornerRadius(dp(radius));
  if(stroke!=0)d.setStroke(dp(1),stroke);
  return d;
 }
 private void put(android.view.View v,int top,int bottom) {
  LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);
  p.setMargins(0,dp(top),0,dp(bottom));layout.addView(v,p);
 }
 private TextView label(int sp, int color) {
  TextView t=new TextView(this);t.setTextSize(sp);t.setTextColor(color);return t;
 }
 private void text(String s,int sp){
  TextView t=label(sp,sp>=20?FG:MUTED);t.setText(s);
  if(sp>=20)t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
  put(t,sp>=20?2:3,sp>=20?12:4);
 }
 private EditText field(String hint,int type){
  EditText v=new EditText(this);v.setHint(hint);v.setInputType(type);v.setSingleLine(true);
  v.setSaveEnabled(false);v.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
  v.setTextColor(FG);v.setHintTextColor(0xffb9a8c6);v.setTextSize(16);v.setMinHeight(dp(52));
  v.setPadding(dp(14),0,dp(14),0);v.setBackground(glass(0xff3e3048,0xff2f2538,14,LINE));
  put(v,8,0);return v;
 }
 private void button(String name,Runnable go){
  Button b=new Button(this);b.setAllCaps(false);b.setText(name);b.setTextColor(FG);b.setMinHeight(dp(46));
  b.setPadding(dp(12),dp(7),dp(12),dp(7));b.setGravity(Gravity.CENTER);
  b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x42eacbff),glass(0xff64497a,0xff463351,14,0xff9275a6),null));
  b.setOnClickListener(v->{if(!busy)go.run();});put(b,8,0);
 }
 private interface Task{void work()throws Exception;}
 private void run(Task action){run(action,()->{});}
 private void run(Task action,Runnable done){
  if(busy)return;
  busy=true;notice="";update();
  client.work.execute(()->{String result="";
   try{action.work();}catch(Exception ex){result=ex instanceof IOException||ex instanceof IllegalArgumentException?ex.getMessage():"Не удалось выполнить запрос Telegram.";}
   final String r=result;
   runOnUiThread(()->{if(isFinishing()||isDestroyed())return;busy=false;notice=r==null?"":r;
    if(!(client.auth+":"+client.group()+":"+client.pendingGroup()).equals(last))draw();else{updateProxyLabel();update();}done.run();});
  });
 }
 private void update(){if(status!=null)status.setText(busy?"Подключение…":(!notice.isEmpty()?notice:client.status));}
 private String consume(EditText e){String t=e.getText().toString().trim();e.setText("");return t;}
 private void updateProxyLabel(){
  if(proxyLine==null)return;
  try{
   TelegramProxyBook b=client.proxyBook();TelegramProxy p=b.active();
   proxyLine.setText(p==null?("Telegram: без прокси"+(b.entries.isEmpty()?"":" · сохранено "+b.entries.size())):
        "Telegram: "+p.address()+("auto".equals(b.mode)?" · Авто":""));
  }catch(Exception e){proxyLine.setText("Не удалось прочитать настройку прокси.");}
 }
 private android.app.Dialog dialog(){
  android.app.Dialog d=new android.app.Dialog(this);
  d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
  return d;
 }
 private LinearLayout dialogCard(android.app.Dialog d){
  LinearLayout card=new LinearLayout(this);card.setOrientation(LinearLayout.VERTICAL);
  card.setPadding(dp(18),dp(14),dp(18),dp(16));card.setBackground(glass(0xff3c2c47,0xff2a2032,22,LINE));
  ScrollView scroll=new ScrollView(this);scroll.addView(card);d.setContentView(scroll);return card;
 }
 private void showDialog(android.app.Dialog d){
  d.show();d.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
  d.getWindow().setLayout(Math.min(dp(440),getResources().getDisplayMetrics().widthPixels-dp(24)),ViewGroup.LayoutParams.WRAP_CONTENT);
 }
 private void confirmBook(android.app.Dialog d,TelegramProxyBook next){
  run(()->client.changeProxyBook(next),()->{if(d.isShowing())renderProxyChooser(d);});
 }
 private void proxyChooser(){
  android.app.Dialog d=dialog();renderProxyChooser(d);showDialog(d);
 }
 private void renderProxyChooser(android.app.Dialog d){
  final TelegramProxyBook book;
  try{book=client.proxyBook();}
  catch(Exception e){notice="Не удалось прочитать сохранённый список прокси.";update();return;}
  LinearLayout page=layout; layout=dialogCard(d);
  text("Прокси Telegram",22);
  text("Можно вставить ссылку t.me/proxy, t.me/socks или tg:// целиком. Прокси действует только в EvaFiles.",15);
  EditText link=field("Вставьте ссылку Telegram",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
  TextView error=label(14,0xffffb7cf);put(error,6,0);
  button("Добавить и выбрать",()->{
   try{confirmBook(d,book.append(TelegramProxy.fromLink(link.getText().toString())));}
   catch(IllegalArgumentException e){error.setText(e.getMessage());}
  });
  button("Ввести вручную",()->proxyManual(d,book));
  text("Сохранённые прокси",16);
  for(int i=0;i<book.entries.size();i++){
   final int k=i;final TelegramProxy p=book.entries.get(i);
   LinearLayout row=new LinearLayout(this);row.setOrientation(LinearLayout.HORIZONTAL);
   LinearLayout prev=layout;layout=row;
   button((book.active()!=null&&book.selected==i?"✓ ":"")+p.address(),()->confirmBook(d,book.withMode("manual",k)));
   row.getChildAt(0).setLayoutParams(new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1));
   button("×",()->confirmBook(d,book.remove(k)));
   android.view.View del=row.getChildAt(1);del.setContentDescription("Убрать из списка "+(i+1));del.setLayoutParams(new LinearLayout.LayoutParams(dp(48),ViewGroup.LayoutParams.WRAP_CONTENT));
   layout=prev;put(row,4,0);
  }
  if(book.entries.isEmpty())text("В списке пока нет прокси.",14);
  if(book.entries.size()>1)button(("auto".equals(book.mode)?"✓ ":"")+"Авто · следующий через 30 секунд",()->confirmBook(d,book.withMode("auto",book.selected)));
  button("Подключаться без прокси",()->confirmBook(d,book.withMode("off",book.selected)));
  button("Закрыть",d::dismiss);
  layout=page;
 }
 private void proxyManual(android.app.Dialog d,TelegramProxyBook book){
  LinearLayout page=layout;layout=dialogCard(d);
  text("Новый прокси",22);
  final String[] kind={"socks5"};
  TextView mode=label(15,FG);mode.setText("SOCKS5: логин и пароль необязательны");put(mode,6,2);
  button("SOCKS5",()->{kind[0]="socks5";mode.setText("SOCKS5: логин и пароль необязательны");});
  button("MTProto",()->{kind[0]="mtproto";mode.setText("MTProto: введите секрет вместо пароля");});
  int txt=InputType.TYPE_CLASS_TEXT;
  EditText host=field("Сервер (домен или IP)",txt),port=field("Порт",InputType.TYPE_CLASS_NUMBER);
  EditText user=field("Логин SOCKS5 (необязательно)",txt),key=field("Пароль SOCKS5 или секрет MTProto",txt|InputType.TYPE_TEXT_VARIATION_PASSWORD);
  port.setText("1080");
  TextView error=label(14,0xffffb7cf);put(error,6,0);
  button("Добавить и выбрать",()->{
   try{
    boolean mt="mtproto".equals(kind[0]);
    TelegramProxy p=new TelegramProxy(kind[0],host.getText().toString(),port.getText().toString(),
     mt?"":user.getText().toString().trim(),mt?key.getText().toString().trim():key.getText().toString());
    confirmBook(d,book.append(p));
   }catch(IllegalArgumentException e){error.setText(e.getMessage());}
  });
  button("Назад к списку",()->renderProxyChooser(d));
  layout=page;
 }
 private void draw(){
  last=client.auth+":"+client.group()+":"+client.pendingGroup();
  ScrollView sv=new ScrollView(this);sv.setFillViewport(true);sv.setFitsSystemWindows(true);
  sv.setClipToPadding(false);sv.setBackground(glass(0xff33263e,0xff1c1424,0,0));
  FrameLayout outer=new FrameLayout(this);outer.setPadding(dp(16),dp(16),dp(16),dp(20));
  layout=new LinearLayout(this);layout.setOrientation(LinearLayout.VERTICAL);layout.setPadding(dp(20),dp(18),dp(20),dp(20));
  layout.setBackground(glass(0xff3c2c47,0xff2a2032,22,LINE));
  int width=Math.max(dp(160),Math.min(dp(520),getResources().getDisplayMetrics().widthPixels-dp(32)));
  outer.addView(layout,new FrameLayout.LayoutParams(width,ViewGroup.LayoutParams.WRAP_CONTENT,Gravity.TOP|Gravity.CENTER_HORIZONTAL));
  sv.addView(outer);setContentView(sv);
  text("Telegram · источник файлов",23);
  text("Отдельный пользовательский аккаунт и одна закрытая группа с темами. Файлы только для чтения. Новая группа создаётся только по вашей команде.",15);
  proxyLine=label(14,MUTED);put(proxyLine,4,0);updateProxyLabel();
  button("Прокси Telegram",this::proxyChooser);
  final int txt=InputType.TYPE_CLASS_TEXT, pass=txt|InputType.TYPE_TEXT_VARIATION_PASSWORD;
  switch(client.auth){
   case "setup":{
    text("Возьми API ID и API hash своего приложения Telegram. Бот-токен не подходит.",15);
    button("Получить ключ на my.telegram.org",()->{try{startActivity(new Intent(Intent.ACTION_VIEW,android.net.Uri.parse("https://my.telegram.org")));}catch(android.content.ActivityNotFoundException e){notice="Откройте my.telegram.org в браузере.";update();}});
    EditText id=field("API ID",InputType.TYPE_CLASS_NUMBER),hash=field("API hash",pass);
    button("Продолжить",()->{String i=consume(id),h=consume(hash);run(()->client.configure(Integer.parseInt(i),h));});
    break;
   }
   case "phone":{
    EditText v=field("Номер выделенного аккаунта (+код страны)",InputType.TYPE_CLASS_PHONE);
    button("Запросить код",()->{String s=consume(v);run(()->client.phone(s));});break;
   }
   case "code":{
    EditText v=field("Код входа Telegram",InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_VARIATION_PASSWORD);
    button("Войти",()->{String s=consume(v);run(()->client.code(s));});break;
   }
   case "password":{
    EditText v=field("Пароль двухэтапной проверки",pass);
    button("Подтвердить",()->{String s=consume(v);run(()->client.password(s));});break;
   }
   case "email":{
    EditText v=field("Почта для проверки Telegram",txt|InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
    button("Подтвердить адрес",()->{String s=consume(v);run(()->client.email(s));});break;
   }
   case "email-code":{
    EditText v=field("Код из почты",InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_VARIATION_PASSWORD);
    button("Подтвердить код",()->{String s=consume(v);run(()->client.emailCode(s));});break;
   }
   case "other-device":text("Telegram запросил подтверждение на другом устройстве. Проверь официальный клиент выделенного аккаунта.",15);break;
   case "registration":text("Для диска нужен уже зарегистрированный пользовательский аккаунт, не новый номер.",15);break;
   case "ready":{
    if(client.group()==0){
     long pending=client.pendingGroup();
     if(pending>0){
      text("Группа уже создана. ID: "+pending,15);
      button("Завершить настройку группы",()->run(()->client.createOrFinishGroup(null)));
     }else if(pending==0){
      text("Создайте новую приватную группу с темами или привяжите уже существующую.",15);
      EditText name=field("Название новой группы",txt);name.setText("Tele2Drive");
      button("Создать приватную группу",()->{String title=name.getText().toString();run(()->client.createOrFinishGroup(title));});
     }else{
      text("Неясно, создалась ли группа. Проверьте чаты Telegram и введите её ID ниже.",15);
     }
     EditText v=field("ID той же закрытой группы, что и в Tele2Drive",InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_SIGNED);
     button("Проверить и привязать группу",()->{String s=consume(v);run(()->client.bind(TelegramModel.group(s)));});
    }else{
     text("Привязан один Telegram-диск. При синхронизации читаются метаданные; вложения не скачиваются автоматически.",15);
     button("Открыть в панели",()->{setResult(RESULT_OK,new Intent().setData(TelegramProvider.tree(this,client.group())));finish();});
     button("Обновить метаданные",()->source.sync(()->{if(!isDestroyed())update();}));
     TextView cache=label(14,MUTED);put(cache,10,2);
     client.work.execute(()->{try{long bytes=source.previews().usageBytes();runOnUiThread(()->{if(!isDestroyed())cache.setText(String.format(Locale.ROOT,"Кэш превью: %.1f МиБ (общий бюджет до 256 МиБ)",bytes/1048576.0));});}catch(IOException ignored){}});
     button("Очистить кэш превью",()->run(()->{
      long left=source.previews().clear();runOnUiThread(()->{if(!isDestroyed())cache.setText(String.format(Locale.ROOT,"Кэш превью: %.1f МиБ (открытые файлы сохранены)",left/1048576.0));});
     }));
    }break;
   }
   default:text("Ожидаю состояние Telegram. В режиме ошибки открой источник заново после проверки сети.",15);
  }
  status=label(14,MUTED);put(status,12,2);update();
  button("Назад",this::finish);
 }
}
