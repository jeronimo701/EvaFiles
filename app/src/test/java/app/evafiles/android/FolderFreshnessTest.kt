package app.evafiles.android

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Files
import java.nio.file.attribute.FileTime

class FolderFreshnessTest {
    @get:Rule val temp=TemporaryFolder()

    @Test fun modifyingNestedFileUpdatesFolderRankWithoutTouchingFolderTimestamp(){
        val parent=temp.newFolder("Parent").toPath().toRealPath()
        val a=Files.createDirectory(parent.resolve("A"))
        val child=Files.createDirectory(a.resolve("nested"))
        val data=Files.write(child.resolve("sheet.txt"),byteArrayOf(1))
        val other=Files.createDirectory(parent.resolve("B"))
        Files.setLastModifiedTime(a,FileTime.fromMillis(10_000))
        Files.setLastModifiedTime(child,FileTime.fromMillis(11_000))
        Files.setLastModifiedTime(other,FileTime.fromMillis(20_000))
        Files.setLastModifiedTime(data,FileTime.fromMillis(12_000))
        fun time(dir:java.nio.file.Path)=effectiveFolderTime(dir,Files.getLastModifiedTime(dir).toMillis(),100,20,{false}){
            node,take->localFreshnessChildren(node,take,{it.startsWith(parent)},{false})
        }
        fun order()=sortedFolderRows(listOf(a,other).map{
            PaneFile(it.fileName.toString(),it.fileName.toString(),true,contentsModifiedAt=time(it).modified)
        },FolderOrder.NEWEST).map{it.name}
        assertEquals(listOf("B","A"),order())
        Files.write(data,byteArrayOf(2,3))
        Files.setLastModifiedTime(data,FileTime.fromMillis(30_000))
        assertEquals(10000L,Files.getLastModifiedTime(a).toMillis())
        assertEquals(listOf("A","B"),order())
        assertTrue(time(a).complete)
    }

    @Test fun repeatProviderIdsCannotLoopAndCutoffRetainsKnownDate(){
        val reads=mutableListOf<String>()
        val r=effectiveFolderTime("root",3,100,2,{false}){at,_->
            reads.add(at)
            if(at=="root")listOf(FreshnessNode("root",true,10),FreshnessNode("other",true,20))
            else listOf(FreshnessNode("leaf",false,30),FreshnessNode("deep",true,50))
        }
        assertEquals(listOf("root","other"),reads)
        assertEquals(50L,r.modified)
        assertFalse(r.complete)
    }
}
