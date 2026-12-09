package org.muify.foundation.shared.playback

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/** Reads a verified block using a client scoped to the source's credentials. */
internal class HttpEncodedBlocks(
    client: OkHttpClient,
    private val callTimeoutMillis: Long,
    private val buffers: EncodedBufferPool = EncodedBufferPool.process,
) {
    data class Candidate(val url: HttpUrl, val block: EncodedBlock)
    data class Selection(val candidate: Candidate, val prefix: EncodedBufferPool.Payload) : AutoCloseable {
        override fun close() = prefix.close()
    }

    class CandidatesFailed(val failures: List<IOException>) :
        IOException("No encoded source returned a verified block", failures.first())

    init {
        require(callTimeoutMillis > 0)
    }

    private val transport = client.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .build()

    /** Retain the first verified block so playback can reuse the winning request's bytes. */
    suspend fun race(candidates: List<Candidate>): Selection {
        require(candidates.size in 1..3)
        var winner: Selection? = null
        try {
            return coroutineScope {
                val completions = Channel<Result<Selection>>(candidates.size, onUndeliveredElement = {
                    it.getOrNull()?.close()
                })
                val jobs = candidates.map { candidate ->
                    launch {
                        val result = try {
                            Result.success(Selection(candidate, read(candidate.url, candidate.block)))
                        } catch (failure: IOException) {
                            Result.failure(failure)
                        }
                        if (completions.trySend(result).isFailure) result.getOrNull()?.close()
                    }
                }
                val failures = ArrayList<IOException>(candidates.size)
                try {
                    repeat(jobs.size) {
                        val result = completions.receive()
                        try {
                            return@coroutineScope result.getOrThrow().also { winner = it }
                        } catch (failure: IOException) {
                            failures.add(failure)
                        }
                    }
                    throw CandidatesFailed(failures)
                } finally {
                    jobs.forEach { it.cancel() }
                    completions.cancel()
                }
            }
        } catch (failure: Throwable) {
            winner?.close()
            throw failure
        }
    }

    suspend fun read(url: HttpUrl, block: EncodedBlock): EncodedBufferPool.Payload {
        var received: EncodedBufferPool.Payload? = null
        try {
            return withTimeoutOrNull(callTimeoutMillis) { awaitBlock(url, block).also { received = it } }
                ?: throw IOException("Encoded block request timed out")
        } catch (failure: Throwable) {
            received?.close()
            throw failure
        }
    }

    private suspend fun awaitBlock(url: HttpUrl, block: EncodedBlock): EncodedBufferPool.Payload {
        val request = Request.Builder().url(url)
            .header("Range", "bytes=${block.start}-${block.endInclusive}")
            .header("If-Match", block.strongEtag)
            .header("Accept-Encoding", "identity")
            .build()
        val call = transport.newCall(request)
        call.timeout().timeout(callTimeoutMillis, TimeUnit.MILLISECONDS)
        val payload = buffers.acquire(block.length)
        return suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { call.cancel() }
            val callback = object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    payload.close()
                    continuation.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    val result = runCatching {
                        response.use {
                            if (!continuation.isActive) throw IOException("Encoded block request cancelled")
                            block.readVerified(
                                status = it.code,
                                contentRange = it.singleHeader("Content-Range"),
                                contentLength = it.singleHeader("Content-Length"),
                                contentType = it.singleHeader("Content-Type"),
                                contentEncoding = it.singleHeader("Content-Encoding"),
                                etag = it.singleHeader("ETag"),
                                body = it.body.byteStream(),
                                bytes = payload.buffer(),
                            )
                        }
                    }
                    result.fold(
                        onSuccess = { continuation.resume(payload) { _, value, _ -> value.close() } },
                        onFailure = {
                            payload.close()
                            continuation.resumeWithException(it)
                        },
                    )
                }
            }
            try {
                call.enqueue(callback)
            } catch (failure: Throwable) {
                payload.close()
                throw failure
            }
        }
    }

    private fun Response.singleHeader(name: String): String? {
        var value: String? = null
        for (index in 0 until headers.size) {
            if (!name.equals(headers.name(index), ignoreCase = true)) continue
            if (value != null) throw IOException("Duplicate encoded range header")
            value = headers.value(index)
        }
        return value
    }
}
