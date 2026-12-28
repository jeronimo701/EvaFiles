package app.evafiles.android

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings

internal fun installPermissionIntent(context:Context)=
    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.fromParts("package",context.packageName,null))

@Suppress("DEPRECATION")
internal fun installerIntent(viewer:Intent):Intent {
    val uri=requireNotNull(viewer.data)
    require(uri.scheme=="content")
    require(viewer.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION!=0)
    // System owns package/signature validation, confirmation and installation.
    // Never use INSTALL_PACKAGES, EXTRA_NOT_UNKNOWN_SOURCE, write/prefix grants or a custom session.
    return Intent(Intent.ACTION_INSTALL_PACKAGE).setDataAndType(uri,APK_MIME)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).also { it.clipData=ClipData.newRawUri(viewer.clipData?.description?.label ?: "APK",uri) }
}

internal fun installerViewFallback(viewer:Intent):Intent = installerIntent(viewer).setAction(Intent.ACTION_VIEW)
