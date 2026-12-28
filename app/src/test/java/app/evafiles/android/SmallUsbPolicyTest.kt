package app.evafiles.android
import org.junit.Assert.*
import org.junit.Test
class SmallUsbPolicyTest {
 @Test fun thresholdsAndCumulativeLogicalBytes(){
    assertEquals(16384L,SmallUsbPolicy.limit(16))
    assertEquals(32768L,SmallUsbPolicy.limit(32))
    assertEquals(65536L,SmallUsbPolicy.limit(64))
    assertNull(SmallUsbPolicy.limit(0))
    assertNull(SmallUsbPolicy.limit(128))
    assertEquals(16384L,SmallUsbPolicy.boundedBytes(12000,4384,16384))
    assertNull(SmallUsbPolicy.boundedBytes(12000,4385,16384))
    assertNull(SmallUsbPolicy.boundedBytes(0,-1,16384))
    assertEquals(0L,SmallUsbPolicy.boundedBytes(0,0,16384))
 }
 @Test fun cutoffOnlyControlsAutomaticSelection(){
    assertTrue(SmallUsbPolicy.autoCheck(16384,16384,true,false))
    assertFalse(SmallUsbPolicy.autoCheck(16385,16384,true,false))
    assertFalse(SmallUsbPolicy.autoCheck(1,16384,true,true))
    assertFalse(SmallUsbPolicy.autoCheck(1,16384,false,false))
    assertTrue(SmallUsbPolicy.autoCheck(16385,32768,true,false))
 }
 @Test fun unsafeOrProtectedComponentsRejected(){
    assertTrue(SmallUsbPolicy.protectedName("ANDROID"))
    assertTrue(SmallUsbPolicy.protectedName("\$RECYCLE.BIN"))
    assertTrue(SmallUsbPolicy.protectedName(".EvaFilesTrash"))
    assertFalse(SmallUsbPolicy.protectedName("Honor media"))
    assertNotNull(SmallUsbPolicy.component("Служебная папка — 📷"))
    listOf("",".","..","a/b","a\\b","a\u0000", "a\uFFFD", "x".repeat(256)).forEach{assertNull(SmallUsbPolicy.component(it))}
 }
}