package io.github.openshooter3.usb

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbManager
import android.os.Build
import android.view.InputDevice

data class HidDescriptorSummary(
    val usagePages: List<Int>,
    val reportIds: List<Int>,
    val hasInput: Boolean,
    val hasOutput: Boolean,
    val hasFeature: Boolean
) {
    fun formatSummary(): String {
        val pages = if (usagePages.isEmpty()) "none" else usagePages.joinToString(",") { "0x%04X".format(it) }
        val rids = if (reportIds.isEmpty()) "none" else reportIds.joinToString(",") { "0x%02X".format(it) }
        val dirs = buildList {
            if (hasInput) add("IN")
            if (hasOutput) add("OUT")
            if (hasFeature) add("FEAT")
        }.joinToString("/").ifEmpty { "none" }
        return "UsagePages=[$pages] ReportIDs=[$rids] Items=[$dirs]"
    }
}

/**
 * Read-only USB & HID descriptor collector for onboarding new controller models safely.
 * Never sends vendor-specific writes or mode-switch commands.
 */
object UsbDescriptorDumper {
    fun readHidReportDescriptor(conn: UsbDeviceConnection, interfaceId: Int): ByteArray? {
        val buf = ByteArray(1024)
        val len = conn.controlTransfer(0x81, 0x06, 0x2200, interfaceId, buf, buf.size, 400)
        return if (len > 0) buf.copyOf(len) else null
    }

    /**
     * Parses short HID descriptor items to extract declared Usage Pages, Report IDs, and report item kinds.
     */
    fun summarizeHidReportDescriptor(desc: ByteArray): HidDescriptorSummary {
        val usagePages = LinkedHashSet<Int>()
        val reportIds = LinkedHashSet<Int>()
        var hasInput = false
        var hasOutput = false
        var hasFeature = false

        var i = 0
        while (i < desc.size) {
            val prefix = desc[i].toInt() and 0xFF
            if (prefix == 0xFE) {
                // Long item: 0xFE, dataSize, longItemTag, data...
                if (i + 1 >= desc.size) break
                val dataSize = desc[i + 1].toInt() and 0xFF
                i += 3 + dataSize
                continue
            }
            val sizeCode = prefix and 0x03
            val dataLen = if (sizeCode == 3) 4 else sizeCode
            val type = (prefix ushr 2) and 0x03 // 0=Main, 1=Global, 2=Local
            val tag = (prefix ushr 4) and 0x0F
            if (i + 1 + dataLen > desc.size) break

            var value = 0
            for (b in 0 until dataLen) {
                value = value or ((desc[i + 1 + b].toInt() and 0xFF) shl (8 * b))
            }

            when (type) {
                0 -> when (tag) {
                    0x8 -> hasInput = true
                    0x9 -> hasOutput = true
                    0xB -> hasFeature = true
                }
                1 -> when (tag) {
                    0x0 -> usagePages.add(value)
                    0x8 -> reportIds.add(value and 0xFF)
                }
            }
            i += 1 + dataLen
        }

        return HidDescriptorSummary(
            usagePages = usagePages.toList(),
            reportIds = reportIds.toList(),
            hasInput = hasInput,
            hasOutput = hasOutput,
            hasFeature = hasFeature
        )
    }

    fun collectReadOnlyReport(
        usbManager: UsbManager,
        activeDevice: UsbDevice?,
        activeConn: UsbDeviceConnection?,
        driverId: String,
        statusSummary: String?
    ): String {
        val sb = StringBuilder()
        sb.appendLine("=== OpenShooter3 USB & HID Diagnostic Dump (Read-Only) ===")
        sb.appendLine("Driver: $driverId | Android SDK=${Build.VERSION.SDK_INT}")
        if (!statusSummary.isNullOrBlank()) {
            sb.appendLine("Session: $statusSummary")
        }

        val devices = usbManager.deviceList.values
            .sortedWith(compareBy({ it.vendorId }, { it.productId }, { it.deviceId }))

        if (devices.isEmpty()) {
            sb.appendLine("No USB devices attached.")
        }

        for (dev in devices) {
            appendDeviceDump(sb, usbManager, dev, activeDevice, activeConn)
        }

        appendInputDevices(sb)
        return sb.toString().trimEnd()
    }

