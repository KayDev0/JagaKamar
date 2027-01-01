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
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.text.font.FontWeight
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.animation.core.*
import androidx.compose.ui.draw.*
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
    "Privasi" to "Gambar hanya dikirim ke perangkat yang memasukkan PIN. Tidak ada rekaman video. Maksimal 10 foto gerakan disimpan sementara di memori dan hilang saat siaran dihentikan. Tidak dikirim ke server. Tanpa akun, iklan, atau pelacak. Hapus data aplikasi untuk menghapus pengaturan. Kontak: kaydev012@gmail.com",
    "Keamanan" to "Koneksi HTTPS dengan sertifikat buatan sendiri, sehingga browser akan memberi peringatan. Cocokkan sidik jari sertifikat dengan yang tampil di HP kamera. Pakai hanya di Wi-Fi pribadi atau hotspot berkata sandi. Jangan buka port 8080 ke internet.",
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
        enableEdgeToEdge()
        setContent {
            val warna = if (isSystemInDarkTheme()) darkColorScheme(primary = Color(0xFF7CC0D8),
                background = Color(0xFF101A21), surface = Color(0xFF1A2731), error = Color(0xFFFF8A7D))
            else lightColorScheme(primary = Color(0xFF1F5F78), background = Color(0xFFF5F7F8),
                surface = Color.White, error = Color(0xFFB3362B))
            MaterialTheme(warna) {
                Surface(Modifier.fillMaxSize(), color = warna.background) {
                    var memuat by rememberSaveable { mutableStateOf(true) }
                    LaunchedEffect(Unit) { delay(1200); memuat = false }
                    Crossfade(memuat, label = "buka") {
                        if (it) Box(Modifier.fillMaxSize(), Alignment.Center) { LoadingLampu("Memuat JagaKamar") }
                        else Aplikasi()
                    }
                }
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
        var mutu by remember { mutableStateOf(pref.getInt("mutu", 1)) }
        var peka by remember { mutableStateOf(pref.getInt("peka", 0)) }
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
                    Intent(this, CameraService::class.java).putExtra("depan", depan)
                        .putExtra("mutu", mutu).putExtra("peka", peka))
            else Status.pesan = "Izin kamera diperlukan. Aktifkan di Pengaturan."
        }
        BackHandler(tentang) { tentang = false }

        Column(Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (!setuju) {
                Kepala("Sebelum mulai", "Baca dan setujui dulu, ya")
                syarat.lines().forEachIndexed { i, t ->
                    Muncul(i) {
                        Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(32.dp).background(Color(0xFFFFC23D), CircleShape), Alignment.Center) {
                                    Text("${i + 1}", color = Color(0xFF14232D), fontWeight = FontWeight.Bold) }
                                Text(t.substringAfter(". "), Modifier.padding(start = 12.dp))
                            }
                        }
                    }
                }
                Row {
                    TextButton({ dialog = "Privasi" }) { Text("Kebijakan privasi") }
                    TextButton({ dialog = "Keamanan" }) { Text("Batas keamanan") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(centang, { centang = it })
                    Text("Saya sudah membaca dan setuju")
                }
                Button({ pref.edit().putBoolean("setuju", true).apply(); setuju = true },
                    Modifier.fillMaxWidth().height(56.dp), enabled = centang, shape = RoundedCornerShape(16.dp)) { Text("Lanjut", fontSize = 18.sp) }
            } else if (tentang) {
                Kepala("JagaKamar 0.6", "Dibuat oleh KayDev Team")
                Muncul(1) { Kontak("Email", "kaydev012@gmail.com", "mailto:kaydev012@gmail.com") }
                Muncul(2) { Kontak("Telegram", "t.me/kaydevstore", "https://t.me/kaydevstore") }
                Text("Ada masalah atau saran? Hubungi kami.")
                info.keys.forEachIndexed { i, k ->
                    Muncul(i + 3) { OutlinedButton({ dialog = k }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) { Text(k) } }
                }
                TextButton({ tentang = false }) { Text("Kembali") }
            } else {
                Banner(Status.menyala) { tentang = true }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Kotak("Baterai", "${daya.persen}%", Modifier.weight(1f))
                    Kotak("Suhu", "${daya.suhu} °C", Modifier.weight(1f))
                    Kotak("Daya", if (daya.dicas) "Dicas" else "Baterai", Modifier.weight(1f))
                }
                if (!daya.dicas || daya.persen < 20) Text("Sambungkan charger agar kamera tidak mati", color = MaterialTheme.colorScheme.error)
                if (Status.pesan.isNotEmpty()) Text(Status.pesan, color = MaterialTheme.colorScheme.error)
                if (!Status.menyala) {
                    Pilihan("Kamera", listOf("Belakang", "Depan"), if (depan) 1 else 0) {
                        depan = it == 1; pref.edit().putBoolean("depan", depan).apply() }
                    Pilihan("Kualitas", listOf("Hemat", "Sedang", "Tajam"), mutu) {
                        mutu = it; pref.edit().putInt("mutu", it).apply() }
                    Pilihan("Deteksi gerakan", listOf("Mati", "Rendah", "Sedang", "Tinggi"), peka) {
                        peka = it; pref.edit().putInt("peka", it).apply() }
                    Button({
                        val minta = mutableListOf(Manifest.permission.CAMERA)
                        if (Build.VERSION.SDK_INT >= 33) minta.add(Manifest.permission.POST_NOTIFICATIONS)
                        izin.launch(minta.toTypedArray())
                    }, Modifier.fillMaxWidth().height(56.dp), shape = RoundedCornerShape(14.dp)) { Text("Mulai pantau", fontSize = 18.sp) }
                } else {
                    val g = gambar
                    if (g == null) LoadingLampu("Menyiapkan kamera")
                    else Image(g, "Pratinjau", Modifier.heightIn(max = 320.dp).clip(RoundedCornerShape(20.dp)))
                    val url = ip?.let { "https://$it:8080" }
                    Text(url ?: "Sambungkan ke Wi-Fi atau hotspot", fontSize = 20.sp)
                    if (url != null) Image(remember(url) { qr(url).asImageBitmap() }, "QR alamat", Modifier.size(180.dp))
                    Text("Nama pengguna: kay")
                    Text("Sidik jari sertifikat (SHA-256)\n${Status.sidik}", fontSize = 12.sp)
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

@Composable
private fun Banner(nyala: Boolean, tentang: () -> Unit) {
    val denyut by rememberInfiniteTransition(label = "l").animateFloat(0.35f, 1f,
        infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "a")
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
        .background(Brush.linearGradient(listOf(Color(0xFF1F5F78), Color(0xFF14232D)))).padding(20.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(16.dp).alpha(if (nyala) denyut else 1f)
            .background(if (nyala) Color(0xFFFFC23D) else Color.Gray, CircleShape))
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text("JagaKamar", fontSize = 24.sp, color = Color.White)
            Text(if (nyala) "Kamera menyala" else "Siap memantau", color = Color(0xFFCFE3EA))
        }
        TextButton(tentang) { Text("Tentang", color = Color.White) }
    }
}

