package id.kaydev.jagakamar

import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.graphics.*
import android.os.*
import androidx.camera.core.*
import androidx.camera.core.Camera
import androidx.camera.core.resolutionselector.*
import android.util.Size
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.compose.runtime.*
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import java.io.ByteArrayOutputStream
import java.security.SecureRandom
import java.util.concurrent.Executors
import kotlinx.coroutines.*

object Status {
    var menyala by mutableStateOf(false)
    var pin by mutableStateOf("")
    var pesan by mutableStateOf("")
    var sidik by mutableStateOf("")
    @Volatile var mutu = 1
    @Volatile var peka = 0
    @Volatile var gerak = 0L
    @Volatile var depan = false
    @Volatile var senter = false
    @Volatile var adaSenter = false
    @Volatile var abaikan = 0L
    val riwayat = java.util.concurrent.ConcurrentSkipListMap<Long, ByteArray>()  // hanya di memori
}

data class Daya(val persen: Int, val suhu: Float, val dicas: Boolean)

fun baterai(c: Context): Daya {
    val i = c.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    fun ambil(k: String) = i?.getIntExtra(k, 0) ?: 0
    return Daya(ambil(BatteryManager.EXTRA_LEVEL) * 100 / maxOf(1, ambil(BatteryManager.EXTRA_SCALE)),
        ambil(BatteryManager.EXTRA_TEMPERATURE) / 10f, ambil(BatteryManager.EXTRA_PLUGGED) != 0)
}

class CameraService : LifecycleService() {
    private var server: MjpegServer? = null
    private var kunci: PowerManager.WakeLock? = null
    private var kamera: ProcessCameraProvider? = null
    private val pekerja = Executors.newSingleThreadExecutor()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (intent == null || intent.action == "STOP") { stopSelf(); return START_NOT_STICKY }
        if (server != null) return START_NOT_STICKY
        Status.mutu = intent.getIntExtra("mutu", 1)
        Status.peka = intent.getIntExtra("peka", 0)
        Status.gerak = 0L
        Status.riwayat.clear()
        try {
            mulai(intent.getBooleanExtra("depan", false))
        } catch (e: Exception) {
            Status.pesan = "Gagal memulai: ${e.message}"
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun mulai(depan: Boolean) {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("siaran", "Siaran kamera", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 0,
            Intent(this, CameraService::class.java).setAction("STOP"), PendingIntent.FLAG_IMMUTABLE)
        val notif = NotificationCompat.Builder(this, "siaran")
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Kamera menyala").setOngoing(true)
            .addAction(0, "Berhenti", stop).build()
        ServiceCompat.startForeground(this, 1, notif,
            if (Build.VERSION.SDK_INT >= 30) ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA else 0)

        val pin = SecureRandom().nextInt(1_000_000).toString().padStart(6, '0')
        server = MjpegServer(pin, { baterai(this) }, { a, n -> Handler(mainLooper).post { atur(a, n) } }).also { it.start() }
        kunci = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "jagakamar:siaran").also { it.acquire() }
        Status.pin = pin; Status.pesan = ""; Status.menyala = true

        Status.depan = depan
        val masaDepan = ProcessCameraProvider.getInstance(this)
        masaDepan.addListener({
            if (server == null) return@addListener
            kamera = masaDepan.get()
            pasang()
        }, ContextCompat.getMainExecutor(this))

        lifecycleScope.launch {
            while (isActive) {
                if (baterai(this@CameraService).suhu >= 45f) {
                    Status.pesan = "Dihentikan: suhu baterai mencapai 45 °C"
                    stopSelf()
                }
                delay(10_000)
            }
        }
    }

    private var cam: Camera? = null

    private fun pilihan(depan: Boolean) =
        if (depan) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA

    private fun pasang() {
        val k = kamera ?: return
        try {
            val analisis = ImageAnalysis.Builder()
                .setResolutionSelector(ResolutionSelector.Builder().setResolutionStrategy(ResolutionStrategy(
                    listOf(Size(320, 240), Size(640, 480), Size(1280, 720))[Status.mutu],
                    ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)).build())
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
            analisis.setAnalyzer(pekerja, FrameAnalyzer())
            k.unbindAll()
            val c = k.bindToLifecycle(this, pilihan(Status.depan), analisis)
            cam = c
            Status.senter = false
            Status.adaSenter = c.cameraInfo.hasFlashUnit()
        } catch (e: Exception) {
            Status.pesan = "Kamera gagal: ${e.message}"
            stopSelf()
        }
    }

    private fun atur(aksi: String, n: Int) {
        if (server == null) return
        Status.abaikan = SystemClock.elapsedRealtime() + 3000
        when (aksi) {
            "senter" -> if (Status.adaSenter) { Status.senter = n == 1; cam?.cameraControl?.enableTorch(n == 1) }
            "kamera" -> if (kamera?.hasCamera(pilihan(n == 1)) == true) { Status.depan = n == 1; pasang() }
            "mutu" -> if (n in 0..2) { Status.mutu = n; pasang() }
        }
    }

    override fun onDestroy() {
        Status.riwayat.clear()
        server?.stop(); server = null
        kamera?.unbindAll()
        pekerja.shutdown()
        kunci?.release()
        Status.menyala = false; Status.pin = ""
        super.onDestroy()
    }
}

class FrameAnalyzer : ImageAnalysis.Analyzer {
    private var terakhir = 0L
    private var cek = 0L
    private var lama: IntArray? = null

    // Selisih rata-rata dibuang agar perubahan cahaya menyeluruh tidak dianggap gerakan
    private fun cekGerak(b: Bitmap, kini: Long) {
        val kecil = Bitmap.createScaledBitmap(b, 32, 24, true)
        val baru = IntArray(768) { Color.green(kecil.getPixel(it % 32, it / 32)) }
        lama?.let { l ->
            val geser = (baru.sum() - l.sum()) / 768
            val beda = baru.indices.count { kotlin.math.abs(baru[it] - l[it] - geser) > 25 }
            if (kini > Status.abaikan && beda > 768 * listOf(0.08, 0.04, 0.02)[Status.peka - 1]) {
                Status.gerak = kini
                val jam = System.currentTimeMillis()
                val jpeg = FrameStore.jpeg
                if (jpeg != null && (Status.riwayat.isEmpty() || jam - Status.riwayat.lastKey() > 10_000)) {
                    Status.riwayat[jam] = jpeg
                    while (Status.riwayat.size > 10) Status.riwayat.pollFirstEntry()
                }
            }
        }
        lama = baru
    }
    override fun analyze(image: ImageProxy) {
        image.use {
            val kini = SystemClock.elapsedRealtime()
            if (kini - terakhir < (if (Status.mutu == 0) 200 else 100)) return
            terakhir = kini
            val asli = it.toBitmap()
            val putar = Matrix().apply { postRotate(it.imageInfo.rotationDegrees.toFloat()) }
            val tegak = Bitmap.createBitmap(asli, 0, 0, asli.width, asli.height, putar, true)
            val keluaran = ByteArrayOutputStream()
            tegak.compress(Bitmap.CompressFormat.JPEG, listOf(45, 60, 75)[Status.mutu], keluaran)
            FrameStore.jpeg = keluaran.toByteArray()
            FrameStore.waktu = kini
            if (Status.peka > 0 && kini - cek >= 500) { cek = kini; cekGerak(tegak, kini) }
        }
    }
}
