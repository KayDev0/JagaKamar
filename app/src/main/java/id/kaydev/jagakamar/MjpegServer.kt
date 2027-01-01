package id.kaydev.jagakamar

import android.util.Base64
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.*
import javax.net.ssl.*
import java.net.*
import java.util.concurrent.ConcurrentHashMap
import android.os.SystemClock
import kotlinx.coroutines.*

object FrameStore { @Volatile var jpeg: ByteArray? = null; @Volatile var waktu = 0L }

class MjpegServer(private val pin: String, private val daya: () -> Daya, private val perintah: (String, Int) -> Unit, private val port: Int = 8080) {
    private var socket: ServerSocket? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val gagal = ConcurrentHashMap<String, Pair<Int, Long>>()  // IP -> (salah, terkunci sampai)
    private val klienAktif = ConcurrentHashMap.newKeySet<Socket>()

    fun start() {
        val server = pabrikTls().createServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(port)) }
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

    private fun pabrikTls(): SSLServerSocketFactory {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (!ks.containsAlias("tls")) {
            KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore").apply {
                initialize(KeyGenParameterSpec.Builder("tls", KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY)
                    .setDigests(KeyProperties.DIGEST_NONE, KeyProperties.DIGEST_SHA256,
                        KeyProperties.DIGEST_SHA384, KeyProperties.DIGEST_SHA512)
                    .setCertificateSubject(javax.security.auth.x500.X500Principal("CN=JagaKamar"))
                    .setCertificateNotAfter(java.util.Date(System.currentTimeMillis() + 315_360_000_000L))
                    .build())
            }.generateKeyPair()
        }
        Status.sidik = MessageDigest.getInstance("SHA-256").digest(ks.getCertificate("tls").encoded)
            .joinToString(":") { "%02X".format(it) }
        val kunci = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(ks, null) }
        return SSLContext.getInstance("TLS").apply { init(kunci.keyManagers, null, null) }
            .serverSocketFactory
    }

    // Satu koneksi melayani banyak permintaan, supaya jabat tangan TLS tidak diulang tiap gambar
    private fun layani(klien: Socket) = klien.use { s ->
        s.soTimeout = 15000
        val masuk = s.getInputStream().bufferedReader()
        val out = s.getOutputStream()
        while (scope.isActive && satu(s, masuk, out)) { }
    }

    private fun satu(s: Socket, masuk: java.io.BufferedReader, out: java.io.OutputStream): Boolean {
        var auth: String? = null
        var baris = 0
        var jalur = "/"
        var kontrol = false
        while (baris++ < 50) {
            val teks = masuk.readLine() ?: return false
            if (teks.isEmpty()) break
            if (teks.startsWith("X-JK:", true)) kontrol = true
            if (baris == 1) jalur = teks.split(" ").getOrElse(1) { "/" }
            if (teks.startsWith("Authorization:", true)) auth = teks.substringAfter(':').trim()
        }
        fun kirim(t: String) = out.write(t.toByteArray())
        fun balas(status: String, tipe: String = "text/plain", isi: String = "", tambahan: String = "") {
            val data = isi.toByteArray()
            kirim("HTTP/1.1 $status\r\nContent-Type: $tipe; charset=utf-8\r\nCache-Control: no-store\r\n$tambahan" +
                "Content-Length: ${data.size}\r\nConnection: keep-alive\r\n\r\n")
            out.write(data)
        }
        val ip = s.inetAddress.hostAddress ?: ""
        val kini = SystemClock.elapsedRealtime()
        val catatan = gagal[ip]
        if (catatan != null && kini < catatan.second) {
            balas("429 Too Many Requests", isi = "Terlalu banyak PIN salah. Tunggu 1 menit.")
            return true
        }
        if (auth != "Basic " + Base64.encodeToString("kay:$pin".toByteArray(), Base64.NO_WRAP)) {
            if (auth != null) {
                val n = (catatan?.first ?: 0) + 1
                gagal[ip] = if (n >= 5) 0 to kini + 60_000 else n to 0L
            }
            balas("401 Unauthorized", tambahan = "WWW-Authenticate: Basic realm=\"JagaKamar\"\r\n")
            return true
        }
        gagal.remove(ip)
        if (jalur == "/status") {
            val d = daya()
            val g = if (Status.gerak == 0L) -1 else (kini - Status.gerak) / 1000
            val r = Status.riwayat.keys.joinToString(",")
            balas("200 OK", "application/json", "{\"r\":[$r],\"m\":${Status.mutu},\"d\":${Status.depan},\"l\":${Status.senter},\"f\":${Status.adaSenter},\"p\":${Status.peka},\"b\":${d.persen},\"s\":${d.suhu},\"c\":${d.dicas},\"g\":$g}")
            return true
        }
        if (jalur.startsWith("/atur?")) {
            // Header khusus mencegah situs lain mengirim perintah memakai PIN yang tersimpan di browser
            val bagian = jalur.substringAfter('?').split("=")
            val n = bagian.getOrNull(1)?.toIntOrNull()
            if (!kontrol || n == null) { balas("403 Forbidden"); return true }
            perintah(bagian[0], n)
            balas("200 OK")
            return true
        }
        if (jalur.startsWith("/foto") || jalur.startsWith("/kejadian?")) {
            val lama = jalur.startsWith("/kejadian?")
            val f = if (lama) jalur.substringAfter('?').toLongOrNull()?.let { Status.riwayat[it] } else FrameStore.jpeg
            // Bingkai lebih dari 5 detik dianggap macet, jangan ditampilkan sebagai gambar terkini
            if (f == null || (!lama && kini - FrameStore.waktu > 5000)) { balas("503 Service Unavailable"); return true }
            kirim("HTTP/1.1 200 OK\r\nContent-Type: image/jpeg\r\nCache-Control: no-store\r\nContent-Length: ${f.size}\r\nConnection: keep-alive\r\n\r\n")
            out.write(f)
            return true
        }
        balas("200 OK", "text/html", HALAMAN)
        return true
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
body{background:#101A21;color:#E8EEF1;font:16px sans-serif;padding:16px;max-width:720px;margin:auto}
.r{display:flex;gap:8px;margin:10px 0;justify-content:space-between}#v{width:100%;border-radius:16px;background:#000;min-height:200px}
button,select,.k{flex:1;padding:13px;border:0;border-radius:14px;background:#1A2731;color:inherit;font-size:15px;text-align:center}
button.a{background:#F2A900;color:#14232D}#w{color:#FF8A7D;min-height:22px}#h{display:grid;grid-template-columns:1fr 1fr;gap:8px}#h img{width:100%;border-radius:12px}
</style><div class="r"><b id="t">Menyambung...</b><span id="j"></span></div><img id="v" alt="Kamera">
<div class="r"><div class="k" id="b">-</div><div class="k" id="s">-</div></div><div id="w"></div>
<div class="r"><button id="sn">Senter</button><button id="bn">Bunyi: mati</button><button id="sv">Simpan foto</button></div>
<div class="r"><select id="km"><option value="0">Kamera belakang<option value="1">Kamera depan</select>
<select id="mt"><option value="0">Hemat<option value="1">Sedang<option value="2">Tajam</select></div>
<div class="r"><button onclick="v.requestFullscreen()">Layar penuh</button></div><h3>Riwayat gerakan</h3><p id="i"></p><div id="h"></div><script>
var ac=null,akhir=null,daftar='',nyala=false
function kirim(a,n){fetch('/atur?'+a+'='+n,{headers:{'X-JK':'1'}})}
sn.onclick=function(){kirim('senter',nyala?0:1)}
km.onchange=function(){kirim('kamera',km.value)}
mt.onchange=function(){kirim('mutu',mt.value)}
bn.onclick=function(){if(ac){ac.close();ac=null}else{ac=new AudioContext();bip()}bn.textContent='Bunyi: '+(ac?'hidup':'mati');bn.className=ac?'a':''}
function bip(){if(!ac)return;var o=ac.createOscillator();o.frequency.value=880;o.connect(ac.destination);o.start();o.stop(ac.currentTime+0.25)}
sv.onclick=async function(){var r=await fetch('/foto');if(!r.ok)return
var a=document.createElement('a');a.href=URL.createObjectURL(await r.blob());a.download='jagakamar-'+Date.now()+'.jpg';a.click()}
async function foto(){var jeda=150
try{var r=await fetch('/foto?'+Date.now(),{signal:AbortSignal.timeout(4000)});if(!r.ok)throw 0
var u=URL.createObjectURL(await r.blob()),lama=v.src;v.onload=function(){if(lama)URL.revokeObjectURL(lama)};v.src=u
t.textContent='● Langsung'}catch(e){jeda=1500;t.textContent='○ Menyambung ulang...'}
setTimeout(foto,jeda)}foto()
async function cek(){j.textContent=new Date().toLocaleTimeString('id-ID')
try{var r=await fetch('/status',{signal:AbortSignal.timeout(4000)});if(!r.ok)throw 0;var d=await r.json()
b.textContent='Baterai '+d.b+'%';s.textContent='Suhu '+d.s+' °C'
var p=[];if(!d.c)p.push('Charger tercabut');if(d.b<20)p.push('Baterai lemah');if(d.g>=0&&d.g<10)p.push('Ada gerakan!')
w.textContent=p.join(' · ')
nyala=d.l;sn.disabled=!d.f;sn.className=d.l?'a':'';sn.textContent=d.f?'Senter':'Tanpa senter'
if(document.activeElement!=km)km.value=d.d?1:0;if(document.activeElement!=mt)mt.value=d.m
var baru=d.r.length?d.r[d.r.length-1]:0;if(akhir!==null&&baru>akhir)bip();akhir=baru
i.textContent=d.p?(d.r.length?'':'Belum ada kejadian'):'Aktifkan deteksi gerakan di HP kamera'
if(daftar!=d.r.join()){daftar=d.r.join();h.innerHTML=d.r.slice().reverse().map(function(x){return '<div><img src="/kejadian?'+x+'">'+new Date(x).toLocaleTimeString('id-ID')+'</div>'}).join('')}
}catch(e){w.textContent='Status tidak terbaca'}
setTimeout(cek,2000)}cek()
</script>"""
