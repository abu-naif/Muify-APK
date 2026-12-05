package com.example.muify

import android.content.Context
import android.util.AtomicFile
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

object OfflineTracks {
    fun file(context: Context, id: String): File {
        val key = MessageDigest.getInstance("SHA-256").digest(id.toByteArray())
            .joinToString("") { "%02x".format(it) }
        return File(File(context.noBackupFilesDir, "saved-audio"), "$key.audio")
    }

    suspend fun save(context: Context, id: String) {
        val repository = MuifyBackend.repository
        if (!repository.offlineEnabled()) throw IOException("Offline saves are disabled by the administrator.")
        val target = file(context, id)
        if (target.exists()) return
        val track = repository.track(id)
        val url = track.streamUrl ?: throw IOException("This song is not ready to save.")
        val client = repository.client.newBuilder().callTimeout(5, TimeUnit.MINUTES).build()
        val call = client.newCall(Request.Builder().url(url).header("X-Muify-Offline", "1").build())
        suspendCancellableCoroutine<Unit> { continuation ->
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) continuation.resumeWithException(e)
                }
                override fun onResponse(call: Call, response: Response) {
                    try {
                        response.use {
                            if (!it.isSuccessful) throw IOException("Could not save this song (HTTP ${it.code}).")
                            val body = it.body ?: throw IOException("The server returned no audio.")
                            if (!target.parentFile!!.isDirectory && !target.parentFile!!.mkdirs()) {
                                throw IOException("Could not create the saved music folder.")
                            }
                            val atomic = AtomicFile(target)
                            val output = atomic.startWrite()
                            try {
                                val count = body.byteStream().use { input -> input.copyTo(output) }
                                if (count == 0L || !continuation.isActive) throw IOException("Save interrupted.")
                                atomic.finishWrite(output)
                            } catch (e: Exception) {
                                atomic.failWrite(output)
                                throw e
                            }
                        }
                        if (continuation.isActive) continuation.resume(Unit)
                    } catch (e: Exception) {
                        if (continuation.isActive) continuation.resumeWithException(e)
                    }
                }
            })
        }
    }
}