    private fun appendDeviceDump(
        sb: StringBuilder,
        usbManager: UsbManager,
        dev: UsbDevice,
        activeDevice: UsbDevice?,
        activeConn: UsbDeviceConnection?
    ) {
        val mfg = runCatching { dev.manufacturerName }.getOrNull() ?: "?"
        val prod = runCatching { dev.productName }.getOrNull() ?: "?"
        val ver = runCatching { dev.version }.getOrNull() ?: "?"
        val hasPerm = usbManager.hasPermission(dev)
        val ser = runCatching { if (hasPerm) dev.serialNumber else "(no perm)" }.getOrNull() ?: "?"

        sb.appendLine()
        sb.appendLine("Device: $prod ($mfg) VID=0x%04X PID=0x%04X ver=$ver serial=$ser".format(dev.vendorId, dev.productId))
        sb.appendLine("Class=${dev.deviceClass}/${dev.deviceSubclass}/${dev.deviceProtocol} Interfaces=${dev.interfaceCount} Perm=$hasPerm")

        val isActive = activeDevice?.deviceId == dev.deviceId && activeConn != null
        val conn = if (isActive) activeConn else if (hasPerm) usbManager.openDevice(dev) else null
        if (conn == null) {
            sb.appendLine("  (Cannot open USB device; tap Connect or Refresh to grant permission)")
            return
        }

        try {
            val devDesc = ByteArray(18)
            val devLen = conn.controlTransfer(0x80, 0x06, 0x0100, 0, devDesc, devDesc.size, 300)
            if (devLen >= 18) {
                val bcdUsb = ((devDesc[3].toInt() and 0xFF) shl 8) or (devDesc[2].toInt() and 0xFF)
                val maxPkt0 = devDesc[7].toInt() and 0xFF
                val bcdDev = ((devDesc[13].toInt() and 0xFF) shl 8) or (devDesc[12].toInt() and 0xFF)
                sb.appendLine("  DevDesc: bcdUSB=0x%04X maxPkt0=$maxPkt0 bcdDevice=0x%04X".format(bcdUsb, bcdDev))
            }

            for (i in 0 until dev.interfaceCount) {
                val iface = dev.getInterface(i)
                val ifName = runCatching { iface.name }.getOrNull()?.takeIf { it.isNotBlank() } ?: "-"
                val claimed = if (isActive) true else conn.claimInterface(iface, true)
                sb.appendLine(
                    "  IF${iface.id}(alt=${iface.alternateSetting}, name=$ifName): " +
                        "class=${iface.interfaceClass} sub=${iface.interfaceSubclass} proto=${iface.interfaceProtocol} claimed=$claimed"
                )
                var firstInEp: UsbEndpoint? = null
                for (e in 0 until iface.endpointCount) {
                    val ep = iface.getEndpoint(e)
                    val dir = if (ep.direction == UsbConstants.USB_DIR_IN) "IN" else "OUT"
                    if (ep.direction == UsbConstants.USB_DIR_IN && firstInEp == null) firstInEp = ep
                    sb.appendLine(
                        "    EP$e: $dir addr=0x%02X type=${xferTypeName(ep.type)} maxPkt=${ep.maxPacketSize} interval=${ep.interval}"
                            .format(ep.address)
                    )
                }

                if (iface.interfaceClass == UsbConstants.USB_CLASS_HID) {
                    val desc = readHidReportDescriptor(conn, iface.id)
                    if (desc != null) {
                        val summary = summarizeHidReportDescriptor(desc)
                        sb.appendLine("    HID Summary: ${summary.formatSummary()}")
                        sb.appendLine("    HID ReportDesc (${desc.size} B):")
                        desc.toList().chunked(24).forEach { chunk ->
                            sb.appendLine("      " + chunk.joinToString(" ") { "%02X".format(it) })
                        }
                    } else {
                        sb.appendLine("    HID ReportDesc unavailable")
                    }
                }

                // Sample passive IN traffic on unopened devices only (no OUT writes, no interference with active reader)
                if (!isActive && claimed && firstInEp != null &&
                    (iface.interfaceClass == UsbConstants.USB_CLASS_HID || iface.interfaceClass == UsbConstants.USB_CLASS_VENDOR_SPEC)
                ) {
                    sniffPassiveInPackets(sb, conn, firstInEp)
                }

                if (!isActive && claimed) {
                    runCatching { conn.releaseInterface(iface) }
                }
            }
        } finally {
            if (!isActive) {
                runCatching { conn.close() }
            }
        }
    }

    private fun sniffPassiveInPackets(sb: StringBuilder, conn: UsbDeviceConnection, inEp: UsbEndpoint) {
        val buf = ByteArray(maxOf(64, inEp.maxPacketSize))
        val samples = LinkedHashMap<Int, String>()
        repeat(6) {
            val len = conn.bulkTransfer(inEp, buf, buf.size, 30)
            if (len > 0) {
                val rid = buf[0].toInt() and 0xFF
                if (!samples.containsKey(rid)) {
                    samples[rid] = buf.copyOf(minOf(len, 24)).joinToString(" ") { "%02X".format(it) }
                }
            }
        }
        if (samples.isNotEmpty()) {
            for ((rid, hex) in samples) {
                sb.appendLine("    Passive IN sample [0x%02X]: $hex".format(rid))
            }
        }
    }

    private fun appendInputDevices(sb: StringBuilder) {
        val pads = InputDevice.getDeviceIds().toList().mapNotNull { id ->
            val d = InputDevice.getDevice(id) ?: return@mapNotNull null
            val isGamepad = (d.sources and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD ||
                (d.sources and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
            if (!isGamepad) return@mapNotNull null
            "${d.name}(0x%04X:0x%04X src=0x%X)".format(d.vendorId, d.productId, d.sources)
        }
        sb.appendLine()
        sb.appendLine("InputDevices: ${if (pads.isEmpty()) "none" else pads.joinToString("; ")}")
    }

    private fun xferTypeName(type: Int): String = when (type) {
        UsbConstants.USB_ENDPOINT_XFER_CONTROL -> "CTRL"
        UsbConstants.USB_ENDPOINT_XFER_ISOC -> "ISOC"
        UsbConstants.USB_ENDPOINT_XFER_BULK -> "BULK"
        UsbConstants.USB_ENDPOINT_XFER_INT -> "INT"
        else -> "$type"
    }
}
