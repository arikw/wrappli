package net.wzmn.wrappli.apkengine

import java.io.FilterOutputStream
import java.io.OutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Writes a zip whose uncompressed (STORED) entries start at 4-byte-aligned offsets, as
 * `zipalign` does. Android requires this for `resources.arsc` when targetSdk >= 30.
 *
 * Padding goes in an extra field with the id 0xD935 that apksig and zipalign use for the same job.
 * Timestamps are fixed so the same input gives the same bytes.
 */
class AlignedZipWriter(out: OutputStream) : AutoCloseable {
    private val counter = CountingOutputStream(out)
    private val zip = ZipOutputStream(counter)

    fun addStored(name: String, data: ByteArray, alignment: Int = 4) {
        val crc = CRC32().apply { update(data) }
        val entry = ZipEntry(name).apply {
            method = ZipEntry.STORED
            size = data.size.toLong()
            compressedSize = data.size.toLong()
            this.crc = crc.value
            time = FIXED_TIME
        }
        val nameLen = name.toByteArray(Charsets.UTF_8).size
        val unpadded = counter.count + LOCAL_HEADER_SIZE + nameLen + ALIGN_EXTRA_HEADER
        val pad = ((alignment - (unpadded % alignment)) % alignment).toInt()
        entry.extra = alignmentExtra(alignment, pad)
        zip.putNextEntry(entry)
        zip.write(data)
        zip.closeEntry()
    }

    fun addDeflated(name: String, data: ByteArray) {
        val entry = ZipEntry(name).apply {
            method = ZipEntry.DEFLATED
            time = FIXED_TIME
        }
        zip.putNextEntry(entry)
        zip.write(data)
        zip.closeEntry()
    }

    override fun close() = zip.close()

    private fun alignmentExtra(alignment: Int, pad: Int): ByteArray {
        val dataSize = 2 + pad
        val b = ByteArray(4 + dataSize)
        b[0] = 0x35; b[1] = 0xD9.toByte()                       // header id 0xD935, little endian
        b[2] = (dataSize and 0xff).toByte(); b[3] = (dataSize shr 8).toByte()
        b[4] = (alignment and 0xff).toByte(); b[5] = (alignment shr 8).toByte()
        return b
    }

    private class CountingOutputStream(out: OutputStream) : FilterOutputStream(out) {
        var count = 0L
            private set
        override fun write(b: Int) { out.write(b); count++ }
        override fun write(b: ByteArray, off: Int, len: Int) { out.write(b, off, len); count += len }
    }

    companion object {
        private const val LOCAL_HEADER_SIZE = 30
        private const val ALIGN_EXTRA_HEADER = 6
        // 2008-01-01 00:00 local time, the value AGP uses; inside the DOS date range.
        private val FIXED_TIME = java.util.GregorianCalendar(2008, 0, 1).timeInMillis
    }
}
