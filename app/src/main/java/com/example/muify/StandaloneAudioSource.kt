package com.example.muify

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import java.io.IOException
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

@UnstableApi
internal class StandaloneAudioSource(
    private val client: OkHttpClient,
    private val audio: NativeAudioResolver.ResolvedAudio,
    private val received: (String) -> Unit
) : BaseDataSource(true) {
    private var response: Response? = null
    private var uri: Uri? = null
    private var remaining = 0L

    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        val resource = audio.resource
        if (audio.expiresAtMs <= System.currentTimeMillis()) throw IOException("Audio URL expired")
        val start = dataSpec.position
        if (start !in 0..resource.length) throw IOException("Invalid audio offset")
        remaining = if (dataSpec.length == C.LENGTH_UNSET.toLong()) resource.length - start
            else minOf(dataSpec.length, resource.length - start)
        if (remaining > 0) {
            val end = start + remaining - 1
            val opened = client.newCall(Request.Builder().url(checkNotNull(resource.source))
                .header("Range", "bytes=$start-$end").header("Accept-Encoding", "identity").build()).execute()
            try {
                opened.validateHybridRange(start, end, resource, resource.sourceEtag)
                response = opened
            } catch (error: IOException) {
                opened.close()
                throw error
            }
        }
        uri = dataSpec.uri
        transferStarted(dataSpec)
        return remaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining == 0L) return C.RESULT_END_OF_INPUT
        val current = checkNotNull(response)
        val count = current.body?.byteStream()?.read(buffer, offset, minOf(length.toLong(), remaining).toInt()) ?: -1
        if (count < 0) throw IOException("Audio range ended early")
        remaining -= count
        if (count > 0) {
            received(current.request.url.host)
            bytesTransferred(count)
        }
        return count
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        response?.close()
        response = null
        if (uri != null) {
            uri = null
            transferEnded()
        }
    }
}
