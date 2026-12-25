package com.maty.gastos.ui

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.PersistableBundle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.maty.gastos.data.SyncState
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val STEPS = listOf(
    "Abrí tu planilla en la compu y entrá a Extensiones, Apps Script.",
    "Borrá lo que aparezca, pegá el código y guardá.",
    "Tocá Implementar, Nueva implementación, y elegí el tipo Aplicación web.",
    "En Ejecutar como dejá Yo, y en Quién tiene acceso elegí Cualquier persona. Tocá Implementar.",
    "Autorizá con tu cuenta. Google avisa que no verificó la aplicación, porque es un código tuyo: tocá Configuración avanzada y seguí.",
    "Copiá la URL que termina en /exec y pegala acá abajo.",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SheetScreen(
    sync: SyncState,
    syncing: Boolean,
    snackbar: SnackbarHostState,
    code: () -> String,
    onConnect: (String) -> Unit,
    onSendMissing: () -> Unit,
    onRetry: () -> Unit,
    onDisconnect: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var url by rememberSaveable { mutableStateOf("") }
    var copied by remember { mutableStateOf(false) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Planilla de Google") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver") }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (syncing) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (sync.connected) {
                Text("Conectada", style = MaterialTheme.typography.titleLarge)
                Text("Cada gasto que cargues, edites o borres en la app cambia también en tu planilla.")
                if (sync.lastOk > 0) Muted("Último envío: " + Instant.ofEpochMilli(sync.lastOk).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")))
                if (sync.ops.isNotEmpty()) Text(if (sync.ops.size == 1) "Hay 1 cambio esperando" else "Hay ${sync.ops.size} cambios esperando")
                if (sync.error.isNotEmpty()) Text(sync.error, color = MaterialTheme.colorScheme.error)
                Button(onClick = onSendMissing, enabled = !syncing) { Text("Mandar los gastos que falten") }
                Muted("Compara la app con la planilla y agrega solo lo que no está. No borra ni repite nada.")
                if (sync.ops.isNotEmpty()) OutlinedButton(onClick = onRetry, enabled = !syncing) { Text("Reintentar ahora") }
                TextButton(onClick = onDisconnect) { Text("Desconectar") }
                Muted("Lo que cambies directo en la planilla no vuelve solo a la app: para eso está Importar Excel.")
            } else {
                Text("Hacé que cada gasto aparezca solo en tu planilla. Se configura una vez y es más cómodo con la compu.")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        val clip = ClipData.newPlainText("Código para la planilla", code())
                        // El código lleva la clave: que Android no lo muestre en la vista previa.
                        clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
                        (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(clip)
                        copied = true
                    }) { Text(if (copied) "Copiado" else "Copiar el código") }
                    OutlinedButton(onClick = {
                        val send = Intent(Intent.ACTION_SEND).setType(ClipDescription.MIMETYPE_TEXT_PLAIN)
                            .putExtra(Intent.EXTRA_SUBJECT, "Código para la planilla de gastos").putExtra(Intent.EXTRA_TEXT, code())
                        context.startActivity(Intent.createChooser(send, "Mandármelo a la compu"))
                    }) { Text("Mandármelo") }
                }
                STEPS.forEachIndexed { i, t ->
                    Row(verticalAlignment = Alignment.Top) {
                        Text("${i + 1}.", fontWeight = FontWeight.Bold, modifier = Modifier.padding(end = 8.dp))
                        Text(t)
                    }
                }
                OutlinedTextField(
                    value = url, onValueChange = { url = it }, singleLine = true,
                    label = { Text("URL de la aplicación web") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(onClick = { code(); onConnect(url) }, enabled = url.isNotBlank() && !syncing) { Text("Conectar") }
                Muted("El código lleva una clave que solo conoce esta app. No lo compartas con nadie: con la clave y la URL se pueden anotar o borrar gastos.")
            }
        }
    }
}
