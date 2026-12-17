package app.evafiles.android.telegram;
import java.io.*;
import java.nio.channels.*;
import java.nio.file.*;
import java.util.*;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

public final class TelegramPreviewCache implements Closeable {
 public static final long MAX_BYTES=256L<<20, MAX_ITEM_BYTES=128L<<20;
 public interface Writer { void write(OutputStream out) throws IOException; }
 private final long budgetBytes; private final Path dir; private final FileChannel channel; private final FileLock lock;
 private final Map<String,Integer> leases=new HashMap<>();
 private final Set<String> active=new HashSet<>(); private long reserved; private boolean closing,closed;
 public TelegramPreviewCache(File directory) throws IOException { this(directory,MAX_BYTES); }
 public TelegramPreviewCache(File directory,long budgetBytes) throws IOException {
  if(budgetBytes<=0||budgetBytes>MAX_BYTES)throw new IllegalArgumentException("Invalid preview budget");this.budgetBytes=budgetBytes;
  dir=directory.toPath().toAbsolutePath().normalize();Files.createDirectories(dir);
  if(!Files.isDirectory(dir,NOFOLLOW_LINKS))throw new IOException("Invalid cache directory");
  Path lp=dir.resolve(".preview.lock");channel=FileChannel.open(lp,StandardOpenOption.CREATE,StandardOpenOption.WRITE,NOFOLLOW_LINKS);
  FileLock got;
  try{got=channel.tryLock();if(got==null)throw new IOException("Cache locked");}
  catch(IOException|RuntimeException ex){channel.close();throw new IOException("Cache locked",ex);}
  lock=got;
  try{for(Path p:entries()){if(stage(p)||!Files.isRegularFile(p,NOFOLLOW_LINKS)||Files.size(p)>MAX_ITEM_BYTES)Files.delete(p);}
   evict(0);
  }catch(IOException|RuntimeException ex){try{close();}catch(IOException ignored){}throw ex;}
 }
 private static boolean stage(Path p){return p.getFileName().toString().endsWith(".part");}
 private List<Path> entries() throws IOException{
  List<Path> files=new ArrayList<>();try(DirectoryStream<Path> ds=Files.newDirectoryStream(dir)){
   for(Path p:ds)if(p.getFileName().toString().matches("g-?[0-9]+_m[0-9]+\\.(cache|part)"))files.add(p);
  }return files;
 }
 private long committed() throws IOException{
  long n=0;for(Path p:entries())if(!stage(p)){if(!Files.isRegularFile(p,NOFOLLOW_LINKS))throw new IOException("Invalid cache entry");n=Math.addExact(n,Files.size(p));}return n;
 }
 public synchronized long usageBytes() throws IOException{
  requireOpen();long n=committed();
  for(Path p:entries())if(stage(p)&&Files.isRegularFile(p,NOFOLLOW_LINKS))n=Math.addExact(n,Files.size(p));
  return n;
 }
 private void requireOpen() throws IOException {if(closing)throw new IOException("Cache closed");}
 private void evict(long needed) throws IOException{
  long used=committed();if(used+reserved+needed<=budgetBytes)return;
  TreeMap<Long,List<Path>> byAge=new TreeMap<>();
  for(Path p:entries())if(!stage(p)&&!leases.containsKey(p.getFileName().toString()))byAge.computeIfAbsent(Files.getLastModifiedTime(p,NOFOLLOW_LINKS).toMillis(),k->new ArrayList<>()).add(p);
  for(List<Path> list:byAge.values())for(Path p:list){long len=Files.size(p);Files.delete(p);used-=len;if(used+reserved+needed<=budgetBytes)return;}
  throw new IOException("Cache full; close previews and try again");
 }
 public synchronized long clear() throws IOException{
  requireOpen();for(Path p:entries())if(!stage(p)&&!leases.containsKey(p.getFileName().toString()))Files.delete(p);
  return usageBytes();
 }
 public Lease acquire(long group,long message,long bytes,Writer writer) throws IOException{
  if(group==0||message<=0||bytes<0||bytes>Math.min(MAX_ITEM_BYTES,budgetBytes)||writer==null)throw new IOException("Use streaming or save to a selected folder");
  String key="g"+group+"_m"+message+".cache";Path target=dir.resolve(key),tmp=dir.resolve(key.replace(".cache",".part"));
  synchronized(this){
   requireOpen();
   if(Files.exists(target,NOFOLLOW_LINKS)){
    if(!Files.isRegularFile(target,NOFOLLOW_LINKS)||Files.size(target)!=bytes)throw new IOException("Cached source changed");
    return lease(key,target);
   }
   if(active.contains(key)||active.size()>=4)throw new IOException("Preview already being prepared or busy");
   evict(bytes);reserved+=bytes;active.add(key);
  }
  boolean created=false;
  try{
   try(OutputStream out=Files.newOutputStream(tmp,StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE,NOFOLLOW_LINKS)){
    created=true;
    class Bounded extends OutputStream{
     long left=bytes;
     public synchronized void write(int b)throws IOException{if(left<1)throw new IOException("Preview size mismatch");left--;out.write(b);}
     public synchronized void write(byte[] b,int o,int n)throws IOException{if(n<0||n>left)throw new IOException("Preview size mismatch");left-=n;out.write(b,o,n);}
    }
    Bounded guarded=new Bounded();writer.write(guarded);if(guarded.left!=0)throw new IOException("Preview truncated");
   }
   synchronized(this){requireOpen();Files.move(tmp,target,StandardCopyOption.ATOMIC_MOVE);created=false;return lease(key,target);}
  }finally{
   synchronized(this){try{if(created)Files.deleteIfExists(tmp);}finally{if(!Files.exists(tmp,NOFOLLOW_LINKS))reserved-=bytes;active.remove(key);settle();}}
  }
 }
 private Lease lease(String key,Path target)throws IOException{
  Files.setLastModifiedTime(target,java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis()));
  leases.put(key,leases.getOrDefault(key,0)+1);return new Lease(key,target.toFile());
 }
 public final class Lease implements Closeable{
  private final String key;private final File file;private boolean done;
  private Lease(String key,File file){this.key=key;this.file=file;}
  public File file(){return file;}
  public void close() throws IOException{synchronized(TelegramPreviewCache.this){if(done)return;done=true;int refs=leases.getOrDefault(key,0);if(refs<=1)leases.remove(key);else leases.put(key,refs-1);settle();}}
 }
 private void settle()throws IOException{if(closing&&!closed&&active.isEmpty()&&leases.isEmpty()){closed=true;try{lock.release();}finally{channel.close();}}}
 @Override public synchronized void close() throws IOException{closing=true;settle();}
}
