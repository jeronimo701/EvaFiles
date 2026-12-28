#define _GNU_SOURCE
#include <jni.h>
#include <dirent.h>
#include <errno.h>
#include <fcntl.h>
#include <string.h>
#include <sys/stat.h>
#include <unistd.h>

static int directory(const struct stat *s,jlong dev,jlong ino) {
    return S_ISDIR(s->st_mode) && (jlong)s->st_dev==dev && (jlong)s->st_ino==ino;
}

static int marker(const struct stat *s,jlong dev,jlong ino) {
    return S_ISREG(s->st_mode) && s->st_size==0 && s->st_nlink==1 &&
           (jlong)s->st_dev==dev && (jlong)s->st_ino==ino;
}

JNIEXPORT jint JNICALL
Java_app_evafiles_android_UsbUnmountNative_emptyAt(JNIEnv *env,jclass ignored,
        jint parent,jstring child,jlong dev,jlong ino,jlong mdev,jlong mino,jboolean has_marker) {
    (void)ignored;
    if(parent<0 || !child) return 0;
    const char *name=(*env)->GetStringUTFChars(env,child,NULL);
    if(!name) return 0;
    int result=0,opened=-1,marker_fd=-1, count=0;
    DIR *dir=NULL;
    struct stat s;
    if(!name[0] || name[strspn(name,"abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ")]) goto done;
    opened=openat(parent,name,O_RDONLY|O_NOFOLLOW|O_DIRECTORY|O_CLOEXEC);
    if(opened<0 || fstat(opened,&s)!=0 || !directory(&s,dev,ino)) goto done;
    dir=fdopendir(opened);
    if(!dir) goto done;
    opened=-1;
    const int fd=dirfd(dir);
    if(has_marker){
        marker_fd=openat(fd,".nomedia",O_RDONLY|O_NONBLOCK|O_NOFOLLOW|O_CLOEXEC);
        if(marker_fd<0 || fstat(marker_fd,&s)!=0 || !marker(&s,mdev,mino)) goto done;
    }
    for(;;){
        errno=0;
        const struct dirent *e=readdir(dir);
        if(!e){if(errno!=0) goto done;break;}
        if(!strcmp(e->d_name,".") || !strcmp(e->d_name,"..")) continue;
        if(!has_marker || ++count!=1 || strcmp(e->d_name,".nomedia")) goto done;
    }
    if(has_marker && count!=1) goto done;
    if(fstatat(parent,name,&s,AT_SYMLINK_NOFOLLOW)!=0 || !directory(&s,dev,ino)) goto done;
    if(has_marker){
        if(fstat(marker_fd,&s)!=0 || !marker(&s,mdev,mino) ||
           fstatat(fd,".nomedia",&s,AT_SYMLINK_NOFOLLOW)!=0 || !marker(&s,mdev,mino)) goto done;
        /* POSIX has no conditional inode unlink. The checked name is confined to the held fd. */
        if(unlinkat(fd,".nomedia",0)!=0) goto done;
        result=2;
    }
    if(fstatat(parent,name,&s,AT_SYMLINK_NOFOLLOW)==0 && directory(&s,dev,ino) &&
       unlinkat(parent,name,AT_REMOVEDIR)==0) result=1;
done:
    if(marker_fd>=0) close(marker_fd);
    if(dir) closedir(dir);
    else if(opened>=0) close(opened);
    (*env)->ReleaseStringUTFChars(env,child,name);
    return result;
}

static int exact_listing(int fd, const char *first, const char *second) {
    int copy=openat(fd,".",O_RDONLY|O_CLOEXEC|O_DIRECTORY);
    if(copy<0) return 0;
    DIR *d=fdopendir(copy);
    if(!d){close(copy);return 0;}
    int a=0,b=0,ok=1;
    for(;;){
        errno=0;
        const struct dirent *e=readdir(d);
        if(!e){if(errno) ok=0;break;}
        if(!strcmp(e->d_name,".") || !strcmp(e->d_name,"..")) continue;
        if(!strcmp(e->d_name,first)) ++a;
        else if(second && !strcmp(e->d_name,second)) ++b;
        else {ok=0;break;}
    }
    closedir(d);
    return ok && a==1 && b==(second!=NULL);
}

