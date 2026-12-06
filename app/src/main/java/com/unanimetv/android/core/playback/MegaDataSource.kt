package com.unanimetv.android.core.playback

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import com.notanime.es.extractor.MegaStream
import com.notanime.es.util.UnAnimeLog
import java.io.IOException
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

class MegaDataSource(
    private val upstream: DataSource,
    private val streamProvider: () -> MegaStream?
) : DataSource {

    private var stream: MegaStream? = null
    private var cipher: Cipher? = null
    private var remaining = 0L
    private var skip = 0
    private var uri: Uri? = null
    private var passthrough = false

    override fun addTransferListener(transferListener: TransferListener) {
        upstream.addTransferListener(transferListener)
    }

    @Throws(IOException::class)
    override fun open(dataSpec: DataSpec): Long {
        val mega = streamProvider()
        if (mega == null || dataSpec.uri.host != HOST) {
            passthrough = true
            uri = dataSpec.uri
            return upstream.open(dataSpec)
        }
        passthrough = false
        stream = mega
        val position = dataSpec.position
        if (position > mega.size) throw IOException("mega: posición fuera de rango")
        val aligned = position - (position % BLOCK)
        skip = (position - aligned).toInt()
        cipher = Cipher.getInstance("AES/CTR/NoPadding").apply {
            val iv = ByteArray(16)
            System.arraycopy(mega.nonce, 0, iv, 0, 8)
            writeLong(iv, 8, aligned / BLOCK)
            init(
                Cipher.DECRYPT_MODE,
                SecretKeySpec(mega.key, "AES"),
                IvParameterSpec(iv)
            )
        }
        remaining = mega.size - position
        uri = dataSpec.uri
        val length = if (dataSpec.length == C.LENGTH_UNSET.toLong()) {
            C.LENGTH_UNSET.toLong()
        } else {
            dataSpec.length + skip
        }
        val upstreamSpec = DataSpec.Builder()
            .setUri(Uri.parse(mega.downloadUrl))
            .setPosition(aligned)
            .setLength(length)
            .build()
        upstream.open(upstreamSpec)
        UnAnimeLog.d(
            "mega",
            "open pos=$position aligned=$aligned size=${mega.size} skip=$skip"
        )
        return if (dataSpec.length == C.LENGTH_UNSET.toLong()) remaining else dataSpec.length
    }

    @Throws(IOException::class)
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (passthrough) return upstream.read(buffer, offset, length)
        val activeCipher = cipher ?: throw IOException("mega: no abierto")
        while (true) {
            if (remaining <= 0L) return C.RESULT_END_OF_INPUT
            val want = minOf(length.toLong(), remaining).toInt()
            val read = upstream.read(buffer, offset, want)
            if (read == C.RESULT_END_OF_INPUT) return read
            activeCipher.update(buffer, offset, read, buffer, offset)
            remaining -= read
            val drop = minOf(skip, read)
            skip -= drop
            if (drop == read) continue
            if (drop > 0) System.arraycopy(buffer, offset + drop, buffer, offset, read - drop)
            return read - drop
        }
    }

    override fun getUri(): Uri? = uri

    override fun getResponseHeaders(): Map<String, List<String>> = emptyMap()

    @Throws(IOException::class)
    override fun close() {
        passthrough = false
        cipher = null
        stream = null
        remaining = 0L
        skip = 0
        uri = null
        upstream.close()
    }

    private fun writeLong(target: ByteArray, offset: Int, value: Long) {
        for (i in 0 until 8) {
            target[offset + i] = (value ushr (56 - 8 * i)).toByte()
        }
    }

    private companion object {
        const val BLOCK = 16L
        const val HOST = "mega.local"
    }
}
