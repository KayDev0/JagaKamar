package id.kaydev.jagakamar

import android.util.Base64
import java.net.*
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Semaphore
import android.os.SystemClock
import kotlinx.coroutines.*

object FrameStore { @Volatile var jpeg: ByteArray? = null }

class MjpegServer(private val pin: String, private val daya: () -> Daya, private val port: Int = 8080) {
    private var socket: ServerSocket? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val penonton = Semaphore(2)
    private val gagal = ConcurrentHashMap<String, Pair<Int, Long>>()  // IP -> (salah, terkunci sampai)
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
        var jalur = "/"
        while (baris++ < 50) {
            val teks = masuk.readLine() ?: return@use
            if (teks.isEmpty()) break
            if (baris == 1) jalur = teks.split(" ").getOrElse(1) { "/" }
            if (teks.startsWith("Authorization:", true)) auth = teks.substringAfter(':').trim()
        }
        val out = s.getOutputStream()
        fun kirim(t: String) = out.write(t.toByteArray())
        fun balas(status: String, tipe: String = "text/plain", isi: String = "", tambahan: String = "") {
            val data = isi.toByteArray()
            kirim("HTTP/1.1 $status\r\nContent-Type: $tipe; charset=utf-8\r\nCache-Control: no-store\r\n$tambahan" +
                "Content-Length: ${data.size}\r\nConnection: close\r\n\r\n")
            out.write(data)
        }
        val ip = s.inetAddress.hostAddress ?: ""
        val kini = SystemClock.elapsedRealtime()
        val catatan = gagal[ip]
        if (catatan != null && kini < catatan.second) {
            balas("429 Too Many Requests", isi = "Terlalu banyak PIN salah. Tunggu 1 menit.")
            return@use
        }
        if (auth != "Basic " + Base64.encodeToString("kay:$pin".toByteArray(), Base64.NO_WRAP)) {
            if (auth != null) {
                val n = (catatan?.first ?: 0) + 1
                gagal[ip] = if (n >= 5) 0 to kini + 60_000 else n to 0L
            }
            balas("401 Unauthorized", tambahan = "WWW-Authenticate: Basic realm=\"JagaKamar\"\r\n")
            return@use
        }
        gagal.remove(ip)
        if (jalur == "/status") {
            val d = daya()
            val g = if (Status.gerak == 0L) -1 else (kini - Status.gerak) / 1000
            balas("200 OK", "application/json", "{\"b\":${d.persen},\"s\":${d.suhu},\"c\":${d.dicas},\"g\":$g}")
            return@use
        }
        if (jalur != "/video") { balas("200 OK", "text/html", HALAMAN); return@use }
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

private const val HALAMAN = """<!doctype html><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>JagaKamar</title><style>
body{margin:0;background:#101A21;color:#E8EEF1;font:16px sans-serif;padding:16px;max-width:720px;margin:auto}
header,.k{display:flex;justify-content:space-between;gap:8px}img{width:100%;border-radius:16px;background:#000;margin:12px 0}
.k div{flex:1;background:#1A2731;border-radius:14px;padding:12px;text-align:center}
#w{color:#FF8A7D;min-height:24px;margin:12px 0}button{width:100%;padding:14px;border:0;border-radius:14px;background:#7CC0D8;font-size:16px}
</style><header><b id="t">Menyambung...</b><span id="j"></span></header>
<img id="v" alt="Kamera" src="/video"><div class="k"><div id="b">-</div><div id="s">-</div></div><div id="w"></div>
<button onclick="v.requestFullscreen()">Layar penuh</button><script>
var putus=false
async function cek(){j.textContent=new Date().toLocaleTimeString('id-ID')
try{var r=await fetch('/status',{signal:AbortSignal.timeout(4000)});if(!r.ok)throw 0;var d=await r.json()
if(putus){v.src='/video?'+Date.now();putus=false}
t.textContent='● Tersambung';b.textContent='Baterai '+d.b+'%';s.textContent='Suhu '+d.s+' °C'
var p=[];if(!d.c)p.push('Charger tercabut');if(d.b<20)p.push('Baterai lemah');if(d.g>=0&&d.g<10)p.push('Ada gerakan!')
w.textContent=p.join(' · ')}catch(e){putus=true;t.textContent='○ Terputus';w.textContent='Gambar mungkin tidak terbaru'}
setTimeout(cek,2000)}cek()
</script>"""
