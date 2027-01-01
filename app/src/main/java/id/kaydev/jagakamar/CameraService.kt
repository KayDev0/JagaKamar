package id.kaydev.jagakamar

import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.graphics.*
import android.os.*
import androidx.camera.core.*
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
}

fun baterai(c: Context): Pair<Int, Float> {
    val i = c.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    val persen = (i?.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) ?: 0) * 100 /
        (i?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100)
    return persen to (i?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10f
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
        server = MjpegServer(pin).also { it.start() }
        kunci = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "jagakamar:siaran").also { it.acquire() }
        Status.pin = pin; Status.pesan = ""; Status.menyala = true

        val masaDepan = ProcessCameraProvider.getInstance(this)
        masaDepan.addListener({
            if (server == null) return@addListener
            try {
                val analisis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                analisis.setAnalyzer(pekerja, FrameAnalyzer())
                kamera = masaDepan.get().also {
                    it.unbindAll()
                    it.bindToLifecycle(this, if (depan) CameraSelector.DEFAULT_FRONT_CAMERA
                        else CameraSelector.DEFAULT_BACK_CAMERA, analisis)
                }
            } catch (e: Exception) {
                Status.pesan = "Kamera gagal: ${e.message}"
                stopSelf()
            }
        }, ContextCompat.getMainExecutor(this))

        lifecycleScope.launch {
            while (isActive) {
                if (baterai(this@CameraService).second >= 45f) {
                    Status.pesan = "Dihentikan: suhu baterai mencapai 45 °C"
                    stopSelf()
                }
                delay(10_000)
            }
        }
    }

    override fun onDestroy() {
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
    override fun analyze(image: ImageProxy) {
        image.use {
            val kini = SystemClock.elapsedRealtime()
            if (kini - terakhir < 100) return
            terakhir = kini
            val asli = it.toBitmap()
            val putar = Matrix().apply { postRotate(it.imageInfo.rotationDegrees.toFloat()) }
            val tegak = Bitmap.createBitmap(asli, 0, 0, asli.width, asli.height, putar, true)
            val keluaran = ByteArrayOutputStream()
            tegak.compress(Bitmap.CompressFormat.JPEG, 60, keluaran)
            FrameStore.jpeg = keluaran.toByteArray()
        }
    }
}
