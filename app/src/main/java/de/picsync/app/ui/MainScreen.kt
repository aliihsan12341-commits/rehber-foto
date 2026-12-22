package de.picsync.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.picsync.app.MainActivity
import de.picsync.app.ContactRepository
import de.picsync.app.SyncEngine
import de.picsync.app.SyncState
import de.picsync.app.WhatsAppSession
import de.picsync.app.AutoSync
import de.picsync.app.WhatsAppSession.Status

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    session: WhatsAppSession,
    sync: SyncEngine,
    contacts: ContactRepository,
    initialOverwrite: Boolean,
    onOverwriteChanged: (Boolean) -> Unit,
    initialConsent: Boolean,
    onConsent: () -> Unit,
    hasContactPermission: () -> Boolean,
) {
    val colors = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()
    MaterialTheme(colorScheme = colors) {
        val status by session.status.collectAsStateWithLifecycle()
        val log by session.log.collectAsStateWithLifecycle()
        val syncState by sync.state.collectAsStateWithLifecycle()
        val excludedCount by sync.excludedCount.collectAsStateWithLifecycle()

        var consented by rememberSaveable { mutableStateOf(initialConsent) }

        Scaffold(topBar = { TopAppBar(title = { Text("Rehber Foto") }) }) { padding ->
            val content = Modifier
                .padding(padding)
                .padding(16.dp)
                .fillMaxSize()
            if (!consented) {
                ConsentScreen(onAccept = { consented = true; onConsent() }, modifier = content)
                return@Scaffold
            }
            val preview = syncState as? SyncState.Preview
            if (status == Status.Connected && preview != null) {
                PreviewScreen(
                    state = preview,
                    contacts = contacts,
                    onToggle = sync::toggle,
                    onSelectAll = sync::setSelection,
                    onApply = sync::apply,
                    onCancel = sync::cancelPreview,
                    modifier = content,
                )
                return@Scaffold
            }
            Column(modifier = content.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                when (val s = status) {
                    Status.Starting, Status.Connecting -> Busy(if (s == Status.Starting) "Başlatılıyor…" else "WhatsApp'a bağlanıyor…")
                    Status.NotPaired -> PairCard(onPair = session::pair)
                    is Status.Pairing -> PairingCodeCard(s.code, onCancel = session::cancelPairing)
                    is Status.Error -> ErrorCard(s.message, onRetry = session::reconnect)
                    Status.Connected -> SyncCard(
                        state = syncState,
                        excludedCount = excludedCount,
                        initialOverwrite = initialOverwrite,
                        onOverwriteChanged = onOverwriteChanged,
                        hasContactPermission = hasContactPermission,
                        onLoadPreview = sync::loadPreview,
                        onClearExclusions = sync::clearExclusions,
                        onDismissResult = sync::dismissResult,
                        onLogout = session::logout,
                    )
                }
                CallPhotoCard(contacts)
                LogView(log, Modifier.height(160.dp))
            }
        }
    }
}

