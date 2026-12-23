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
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private val CALL_PERMISSIONS = arrayOf(
    Manifest.permission.READ_CONTACTS,
    Manifest.permission.READ_PHONE_STATE,
)

private enum class Missing(val explain: String, val action: String) {
    PERMISSIONS("Arayanı tanımak için kişiler ve telefon izni gerekir.", "Telefon iznini ver"),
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

/** Setup of the photo during calls, one permission at a time. */
@Composable
fun CallPhotoCard(contacts: ContactRepository) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Aramada fotoğraf", style = MaterialTheme.typography.titleMedium)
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
    var toBottom by remember { mutableStateOf(CallPhoto.isToBottom(context)) }
    var inUse by remember { mutableStateOf(CallPhoto.isWhileInUse(context)) }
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

    ToggleRow(
        "Aramalarda fotoğrafı göster",
        "Telefonunun kendi tuşları altta açık kalır. Arama bitene kadar kalır; ✕ ile kapatabilirsin.",
        enabled,
    ) {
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
    } ?: Text("✅ Hazır. Fotoğrafı olan kişilerle aramalarda görünür.")

    var height by remember { mutableIntStateOf(CallPhoto.heightPercent(context)) }
    Column {
        Text("Fotoğrafın yüksekliği: %$height")
        Slider(
            value = height.toFloat(),
            onValueChange = { height = it.roundToInt() },
            onValueChangeFinished = { CallPhoto.setHeightPercent(context, height) },
            valueRange = CallPhoto.heights().first.toFloat()..CallPhoto.heights().last.toFloat(),
        )
        Text("Arama tuşlarının üstünü kapatıyorsa azalt.", style = MaterialTheme.typography.bodySmall)
    }

    ToggleRow("Fotoğrafı ekranın altına kadar uzat", "Tuşlar ve mesajlar fotoğrafın önünde, kendi renklerinde durur.", toBottom) {
        toBottom = it
        CallPhoto.setToBottom(context, it)
    }

    ToggleRow("Ben ararken de göster", null, outgoing) {
        outgoing = it
        CallPhoto.setOutgoing(context, it)
    }

    ToggleRow(
        "Telefonu kullanırken gelen aramalarda da göster",
        "Yalnızca telefonun bu aramaları tam ekran açıyorsa aç (Telefon uygulamasının ayarlarında seçilir). Küçük pencerede " +
            "açıyorsa fotoğraf Cevapla ve Reddet'in üstünü kapatabilir.",
        inUse,
    ) {
        inUse = it
        CallPhoto.setWhileInUse(context, it)
    }

    Text(
        "Fotoğraflar bulanıksa “Fotoğrafları getir”e bir kez bas. Büyük halleri uygulamada saklanır; listeyi onaylaman gerekmez.",
        style = MaterialTheme.typography.bodySmall,
    )

    if (missing == null || missing == Missing.ROLE) {
        OutlinedButton(onClick = {
            scope.launch {
                val sample = withContext(Dispatchers.IO) { runCatching { contacts.sampleCaller() }.getOrNull() }
                note = when {
                    sample == null -> "Rehberinde fotoğraflı kişi bulunamadı."
                    !CallOverlay(context.applicationContext, sample).show() -> "Örnek gösterilemedi."
                    else -> null
                }
            }
        }) { Text("Örneğini gör") }
    }
    note?.let { Text(it, color = MaterialTheme.colorScheme.error) }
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
