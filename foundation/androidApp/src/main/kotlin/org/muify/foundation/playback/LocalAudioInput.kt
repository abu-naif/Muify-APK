package org.muify.foundation.playback

import android.content.ContentResolver
import android.net.Uri
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import org.muify.foundation.shared.playback.PlaybackInput

internal class LocalAudioInput private constructor(
    private val channel: FileChannel,
    private val start: Long,
    override val length: Long,
) : PlaybackInput {
    companion object {
        fun open(resolver: ContentResolver, uri: Uri): LocalAudioInput {
            if (uri.scheme != ContentResolver.SCHEME_CONTENT) throw IOException("Expected an audio document")
            val asset = resolver.openAssetFileDescriptor(uri, "r") ?: throw IOException("Audio document unavailable")
            try {
                val channel = asset.createInputStream().channel
                val length = asset.length.takeIf { it >= 0 } ?: (channel.size() - asset.startOffset)
                if (length <= 0) throw IOException("Audio document is empty or not seekable")
                return LocalAudioInput(channel, asset.startOffset, length).apply { seek(0) }
            } catch (failure: Throwable) {
                try { asset.close() } catch (closeError: IOException) { failure.addSuppressed(closeError) }
                throw failure
            }
        }
    }

    override fun seek(position: Long) {
        if (position !in 0..length) throw IOException("Audio position is out of bounds")
        channel.position(start + position)
    }

    override suspend fun read(destination: ByteArray, offset: Int, count: Int): Int {
        if (count == 0) return 0
        val available = length - (channel.position() - start)
        if (available <= 0) return -1
        return channel.read(ByteBuffer.wrap(destination, offset, minOf(count.toLong(), available).toInt()))
    }

    override fun close() = channel.close()
}
