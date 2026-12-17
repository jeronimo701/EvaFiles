package app.evafiles.android.telegram;

import android.content.*;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.*;
import android.os.storage.StorageManager;
import android.provider.DocumentsContract;
import android.provider.DocumentsProvider;
import android.system.ErrnoException;
import android.system.OsConstants;
import android.util.Base64;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Semaphore;

public final class TelegramProvider extends DocumentsProvider {
 private static final String[] COLUMNS={DocumentsContract.Document.COLUMN_DOCUMENT_ID,DocumentsContract.Document.COLUMN_DISPLAY_NAME,DocumentsContract.Document.COLUMN_MIME_TYPE,DocumentsContract.Document.COLUMN_SIZE,DocumentsContract.Document.COLUMN_LAST_MODIFIED,DocumentsContract.Document.COLUMN_FLAGS};
 private final Semaphore opens=new Semaphore(4);
 private Handler worker; private Handler main;
 @Override public boolean onCreate(){
  HandlerThread io=new HandlerThread("Telegram-file-ranges");io.start();worker=new Handler(io.getLooper());main=new Handler(Looper.getMainLooper());return true;
 }
 private TelegramSource source(){return TelegramSource.get(getContext());}
 public static String authority(Context c){return c.getPackageName()+".telegram";}
 public static boolean owns(Context c,Uri u){return u!=null&&"content".equals(u.getScheme())&&authority(c).equals(u.getAuthority());}
 public static Uri linkedTree(Context c){
  long group=new TelegramCredentials(c).group();
  return group>0?tree(c,group):null;
 }
 public static Uri tree(Context c,long g){return DocumentsContract.buildTreeDocumentUri(authority(c),encode("d",g,"/"));}
 public static Intent view(Context c,Uri original,String name,String mime)throws IOException{
  String doc=DocumentsContract.getDocumentId(original);
  if(!doc.startsWith("f:"))throw new IOException("Это не файл Telegram.");
  String[] id=doc.split(":",3);long group=TelegramModel.group(id[1]);
  Uri u=DocumentsContract.buildDocumentUri(authority(c),encode("p",group,decode(id[2])));
  Intent i=new Intent(Intent.ACTION_VIEW).setDataAndType(u,mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);i.setClipData(ClipData.newRawUri(name,u));return i;
 }
 // Called explicitly by our Activity before handing a bounded non-streaming preview to a viewer.
 public static void preparePreview(Context context,Uri preview,java.util.function.LongConsumer progress)throws IOException{
  TelegramSource source=TelegramSource.get(context);
  TelegramCatalog c=source.data();
  Ref r=ref(c,DocumentsContract.getDocumentId(preview));
  if(!r.preview||r.e==null)throw new FileNotFoundException("Не файл Telegram.");
  if(r.e.size<=0||r.e.mime.startsWith("video/")||r.e.pieces.size()!=1)return;
  if(r.e.size>TelegramPreviewCache.MAX_ITEM_BYTES)throw new IOException("Большой файл. Скопируйте его в локальную папку.");
  source.client.verified(c.group);
  TelegramSource.Payload stream=source.new Payload(c.group,r.e);
  try(TelegramPreviewCache.Lease lease=source.previews().acquire(c.group,r.e.pieces.get(0).msg,r.e.size,out->stream.copy(out,progress))){
   progress.accept(r.e.size);
  }finally{stream.close();}
 }
 private static String encode(String kind,long g,String path){return kind+":"+g+":"+Base64.encodeToString(path.getBytes(StandardCharsets.UTF_8),Base64.NO_WRAP|Base64.NO_PADDING|Base64.URL_SAFE);}
 private static String decode(String s){if(s.length()>1800)throw new IllegalArgumentException();return new String(Base64.decode(s,Base64.NO_WRAP|Base64.NO_PADDING|Base64.URL_SAFE),StandardCharsets.UTF_8);}
 private static Ref ref(TelegramCatalog c,String document)throws FileNotFoundException{
  try{
   String[] p=document.split(":",3);if(p.length!=3||p[0].length()!=1||TelegramModel.group(p[1])!=c.group)throw new IllegalArgumentException();
   String key=decode(p[2]);if(!encode(p[0],c.group,key).equals(document))throw new IllegalArgumentException();
   if("d".equals(p[0])){
    if(!key.equals("/")&&!c.subdirectories(TelegramCatalog.parent(key)).contains(key))throw new IllegalArgumentException();
    return new Ref(key,null,false);
   }
   if(!"f".equals(p[0])&&!"p".equals(p[0]))throw new IllegalArgumentException();
   TelegramCatalog.Entry e=c.item(key);if(e==null)throw new IllegalArgumentException();
   return new Ref(null,e,"p".equals(p[0]));
  }catch(IllegalArgumentException e){throw new FileNotFoundException("Файл не принадлежит выбранной группе Telegram.");}
 }
 private static final class Ref{final String folder;final TelegramCatalog.Entry e;final boolean preview;Ref(String d,TelegramCatalog.Entry x,boolean p){folder=d;e=x;preview=p;}}
 @Override public Cursor queryRoots(String[] columns){
  // Do not add an ambient root to third-party file pickers. EvaFiles opens the explicit bound tree itself.
  return new MatrixCursor(columns==null?new String[]{DocumentsContract.Root.COLUMN_ROOT_ID,DocumentsContract.Root.COLUMN_TITLE,DocumentsContract.Root.COLUMN_DOCUMENT_ID}:columns);
 }
 @Override public Cursor queryDocument(String document,String[] columns)throws FileNotFoundException{
  TelegramCatalog c=catalog();Ref r=ref(c,document);MatrixCursor out=new MatrixCursor(columns==null?COLUMNS:columns,1);
  if(r.e==null)add(out,document,label(r.folder),DocumentsContract.Document.MIME_TYPE_DIR,null,null);
  else add(out,document,r.e.name,r.e.mime,r.e.size,r.e.modified);return out;
 }
 @Override public Cursor queryChildDocuments(String parent,String[] columns,String sort)throws FileNotFoundException{
  TelegramCatalog c=catalog();Ref r=ref(c,parent);
  if(r.folder==null)throw new FileNotFoundException("Это не папка Telegram.");
  MatrixCursor out=new MatrixCursor(columns==null?COLUMNS:columns);
  for(String p:c.subdirectories(r.folder))add(out,encode("d",c.group,p),label(p),DocumentsContract.Document.MIME_TYPE_DIR,null,null);
  for(TelegramCatalog.Entry e:c.children(r.folder))add(out,encode("f",c.group,e.key),e.name,e.mime,e.size,e.modified);
  return out;
 }
 @Override public boolean isChildDocument(String parent,String doc){
  try{
   TelegramCatalog c=catalog();Ref root=ref(c,parent),child=ref(c,doc);
   if(root.folder==null||child.preview)return false;
   String target=child.folder!=null?child.folder:child.e.folder;
   return "/".equals(root.folder)?!parent.equals(doc):((!parent.equals(doc)&&target.equals(root.folder))||target.startsWith(root.folder+"/"));
  }catch(FileNotFoundException e){return false;}
 }
 private TelegramCatalog catalog()throws FileNotFoundException{try{return source().data();}catch(IOException e){throw new FileNotFoundException(e.getMessage());}}
 private static String label(String path){return "/".equals(path)?"Telegram — личный диск":path.substring(path.lastIndexOf('/')+1);}
 private static void add(MatrixCursor out,String id,String name,String mime,Long size,Long changed){
  String[] cols=out.getColumnNames();Object[] v=new Object[cols.length];
  for(int i=0;i<cols.length;i++)switch(cols[i]){
    case DocumentsContract.Document.COLUMN_DOCUMENT_ID:v[i]=id;break;
    case DocumentsContract.Document.COLUMN_DISPLAY_NAME:v[i]=name;break;
    case DocumentsContract.Document.COLUMN_MIME_TYPE:v[i]=mime;break;
    case DocumentsContract.Document.COLUMN_SIZE:v[i]=size;break;
    case DocumentsContract.Document.COLUMN_LAST_MODIFIED:v[i]=changed;break;
    case DocumentsContract.Document.COLUMN_FLAGS:v[i]=0;break;
  }out.addRow(v);
 }
 @Override public ParcelFileDescriptor openDocument(String doc,String mode,CancellationSignal cancel)throws FileNotFoundException{
  if(!"r".equals(mode))throw new FileNotFoundException("Этот источник Telegram доступен только для чтения.");
  if(cancel!=null)cancel.throwIfCanceled();
  TelegramCatalog c=catalog();Ref r=ref(c,doc);
  if(r.e==null)throw new FileNotFoundException("Это папка Telegram.");
  if(r.preview&&!r.e.mime.startsWith("video/")&&r.e.size>TelegramPreviewCache.MAX_ITEM_BYTES)
     throw new FileNotFoundException("Большой файл: скопируй в выбранную папку другой панели.");
  if(!opens.tryAcquire())throw new FileNotFoundException("Закрой лишние просмотры Telegram.");
  TelegramSource tmp=source();
  TelegramSource.Payload stream=tmp.new Payload(c.group,r.e);
  boolean granted=false;
  try{
   if(r.preview&&r.e.size>0&&!r.e.mime.startsWith("video/")&&r.e.pieces.size()==1){
    // Verify current group before returning cached bytes.
    tmp.client.verified(c.group);
    TelegramPreviewCache.Lease lease=tmp.previews().acquire(c.group,r.e.pieces.get(0).msg,r.e.size,stream::copy);
    stream.close();
    try{ParcelFileDescriptor f=ParcelFileDescriptor.open(lease.file(),ParcelFileDescriptor.MODE_READ_ONLY,main,e->{try{lease.close();}catch(IOException ignored){}finally{opens.release();}});
      granted=true;return f;
    }catch(IOException e){lease.close();throw e;}
   }
   StorageManager storage=(StorageManager)getContext().getSystemService(Context.STORAGE_SERVICE);
   ParcelFileDescriptor f=storage.openProxyFileDescriptor(ParcelFileDescriptor.MODE_READ_ONLY,new ProxyFileDescriptorCallback(){
     @Override public long onGetSize(){return r.e.size;}
     @Override public int onRead(long offset,int n,byte[] dest)throws ErrnoException{
      if(cancel!=null&&cancel.isCanceled())throw new ErrnoException("read",OsConstants.ECANCELED);
      try{return stream.read(offset,dest,0,Math.min(n,dest.length));}catch(IOException e){throw new ErrnoException("read",OsConstants.EIO);}
     }
     @Override public void onRelease(){stream.close();opens.release();}
   },worker);
   granted=true;return f;
  }catch(IOException e){throw new FileNotFoundException("Не удалось открыть файл Telegram. Проверь подключение и доступ к группе.");}
  finally{if(!granted){stream.close();opens.release();}}
 }
}
