package id.kaydev.jagakamar

import android.util.Base64
import java.net.*
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.*

object FrameStore { @Volatile var jpeg: ByteArray? = null }

class MjpegServer(private val pin: String, private val port: Int = 8080) {
    private var socket: ServerSocket? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val penonton = Semaphore(2)
    private val gagal = AtomicInteger(0)
    private val klienAktif = ConcurrentHashMap.newKeySet<Socket>()

    fun start() {
        val server = ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(port)) }
        socket = server
        scope.launch {
            while (isActive) {
                val klien = runCatching { server.accept() }.getOrNull() ?: break
                klienAktif.add(klien)
                launch {
                    runCatching { layani(klien) }
                    klienAktif.remove(klien)
                }
            }
        }
    }

    private suspend fun layani(klien: Socket) = klien.use { s ->
        s.soTimeout = 5000
        val masuk = s.getInputStream().bufferedReader()
        var auth: String? = null
        var baris = 0
        while (baris++ < 50) {
            val teks = masuk.readLine() ?: return@use
            if (teks.isEmpty()) break
            if (teks.startsWith("Authorization:", true)) auth = teks.substringAfter(':').trim()
        }
        val out = s.getOutputStream()
        fun kirim(t: String) = out.write(t.toByteArray())
        if (gagal.get() >= 10) return@use   // terkunci sampai siaran diulang
        if (auth != "Basic " + Base64.encodeToString("kay:$pin".toByteArray(), Base64.NO_WRAP)) {
            if (auth != null) gagal.incrementAndGet()
            kirim("HTTP/1.1 401 Unauthorized\r\nWWW-Authenticate: Basic realm=\"JagaKamar\"\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
            return@use
        }
        if (!penonton.tryAcquire()) {
            kirim("HTTP/1.1 503 Service Unavailable\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
            return@use
        }
        try {
            kirim("HTTP/1.1 200 OK\r\nCache-Control: no-store\r\nContent-Type: multipart/x-mixed-replace; boundary=f\r\n\r\n")
            while (scope.isActive) {
                FrameStore.jpeg?.let {
                    kirim("--f\r\nContent-Type: image/jpeg\r\nContent-Length: ${it.size}\r\n\r\n")
                    out.write(it)
                    kirim("\r\n")
                    out.flush()
                }
                delay(100)
            }
        } finally { penonton.release() }
    }

    fun stop() {
        scope.cancel()
        runCatching { socket?.close() }
        klienAktif.forEach { runCatching { it.close() } }
        FrameStore.jpeg = null
    }
}
