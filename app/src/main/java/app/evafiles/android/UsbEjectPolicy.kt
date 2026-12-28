package app.evafiles.android

import java.io.File
import java.util.Locale

internal object UsbEjectPolicy {
    private val common = setOf("download", "downloads", "pictures", "movies", "music",
        "dcim", "documents", "podcasts", "audiobooks", "alarms", "notifications",
        "ringtones", "recordings", "sounds")
    private val systemUsbLabels = setOf("usb", "usb drive", "usb storage", "usb disk",
        "usb-накопитель", "usb накопитель", "usb-хранилище", "накопитель usb", "otg", "otg usb",
        "накопитель usb-otg", "usb-устройство", "usb устройство")

    fun diskLabel(label: String): Boolean =
        label.trim().lowercase(Locale.ROOT).replace('–', '-').replace('‑', '-') in systemUsbLabels

    // No public Android mapping from USB descriptors to individual VolumeInfo IDs.
    // Fail closed if not all of the mounted removable volumes can be positively recognized.
    fun associationIsUnambiguous(mounted: Int, recognized: Int, massStorageDevices: Int): Boolean =
        mounted > 0 && mounted == recognized && mounted == massStorageDevices

    fun directChild(root: File, name: String): File? {
        if (name!="Android" && name.lowercase(Locale.ROOT) !in common) return null
        val child = File(root, name)
        if (child.parentFile != root || child.canonicalFile != child.absoluteFile) return null
        return child
    }

    fun namedUsbLabel(label: String): Boolean {
        val text=label.trim().lowercase(Locale.ROOT).replace('‑','-').replace('–','-')
        return Regex("^(usb[- ](?:drive|storage|disk|диск|накопитель|хранилище)) .+$").matches(text)
            && !Regex("(^|[^a-z])(micro[- ]?sd|sd)([^a-z]|$)").containsMatchIn(text)
    }

    fun namedEligible(label: String, mounted: Int, bus: Int, uuid: String?) =
        namedUsbLabel(label) && mounted==1 && bus==1 && !uuid.isNullOrBlank()

    fun within(path: String, root: String): Boolean = path==root || path.startsWith(root+"/")

    fun canPlan(granted: Boolean, writable: Boolean, sameSelectedVolume: () -> Boolean): Boolean =
        granted && writable && sameSelectedVolume()

    fun protection(name: String): Boolean =
        name.equals("\$RECYCLE.BIN",true) || name.equals("System Volume Information",true) ||
        name.equals("Android",true) && name!="Android"

    fun thumbnailPattern(name: String, entries: Array<String>) = !name.equals("Android",true) && entries.size==1 && entries[0]==".thumbnails"

    fun eligibleContents(name: String, entries: Array<String>): Boolean =
        entries.isEmpty() || markerAllowed(name,entries)

    fun defaultChecked(name: String) = name=="Android"
    fun markerAllowed(name: String, entries: Array<String>) = !defaultChecked(name) && soleMarker(entries)
    fun soleMarker(entries: Array<String>) = entries.size == 1 && entries[0] == ".nomedia"

    fun empty(entries: Array<String>?): Boolean = entries != null && entries.isEmpty()
}