static int regular(const struct stat *st, off_t bytes, dev_t dev){
    return S_ISREG(st->st_mode) && st->st_size==bytes && st->st_nlink==1 && st->st_dev==dev;
}

static int media_uuid(int fd){
    unsigned char buf[36];
    if(pread(fd,buf,sizeof buf,0)!=36) return 0;
    for(int i=0;i<36;i++){
        unsigned char c=buf[i];
        if(i==8||i==13||i==18||i==23){if(c!='-') return 0;}
        else if(!((c>='0'&&c<='9')||(c>='a'&&c<='f')||(c>='A'&&c<='F'))) return 0;
    }
    return 1;
}

static int exact_link(int fd,const char *name,int file,struct stat *saved,off_t bytes){
    struct stat live,opened;
    if(fstatat(fd,name,&live,AT_SYMLINK_NOFOLLOW)||fstat(file,&opened)) return 0;
    if(bytes<0) return directory(&live,(jlong)saved->st_dev,(jlong)saved->st_ino) &&
        directory(&opened,(jlong)saved->st_dev,(jlong)saved->st_ino);
    return regular(&live,bytes,saved->st_dev)&&regular(&opened,bytes,saved->st_dev) &&
        live.st_ino==saved->st_ino&&opened.st_ino==saved->st_ino;
}

