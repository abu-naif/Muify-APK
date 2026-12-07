package com.example.muify

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import java.io.IOException
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

@UnstableApi
internal class StandaloneAudioSource(
    private val client: OkHttpClient,
    private val audio: NativeAudioResolver.ResolvedAudio,
    private val userAgent: String? = null,
    private val chunkSizeBytes: Long = 0L,
    private val allowSafeGoogleVideoRedirects: Boolean = false,
    private val received: (String) -> Unit
) : BaseDataSource(true) {
    private var response: Response? = null
    private var uri: Uri? = null
    private var activeUrl: HttpUrl = checkNotNull(audio.resource.source)
    private var position = 0L
    private var remaining = 0L
    private var chunkRemaining = 0L

    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        val resource = audio.resource
        if (audio.expiresAtMs <= System.currentTimeMillis()) throw IOException("Audio URL expired")
        val start = dataSpec.position
        if (start !in 0..resource.length) throw IOException("Invalid audio offset")
        position = start
        remaining = if (dataSpec.length == C.LENGTH_UNSET.toLong()) resource.length - start
            else minOf(dataSpec.length, resource.length - start)
        chunkRemaining = 0L
        if (remaining > 0) {
            openNextChunk()
        }
        uri = dataSpec.uri
        transferStarted(dataSpec)
        return remaining
    }

    private fun openNextChunk() {
        response?.close()
        response = null
        val resource = audio.resource
        if (audio.expiresAtMs <= System.currentTimeMillis()) throw IOException("Audio URL expired")
        val chunkLength = if (chunkSizeBytes > 0L) minOf(remaining, chunkSizeBytes) else remaining
        val start = position
        val end = start + chunkLength - 1
        val (opened, resolvedUrl) = if (allowSafeGoogleVideoRedirects) {
            NewPipeAudioResolver.executeAudioRange(client, activeUrl, start, end, userAgent)
        } else {
            val builder = Request.Builder().url(activeUrl)
                .header("Range", "bytes=$start-$end")
                .header("Accept-Encoding", "identity")
            if (!userAgent.isNullOrBlank()) builder.header("User-Agent", userAgent)
            client.newCall(builder.build()).execute() to activeUrl
        }
        try {
            opened.validateHybridRange(start, end, resource, resource.sourceEtag)
            activeUrl = resolvedUrl
            response = opened
            chunkRemaining = chunkLength
        } catch (error: IOException) {
            opened.close()
            throw error
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining == 0L) return C.RESULT_END_OF_INPUT
        if (chunkRemaining == 0L) openNextChunk()
        val current = checkNotNull(response)
        val toRead = minOf(length.toLong(), chunkRemaining).toInt()
        val count = current.body?.byteStream()?.read(buffer, offset, toRead) ?: -1
        if (count < 0) throw IOException("Audio range ended early")
        position += count
        remaining -= count
        chunkRemaining -= count
        if (chunkRemaining == 0L) {
            response?.close()
            response = null
        }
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
        chunkRemaining = 0L
        if (uri != null) {
            uri = null
            transferEnded()
        }
    }
}
