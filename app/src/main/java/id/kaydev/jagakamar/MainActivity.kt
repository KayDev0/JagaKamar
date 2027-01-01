package id.kaydev.jagakamar

import android.Manifest
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.*
import androidx.compose.ui.unit.*
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import java.net.Inet4Address
import java.net.NetworkInterface
import kotlinx.coroutines.delay

private val syarat = """
1. Dipakai untuk memantau ruang atau barang milik sendiri.
2. Orang yang bisa terekam sudah diberi tahu dan setuju.
3. Tidak dipasang di kamar mandi, ruang ganti, atau tempat pribadi orang lain.
4. Tidak untuk memata-matai secara diam-diam.
5. Bukan sistem keamanan bersertifikat dan bisa terputus kapan saja.
6. PIN, jaringan, dan kondisi HP dijaga sendiri.
""".trimIndent()
private val info = mapOf(
    "Privasi" to "Gambar hanya dikirim ke perangkat yang memasukkan PIN. Tidak direkam, tidak dikirim ke server. Tanpa akun, iklan, atau pelacak. Hapus data aplikasi untuk menghapus pengaturan.",
    "Keamanan" to "Koneksi HTTP TANPA enkripsi: orang di jaringan yang sama bisa menyadap PIN dan gambar. Pakai hanya di Wi-Fi pribadi atau hotspot berkata sandi. Jangan buka port 8080 ke internet.",
    "Persyaratan" to syarat)

private fun alamat(): String? = runCatching {
    NetworkInterface.getNetworkInterfaces().toList()
        .filter { it.isUp && (it.name.startsWith("wlan") || it.name.startsWith("ap") || it.name.startsWith("swlan")) }
        .flatMap { it.inetAddresses.toList() }
        .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }?.hostAddress
}.getOrNull()

private fun qr(teks: String): Bitmap {
    val m = QRCodeWriter().encode(teks, BarcodeFormat.QR_CODE, 400, 400)
    return Bitmap.createBitmap(IntArray(160000) { if (m[it % 400, it / 400]) -0x1000000 else -1 },
        400, 400, Bitmap.Config.RGB_565)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        setContent {
            val warna = if (isSystemInDarkTheme()) darkColorScheme(primary = Color(0xFF7CC0D8),
                background = Color(0xFF101A21), surface = Color(0xFF1A2731), error = Color(0xFFFF8A7D))
            else lightColorScheme(primary = Color(0xFF1F5F78), background = Color(0xFFF5F7F8),
                surface = Color.White, error = Color(0xFFB3362B))
            MaterialTheme(warna) {
                Surface(Modifier.fillMaxSize(), color = warna.background) { Aplikasi() }
            }
        }
    }

    private fun redupkan(ya: Boolean) {
        window.attributes = window.attributes.apply { screenBrightness = if (ya) 0.01f else -1f }
        if (ya) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    @Composable
    private fun Aplikasi() {
        val pref = remember { getSharedPreferences("jagakamar", MODE_PRIVATE) }
        var setuju by remember { mutableStateOf(pref.getBoolean("setuju", false)) }
        var depan by remember { mutableStateOf(pref.getBoolean("depan", false)) }
        var centang by remember { mutableStateOf(false) }
        var tentang by remember { mutableStateOf(false) }
        var dialog by remember { mutableStateOf<String?>(null) }
        var redup by remember { mutableStateOf(false) }
        var ip by remember { mutableStateOf(alamat()) }
        var daya by remember { mutableStateOf(baterai(this)) }
        var gambar by remember { mutableStateOf<ImageBitmap?>(null) }

        LaunchedEffect(Unit) {
            var n = 0
            while (true) {
                gambar = FrameStore.jpeg?.let { BitmapFactory.decodeByteArray(it, 0, it.size).asImageBitmap() }
                if (n++ % 10 == 0) { ip = alamat(); daya = baterai(this@MainActivity) }
                delay(200)
            }
        }
        LaunchedEffect(Status.menyala) { if (!Status.menyala) { redup = false; redupkan(false) } }

        val izin = rememberLauncherForActivityResult(RequestMultiplePermissions()) { hasil ->
            if (hasil[Manifest.permission.CAMERA] == true)
                ContextCompat.startForegroundService(this,
                    Intent(this, CameraService::class.java).putExtra("depan", depan))
            else Status.pesan = "Izin kamera diperlukan. Aktifkan di Pengaturan."
        }
        BackHandler(tentang) { tentang = false }

        Column(Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (!setuju) {
                Text("Sebelum mulai", fontSize = 24.sp)
                Text(syarat)
                TextButton({ dialog = "Privasi" }) { Text("Kebijakan privasi") }
                TextButton({ dialog = "Keamanan" }) { Text("Batas keamanan") }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(centang, { centang = it })
                    Text("Saya sudah membaca dan setuju")
                }
                Button({ pref.edit().putBoolean("setuju", true).apply(); setuju = true }, enabled = centang) { Text("Lanjut") }
            } else if (tentang) {
                Text("JagaKamar 0.1\nKayDev Team", fontSize = 24.sp)
                info.keys.forEach { k -> TextButton({ dialog = k }) { Text(k) } }
                Button({ tentang = false }) { Text("Kembali") }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (Status.menyala) {
                        Box(Modifier.size(12.dp).background(Color(0xFFF2A900), CircleShape))
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(if (Status.menyala) "Kamera menyala" else "JagaKamar", fontSize = 24.sp)
                    TextButton({ tentang = true }) { Text("Tentang") }
                }
                Text("Baterai ${daya.first}% · ${daya.second} °C")
                if (Status.pesan.isNotEmpty()) Text(Status.pesan, color = MaterialTheme.colorScheme.error)
                if (!Status.menyala) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Kamera depan  ")
                        Switch(depan, { depan = it; pref.edit().putBoolean("depan", it).apply() })
                    }
                    Button({
                        val minta = mutableListOf(Manifest.permission.CAMERA)
                        if (Build.VERSION.SDK_INT >= 33) minta.add(Manifest.permission.POST_NOTIFICATIONS)
                        izin.launch(minta.toTypedArray())
                    }) { Text("Mulai pantau") }
                } else {
                    val g = gambar
                    if (g == null) { CircularProgressIndicator(color = Color(0xFFF2A900)); Text("Menyiapkan kamera") }
                    else Image(g, "Pratinjau", Modifier.heightIn(max = 280.dp))
                    val url = ip?.let { "http://$it:8080" }
                    Text(url ?: "Sambungkan ke Wi-Fi atau hotspot", fontSize = 20.sp)
                    if (url != null) Image(remember(url) { qr(url).asImageBitmap() }, "QR alamat", Modifier.size(180.dp))
                    Text("Nama pengguna: kay")
                    Text(Status.pin, fontSize = 40.sp, letterSpacing = 8.sp)
                    OutlinedButton({ redup = !redup; redupkan(redup) }) { Text(if (redup) "Terangkan" else "Redupkan") }
                    Button({ stopService(Intent(this@MainActivity, CameraService::class.java)) },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) { Text("Stop") }
                }
            }
        }
        dialog?.let { k ->
            AlertDialog({ dialog = null }, confirmButton = { TextButton({ dialog = null }) { Text("Tutup") } },
                title = { Text(k) }, text = { Text(info.getValue(k), Modifier.verticalScroll(rememberScrollState())) })
        }
    }
}
