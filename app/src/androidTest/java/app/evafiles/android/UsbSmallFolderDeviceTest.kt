package app.evafiles.android

import android.net.Uri
import android.system.Os
import android.system.OsConstants
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class UsbSmallFolderDeviceTest {
 @Test fun cumulativeBoundsAndChangedContent() {
    val context=InstrumentationRegistry.getInstrumentation().targetContext
    val root=File(context.cacheDir,"usb-small-QA-${System.nanoTime()}").apply {check(mkdir())}
    val st=Os.lstat(root.path)
    val disk=UsbDisk(Uri.fromFile(root),"Synthetic QA","only-test",emptyList(),true,manual=true)
    val one=File(root,"Honor media").apply {check(mkdir())}
    val sub=File(one,"nested").apply {check(mkdir())}
    val file=File(sub,"проверка.bin").apply {writeBytes(ByteArray(12000))}
    File(one,"tail.bin").writeBytes(ByteArray(4384))
    val over=File(root,"Too large").apply {check(mkdir())}
    File(over,"large.bin").writeBytes(ByteArray(16385))
    val blocked=File(root,"Android").apply {check(mkdir())}
    File(blocked,"no.txt").writeText("protected")
    val plan=UsbSmallFolder.inspect(root,disk,st,16L*1024)
    assertEquals(16384L,plan.rows.single{it.name=="Honor media"}.bytes)
    assertEquals(2,plan.rows.single{it.name=="Honor media"}.count)
    assertTrue(plan.rows.single{it.name=="Too large"}.eligible)
    assertFalse(plan.rows.single{it.name=="Too large"}.autoChecked)
    assertTrue(plan.rows.single{it.name=="Android"}.eligible)
    assertTrue(plan.rows.single{it.name=="Android"}.system)
    assertFalse(plan.rows.single{it.name=="Android"}.autoChecked)
    file.writeBytes(ByteArray(12000){1})
    val rootFd=Os.open(root.path,OsConstants.O_RDONLY or OsConstants.O_NOFOLLOW,0)
    try {
       android.os.ParcelFileDescriptor.dup(rootFd).use {
          val result=UsbSmallFolder.delete(root,it.fd,plan,setOf("Honor media","Android"),false){true}
          assertEquals(setOf("Honor media","Android"),result.skipped.toSet())
          assertTrue(file.exists())
          val fresh=UsbSmallFolder.inspect(root,disk,st,16L*1024)
          val removed=UsbSmallFolder.delete(root,it.fd,fresh,setOf("Honor media","Android"),false){true}
          assertEquals(listOf("Honor media"),removed.removed)
          assertFalse(one.exists())
          assertTrue(File(blocked,"no.txt").exists())
          assertTrue(File(over,"large.bin").exists())
          val manual=UsbSmallFolder.inspect(root,disk,st,16L*1024)
          val confirmed=UsbSmallFolder.delete(root,it.fd,manual,setOf("Too large","Android"),true){true}
          assertEquals(setOf("Too large","Android"),confirmed.removed.toSet())
       }
    }finally{Os.close(rootFd);root.deleteRecursively()}
 }
}