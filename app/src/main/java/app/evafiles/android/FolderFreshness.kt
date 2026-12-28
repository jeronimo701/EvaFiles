package app.evafiles.android

import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes

internal data class FreshnessNode<T>(val reference:T,val directory:Boolean,val modified:Long?)
internal data class FreshnessResult(val modified:Long?,val complete:Boolean)

private class FreshnessLimit : RuntimeException()

/** Only metadata, breadth-first, bounded, no writes and no symlink traversal in the local reader. */
internal fun <T> effectiveFolderTime(
    root:T, own:Long?, maxEntries:Int, maxFolders:Int, expired:()->Boolean,
    children:(T,Int)->List<FreshnessNode<T>>
):FreshnessResult{
    var best=own?.takeIf{it>0L}
    var entries=maxEntries
    var folders=maxFolders
    val pending=ArrayDeque<T>()
    val visited=HashSet<T>()
    pending.add(root)
    var complete=true
    while(pending.isNotEmpty()){
        if(expired()||entries<=0||folders<=0){complete=false;break}
        val at=pending.removeFirst()
        if(!visited.add(at))continue
        folders--
        val childrenHere=try{children(at,entries+1)}
          catch(_:FreshnessLimit){complete=false;break}
          catch(_:IOException){complete=false;continue}
          catch(_:SecurityException){complete=false;continue}
          catch(_:IllegalArgumentException){complete=false;continue}
        if(childrenHere.size>entries)complete=false
        for(node in childrenHere.take(entries)){
            val time=node.modified?.takeIf{it>0L}
            if(time!=null && time>(best?:0L))best=time
            if(node.directory&&node.reference !in visited)pending.add(node.reference)
            entries--
        }
    }
    return FreshnessResult(best,complete)
}

internal fun localFreshnessChildren(
    folder:Path,take:Int,allowed:(Path)->Boolean,expired:()->Boolean
):List<FreshnessNode<Path>>{
    if(expired() || !allowed(folder)) throw FreshnessLimit()
    val stat=Files.readAttributes(folder,BasicFileAttributes::class.java,LinkOption.NOFOLLOW_LINKS)
    if(!stat.isDirectory||folder.toFile().canonicalFile.toPath()!=folder.toAbsolutePath())return emptyList()
    return Files.newDirectoryStream(folder).use{children->
        buildList{
            for(child in children){
                if(size>=take || expired())break
                if(!allowed(child))continue
                val attrs=try{Files.readAttributes(child,BasicFileAttributes::class.java,LinkOption.NOFOLLOW_LINKS)}
                    catch(_:IOException){continue}
                    catch(_:SecurityException){continue}
                if(attrs.isDirectory||attrs.isRegularFile)
                    add(FreshnessNode(child,attrs.isDirectory,attrs.lastModifiedTime().toMillis()))
            }
        }
    }.also{if(expired()&&it.isEmpty())throw FreshnessLimit()}
}
