package app.evafiles.android
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import org.junit.Assert.*
import org.junit.Test

class ApkInstallIntentDeviceTest {
    @Suppress("DEPRECATION")
    @Test fun systemInstallerReceivesOnlyOneReadOnlyContentUri() {
        val uri=Uri.parse("content://app.evafiles.android.shared/sample.apk")
        val viewer=Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/octet-stream")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION)
        viewer.clipData=ClipData.newRawUri("sample.apk",uri).also{it.addItem(ClipData.Item(Uri.parse("content://other/never")))}
        val intent=installerIntent(viewer)
        assertEquals(Intent.ACTION_INSTALL_PACKAGE,intent.action)
        assertEquals(uri,intent.data)
        assertEquals(APK_MIME,intent.type)
        assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION,intent.flags)
        assertEquals(1,intent.clipData!!.itemCount)
        assertEquals(uri,intent.clipData!!.getItemAt(0).uri)
        assertEquals(Intent.ACTION_VIEW,installerViewFallback(viewer).action)
        assertNull(intent.extras)
    }

    @Test fun fileUriOrMissingReadGrantIsRejected() {
        for(viewer in listOf(Intent().setData(Uri.parse("file:///sdcard/a.apk")).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
            Intent().setData(Uri.parse("content://app.evafiles.android.shared/a.apk")))) {
            try { installerIntent(viewer); fail("Unsafe URI accepted") }catch(_:IllegalArgumentException){}
        }
    }
}
