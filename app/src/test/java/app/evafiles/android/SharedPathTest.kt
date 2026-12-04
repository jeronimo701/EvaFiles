package app.evafiles.android
import org.junit.Assert.*
import org.junit.Test

class SharedPathTest {
    private val roots=listOf("/storage/emulated/0", "/storage/271A-2D2A")
    @Test fun sharedAndRemovableAllowed() {
        assertTrue(permittedSharedPath("/storage/emulated/0",roots))
        assertTrue(permittedSharedPath("/storage/emulated/0/Download/test.txt",roots))
        assertTrue(permittedSharedPath("/storage/271A-2D2A/photo.jpg",roots))
        assertTrue(permittedSharedPath("/storage/emulated/0/Android/media/app/image.jpg",roots))
    }
    @Test fun rejectsPrivatePathsAndPrefixImpostors() {
        assertFalse(permittedSharedPath("/system/build.prop",roots))
        assertFalse(permittedSharedPath("/storage/emulated/01/note.txt",roots))
        assertFalse(permittedSharedPath("/storage/emulated/0/Android/data/app",roots))
        assertFalse(permittedSharedPath("/storage/emulated/0/android/OBB/app",roots))
    }
}