/** Shown once before anything contacts WhatsApp through a linked device. */
@Composable
private fun ConsentScreen(onAccept: () -> Unit, modifier: Modifier = Modifier) {
    var understood by rememberSaveable { mutableStateOf(false) }
    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Başlamadan önce", style = MaterialTheme.typography.headlineSmall)
        Text("Bu uygulama, rehberindeki kişilere WhatsApp profil fotoğraflarını ekler. Hangilerinin kaydedileceğini sen seçersin; aylık güncellemeyi açarsan sormadan yeniler.")

        Text("Risk", style = MaterialTheme.typography.titleMedium)
        Text(
            "Rehber Foto resmi bir WhatsApp uygulaması değildir; WhatsApp veya Meta ile bağlantısı yoktur. " +
                "Hesabına bağlı cihaz olarak eklenir. WhatsApp resmi olmayan uygulamalara izin vermez ve " +
                "bunları kullanan hesapları geçici veya kalıcı olarak kısıtlayabilir.",
        )

        Text("Gizlilik", style = MaterialTheme.typography.titleMedium)
        Text(
            "• Rehberindeki numaralar, WhatsApp kullanıp kullanmadıklarını öğrenmek için yalnızca WhatsApp'a gönderilir.\n" +
                "• Uygulamanın kendi sunucusu yoktur; geliştiriciye hiçbir bilgi gitmez, reklam ve izleme yoktur.\n" +
                "• Bağlı cihaz olduğu için yeni mesajlar teknik olarak bu uygulamaya da ulaşır; uygulama bunları göstermez, saklamaz ve başka yere göndermez. Sohbet geçmişin indirilmez.\n" +
                "• Fotoğraflar telefon rehberine yazılır. Kişilerin Google hesabındaysa Google'a da eşitlenir. Büyük halleri aramalar için yalnızca bu uygulamada saklanır.\n" +
                "• Aramada fotoğraf açıksa arayan veya aradığın numara yalnızca telefonunda, rehberindeki kişiyi bulmak için kullanılır; kaydedilmez.\n" +
                "• Bağlantıyı uygulamadan veya WhatsApp > Bağlı cihazlar'dan istediğin an kesebilirsin.",
        )
        Text("Fotoğraflar kişilere aittir. Yalnızca kendi rehberin için kullan, başkalarıyla paylaşma.")

        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .toggleable(value = understood, role = Role.Checkbox, onValueChange = { understood = it }),
        ) {
            Checkbox(checked = understood, onCheckedChange = null, modifier = Modifier.padding(12.dp))
            Text("Riski ve gizlilik bilgisini okudum, kabul ediyorum.", modifier = Modifier.weight(1f))
        }
        Button(onClick = onAccept, enabled = understood, modifier = Modifier.fillMaxWidth()) { Text("Devam et") }
    }
}

@Composable
private fun Busy(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        CircularProgressIndicator(modifier = Modifier.height(24.dp))
        Text(text)
    }
}

@Composable
private fun PairCard(onPair: (String) -> Unit) {
    var phone by rememberSaveable { mutableStateOf("") }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("WhatsApp'a bağlan", style = MaterialTheme.typography.titleMedium)
            Text(
                "Rehber Foto, WhatsApp Web gibi bağlı cihaz olarak eklenir. " +
                    "Kendi WhatsApp numaranı yaz.",
                style = MaterialTheme.typography.bodyMedium,
            )
            OutlinedTextField(
                value = phone,
                onValueChange = { phone = it },
                label = { Text("Numaran, ör. 0532 123 45 67 veya +49 …") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Button(onClick = { onPair(phone) }, enabled = phone.count(Char::isDigit) >= 8) {
                Text("Bağlama kodu iste")
            }
        }
    }
}

@Composable
private fun PairingCodeCard(code: String?, onCancel: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (code == null) {
                Busy("Bağlama kodu isteniyor…")
            } else {
                Text("Bağlama kodu", style = MaterialTheme.typography.titleMedium)
                Text(code, fontSize = 36.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                val clipboard = LocalClipboardManager.current
                OutlinedButton(onClick = { clipboard.setText(AnnotatedString(code.replace("-", ""))) }) {
                    Text("Kodu kopyala")
                }
                Text(
                    "WhatsApp bir bildirim gösterebilir. Göstermezse: WhatsApp → Bağlı cihazlar → " +
                        "Cihaz bağla → “Bunun yerine telefon numarasıyla bağla” " +
                        "yolunu izleyip bu kodu gir. Kod, Rehber Foto bildiriminde de yazar " +
                        "ve yaklaşık 2 dakika geçerlidir.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            TextButton(onClick = onCancel) { Text("Vazgeç") }
        }
    }
}

@Composable
private fun ErrorCard(message: String, onRetry: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Hata", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.error)
            Text(message)
            Button(onClick = onRetry) { Text("Tekrar dene") }
        }
    }
}