@Composable
private fun Kotak(judul: String, isi: String, m: Modifier) = Card(m, shape = RoundedCornerShape(16.dp)) {
    Column(Modifier.padding(12.dp)) { Text(judul, fontSize = 13.sp); Text(isi, fontSize = 18.sp) }
}

@Composable
private fun Pilihan(judul: String, isi: List<String>, dipilih: Int, pilih: (Int) -> Unit) =
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.padding(12.dp)) {
            Text(judul)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                isi.forEachIndexed { i, t -> FilterChip(i == dipilih, { pilih(i) }, { Text(t) }) }
            }
        }
    }

@Composable
private fun LoadingLampu(teks: String) {
    val p by rememberInfiniteTransition(label = "muat").animateFloat(0f, 1f,
        infiniteRepeatable(tween(1200)), label = "p")
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(96.dp), Alignment.Center) {
            Box(Modifier.size(96.dp).scale(0.3f + 0.7f * p).alpha(1f - p).background(Color(0xFFFFC23D), CircleShape))
            Box(Modifier.size(32.dp).background(Color(0xFFF2A900), CircleShape))
        }
        Text(teks, Modifier.padding(top = 16.dp))
    }
}

@Composable
private fun Muncul(urut: Int, isi: @Composable () -> Unit) {
    val tampil = remember { MutableTransitionState(false).apply { targetState = true } }
    AnimatedVisibility(tampil, enter = fadeIn(tween(400, urut * 90)) +
        slideInVertically(tween(400, urut * 90)) { it / 2 }) { isi() }
}

@Composable
private fun Kepala(judul: String, sub: String) =
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp))
        .background(Brush.linearGradient(listOf(Color(0xFF1F5F78), Color(0xFF14232D)))).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(56.dp).border(6.dp, Color.White, CircleShape), Alignment.Center) {
            Box(Modifier.size(18.dp).background(Color(0xFFFFC23D), CircleShape)) }
        Text(judul, Modifier.padding(top = 12.dp), color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Text(sub, color = Color(0xFFCFE3EA))
    }

@Composable
private fun Kontak(judul: String, isi: String, tautan: String) {
    val buka = androidx.compose.ui.platform.LocalUriHandler.current
    Card({ runCatching { buka.openUri(tautan) } }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.padding(16.dp)) {
            Text(judul, fontSize = 13.sp)
            Text(isi, fontSize = 18.sp, color = MaterialTheme.colorScheme.primary)
        }
    }
}