JNIEXPORT jlongArray JNICALL
Java_app_evafiles_android_UsbUnmountNative_thumbnailAt(JNIEnv *env,jclass ignore,
        jint parent,jstring child,jlong dev,jlong ino,jlongArray expected) {
    (void)ignore;
    if(!child||parent<0) return NULL;
    const char *name=(*env)->GetStringUTFChars(env,child,NULL);
    if(!name) return NULL;
    int top=-1,thumb=-1,uuid=-1,nomedia=-1,progress=0;
    const int dir_flags=O_RDONLY|O_CLOEXEC|O_NOFOLLOW|O_DIRECTORY;
    const int file_flags=O_RDONLY|O_CLOEXEC|O_NOFOLLOW|O_NONBLOCK;
    struct stat tp,th,uu,nm;
    jlong ids[6],old[6];
    jlongArray answer=NULL;
    if(!name[0]||name[strspn(name,"abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ")]||!strcasecmp(name,"Android")) goto done;
    top=openat(parent,name,dir_flags);
    if(top<0||fstat(top,&tp)||!directory(&tp,dev,ino)) goto done;
    thumb=openat(top,".thumbnails",dir_flags);
    if(thumb<0||fstat(thumb,&th)||th.st_dev!=tp.st_dev||!S_ISDIR(th.st_mode)) goto done;
    uuid=openat(thumb,".database_uuid",file_flags);
    nomedia=openat(thumb,".nomedia",file_flags);
    if(uuid<0||nomedia<0||fstat(uuid,&uu)||fstat(nomedia,&nm) ||
       !regular(&uu,36,th.st_dev)||!regular(&nm,0,th.st_dev)||!media_uuid(uuid)) goto done;
    if(!exact_listing(top,".thumbnails",NULL)||!exact_listing(thumb,".database_uuid",".nomedia")) goto done;
    ids[0]=th.st_dev;ids[1]=th.st_ino;ids[2]=uu.st_dev;ids[3]=uu.st_ino;ids[4]=nm.st_dev;ids[5]=nm.st_ino;
    if(!expected){answer=(*env)->NewLongArray(env,6);if(answer)(*env)->SetLongArrayRegion(env,answer,0,6,ids);goto done;}
    if((*env)->GetArrayLength(env,expected)!=6) goto done;
    (*env)->GetLongArrayRegion(env,expected,0,6,old);
    if((*env)->ExceptionCheck(env)||memcmp(ids,old,sizeof ids)) goto done;
    if(!exact_link(parent,name,top,&tp,-1)||!exact_link(top,".thumbnails",thumb,&th,-1)||
       !exact_link(thumb,".database_uuid",uuid,&uu,36)||!exact_link(thumb,".nomedia",nomedia,&nm,0)||!media_uuid(uuid)) goto done;
    if(unlinkat(thumb,".database_uuid",0)) goto done;
    progress|=4;
    if(!exact_link(top,".thumbnails",thumb,&th,-1)||!exact_link(thumb,".nomedia",nomedia,&nm,0)||
       unlinkat(thumb,".nomedia",0)) goto done;
    progress|=8;
    if(!exact_link(top,".thumbnails",thumb,&th,-1)||unlinkat(top,".thumbnails",AT_REMOVEDIR)) goto done;
    progress|=16;
    if(exact_link(parent,name,top,&tp,-1)&&!unlinkat(parent,name,AT_REMOVEDIR)) progress=1;
done:
    if(nomedia>=0) close(nomedia);if(uuid>=0) close(uuid);
    if(thumb>=0) close(thumb);if(top>=0) close(top);
    (*env)->ReleaseStringUTFChars(env,child,name);
    if(expected && !(*env)->ExceptionCheck(env)){
        jlong status=progress;
        answer=(*env)->NewLongArray(env,1);
        if(answer)(*env)->SetLongArrayRegion(env,answer,0,1,&status);
    }
    return answer;
}
JNIEXPORT jboolean JNICALL
Java_app_evafiles_android_UsbUnmountNative_smallUnlink(JNIEnv *env,jclass ignore,
        jint parent,jbyteArray child,jlong dev,jlong ino,jboolean is_dir,jlong size,jlong modified,jlong mnanos,jlong changed,jlong cnanos,jboolean system_approved) {
    (void)ignore;
    if(!child||parent<0) return JNI_FALSE;
    jsize len=(*env)->GetArrayLength(env,child);
    if(len<1||len>255) return JNI_FALSE;
    char name[256];
    (*env)->GetByteArrayRegion(env,child,0,len,(jbyte*)name);
    if((*env)->ExceptionCheck(env)) return JNI_FALSE;
    if(memchr(name,0,len)||memchr(name,'/',len)||memchr(name,'\\',len)) return JNI_FALSE;
    name[len]=0;
    if(!strcmp(name,".")||!strcmp(name,"..")) return JNI_FALSE;
    if(!system_approved && (!strcasecmp(name,"Android")||!strcasecmp(name,".android_secure")||
       !strcasecmp(name,"$RECYCLE.BIN")||!strcasecmp(name,"System Volume Information")||
       !strcasecmp(name,".EvaFilesTrash")||!strcasecmp(name,".trash")||!strcasecmp(name,".trashes")||
       !strcasecmp(name,"lost.dir")||!strcasecmp(name,"lost+found")||
       !strcasecmp(name,"recycler")||!strcasecmp(name,"recycled"))) return JNI_FALSE;
    struct stat s;
    if(fstatat(parent,name,&s,AT_SYMLINK_NOFOLLOW)) return JNI_FALSE;
    if(is_dir){
        if(!directory(&s,dev,ino))return JNI_FALSE;
    }else if(!regular(&s,(off_t)size,(dev_t)dev)||(jlong)s.st_ino!=ino||
             (jlong)s.st_mtime!=modified||(jlong)s.st_mtim.tv_nsec!=mnanos||(jlong)s.st_ctime!=changed||(jlong)s.st_ctim.tv_nsec!=cnanos) return JNI_FALSE;
    return unlinkat(parent,name,is_dir?AT_REMOVEDIR:0)==0 ? JNI_TRUE : JNI_FALSE;
}