@Composable
private fun SyncCard(
    state: SyncState,
    excludedCount: Int,
    initialOverwrite: Boolean,
    onOverwriteChanged: (Boolean) -> Unit,
    hasContactPermission: () -> Boolean,
    onLoadPreview: (Boolean) -> Unit,
    onClearExclusions: () -> Unit,
    onDismissResult: () -> Unit,
    onLogout: () -> Unit,
) {
    var overwrite by rememberSaveable { mutableStateOf(initialOverwrite) }
    val context = LocalContext.current
    var permissionDenied by remember { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        permissionDenied = !result.values.all { it }
        if (!permissionDenied) onLoadPreview(overwrite)
    }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("✅ WhatsApp'a bağlı", style = MaterialTheme.typography.titleMedium)

            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Mevcut fotoğrafları değiştirmeyi öner")
                    Text(
                        "Kapalıyken fotoğrafı olan kişiler kendiliğinden seçilmez",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Switch(
                    checked = overwrite,
                    enabled = !state.busy,
                    onCheckedChange = { overwrite = it; onOverwriteChanged(it) },
                )
            }

            var auto by remember { mutableStateOf(AutoSync.isEnabled(context)) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Ayda bir kendiliğinden güncelle")
                    Text(
                        "Değişen fotoğraflar yenilenir, fotoğrafı olmayanlara eklenir; sana sorulmaz. Kendi koyduğun fotoğraflara " +
                            "dokunulmaz. WhatsApp bağlantısı açık kalmalı.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Switch(checked = auto, onCheckedChange = { auto = it; AutoSync.setEnabled(context, it) })
            }

            Button(
                enabled = !state.busy,
                onClick = {
                    if (hasContactPermission()) onLoadPreview(overwrite)
                    else permissionLauncher.launch(MainActivity.CONTACT_PERMISSIONS)
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (state.busy) "Lütfen bekle…" else "Fotoğrafları getir") }

            if (permissionDenied) {
                Text("Kişilere erişim izni olmadan çalışamaz.", color = MaterialTheme.colorScheme.error)
            }

            StateView(state, onDismissResult)

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onLogout, enabled = !state.busy) { Text("WhatsApp bağlantısını kes") }
                if (excludedCount > 0) {
                    TextButton(onClick = onClearExclusions, enabled = !state.busy) {
                        Text("İstenmeyenleri sıfırla ($excludedCount)")
                    }
                }
            }
        }
    }
}

@Composable
private fun StateView(state: SyncState, onDismiss: () -> Unit) {
    when (state) {
        SyncState.Idle, is SyncState.Preview -> Unit
        is SyncState.Loading -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(if (state.total > 0) "${state.phase} (${state.done}/${state.total})" else state.phase)
            if (state.total > 0) {
                LinearProgressIndicator(progress = { state.done.toFloat() / state.total }, modifier = Modifier.fillMaxWidth())
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }
        is SyncState.Applying -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Fotoğraflar kaydediliyor (${state.done}/${state.total})")
            LinearProgressIndicator(
                progress = { if (state.total == 0) 1f else state.done.toFloat() / state.total },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        is SyncState.Done -> Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Bitti: ${state.updated} fotoğraf kaydedildi" +
                    (if (state.failed > 0) ", ${state.failed} başarısız" else "") +
                    (if (state.excluded > 0) ", ${state.excluded} kişi atlandı" else ""),
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onDismiss) { Text("Tamam") }
        }
        is SyncState.Failed -> Text("Durdu: ${state.message}", color = MaterialTheme.colorScheme.error)
    }
}

@Composable
private fun LogView(lines: List<String>, modifier: Modifier = Modifier) {
    val state = rememberLazyListState()
    LaunchedEffect(lines.size) { if (lines.isNotEmpty()) state.scrollToItem(lines.lastIndex) }
    Column(modifier) {
        Text("Kayıtlar", style = MaterialTheme.typography.labelLarge)
        Spacer(Modifier.height(4.dp))
        LazyColumn(state = state, modifier = Modifier.fillMaxSize()) {
            items(lines) { Text(it, fontFamily = FontFamily.Monospace, fontSize = 11.sp) }
        }
    }
}
