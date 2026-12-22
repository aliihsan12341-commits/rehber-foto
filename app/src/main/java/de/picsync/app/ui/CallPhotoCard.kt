package de.picsync.app.ui

import android.Manifest
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import de.picsync.app.CallOverlay
import de.picsync.app.CallPhoto
import de.picsync.app.ContactRepository
import de.picsync.app.QuickReply
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val CALL_PERMISSIONS = arrayOf(
    Manifest.permission.READ_CONTACTS,
    Manifest.permission.READ_PHONE_STATE,
    Manifest.permission.ANSWER_PHONE_CALLS,
)

private enum class Missing(val explain: String, val action: String) {
    PERMISSIONS("Arayanı tanımak ve düğmelerin çalışması için kişiler ve telefon izni gerekir.", "Telefon iznini ver"),
    OVERLAY("Fotoğrafın arama ekranının üstünde görünmesi için “Diğer uygulamaların üzerinde göster” izni gerekir.", "Üstte gösterme iznini aç"),
    ROLE(
        "Android'in gelen aramaları bildirmesi için bu uygulama “arayan kimliği ve spam” uygulaması olarak seçilmelidir. " +
            "Truecaller gibi bir uygulama kullanıyorsan onun yerine geçer. Hiçbir arama engellenmez.",
        "Uygulamayı seç",
    ),
}

@RequiresApi(Build.VERSION_CODES.Q)
private fun firstMissing(context: Context): Missing? = when {
    CALL_PERMISSIONS.any { ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED } -> Missing.PERMISSIONS
    !Settings.canDrawOverlays(context) -> Missing.OVERLAY
    !context.getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_CALL_SCREENING) -> Missing.ROLE
    else -> null
}

/** Setup of the full-screen caller photo, one permission at a time. */
@Composable
fun CallPhotoCard(contacts: ContactRepository) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Aramada tam ekran fotoğraf", style = MaterialTheme.typography.titleMedium)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                CallPhotoSettings(contacts)
            } else {
                Text("Bu özellik Android 10 ve üstünde çalışır.")
            }
        }
    }
}

@RequiresApi(Build.VERSION_CODES.Q)
@Composable
private fun CallPhotoSettings(contacts: ContactRepository) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var enabled by remember { mutableStateOf(CallPhoto.isEnabled(context)) }
    var outgoing by remember { mutableStateOf(CallPhoto.isOutgoing(context)) }
    var fill by remember { mutableStateOf(CallPhoto.isFill(context)) }
    var missing by remember { mutableStateOf(firstMissing(context)) }
    var note by remember { mutableStateOf<String?>(null) }
    val refresh = { missing = firstMissing(context) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refresh() }

    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        refresh()
        // After a second refusal Android no longer shows the dialog.
        note = if (result.values.all { it }) null else "İzin verilmedi. Pencere çıkmıyorsa Ayarlar > Uygulamalar > Rehber Foto > İzinler'den aç."
    }
    val settings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { refresh() }

    ToggleRow("Arama gelince fotoğrafı tam ekran göster", null, enabled) {
        enabled = it
        CallPhoto.setEnabled(context, it)
    }
    if (!enabled) return

    missing?.let { step ->
        Text(step.explain, style = MaterialTheme.typography.bodyMedium)
        Button(onClick = {
            when (step) {
                Missing.PERMISSIONS -> permissions.launch(CALL_PERMISSIONS)
                Missing.OVERLAY -> settings.launch(
                    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")),
                )
                Missing.ROLE -> settings.launch(
                    context.getSystemService(RoleManager::class.java).createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING),
                )
            }
        }) { Text(step.action) }
    } ?: Text("✅ Hazır. Fotoğrafı olan kişilerle aramalarda tam ekran görünür.")

    ToggleRow(
        "Ben ararken de göster",
        "Fotoğraf 8 saniye görünür. Hoparlör ve tuşlar için ekrana dokununca hemen kapanır.",
        outgoing,
    ) {
        outgoing = it
        CallPhoto.setOutgoing(context, it)
    }

    ToggleRow(
        "Fotoğrafı tüm ekrana yay",
        "Kapalı: tam genişlikte ve net, arkası bulanık. Açık: ekranı doldurur, kenarları kırpılır ve biraz yumuşar.",
        fill,
    ) {
        fill = it
        CallPhoto.setFill(context, it)
    }

    QuickReplySettings()

    if (missing == null || missing == Missing.ROLE) {
        OutlinedButton(onClick = {
            scope.launch {
                val sample = withContext(Dispatchers.IO) { runCatching { contacts.sampleCaller() }.getOrNull() }
                note = when {
                    sample == null -> "Rehberinde fotoğraflı kişi bulunamadı."
                    !CallOverlay(context.applicationContext, sample, isPreview = true).show() -> "Örnek gösterilemedi."
                    else -> null
                }
            }
        }) { Text("Örneğini gör") }
    }
    note?.let { Text(it, color = MaterialTheme.colorScheme.error) }
}

@Composable
private fun QuickReplySettings() {
    val context = LocalContext.current
    var direct by remember { mutableStateOf(QuickReply.isDirect(context)) }
    var editing by remember { mutableStateOf(false) }
    val texts = remember { mutableStateListOf<String>() }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        QuickReply.setDirect(context, granted)
        direct = granted
    }

    ToggleRow(
        "Hazır mesajı doğrudan gönder",
        "Açık: dokununca SMS hemen gider, operatörün ücret alabilir. Kapalı: mesaj uygulaması hazır metinle açılır.",
        direct,
    ) { on ->
        if (on && !QuickReply.hasPermission(context)) {
            permission.launch(Manifest.permission.SEND_SMS)
        } else {
            QuickReply.setDirect(context, on)
            direct = on
        }
    }

    if (!editing) {
        TextButton(onClick = {
            texts.clear()
            texts.addAll(QuickReply.load(context))
            while (texts.size < QuickReply.MAX) texts.add("")
            editing = true
        }) { Text("Hazır mesajları düzenle") }
        return
    }
    texts.forEachIndexed { i, value ->
        OutlinedTextField(
            value = value,
            onValueChange = { texts[i] = it },
            label = { Text("Mesaj ${i + 1}") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = {
            QuickReply.save(context, texts)
            editing = false
        }) { Text("Kaydet") }
        TextButton(onClick = { editing = false }) { Text("Vazgeç") }
    }
}

@Composable
private fun ToggleRow(title: String, detail: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title)
            detail?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
