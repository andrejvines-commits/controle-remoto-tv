package br.com.controleremototv

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import br.com.controleremototv.remote.ConnectionState
import br.com.controleremototv.remote.RemoteCommand
import br.com.controleremototv.remote.RemoteCommandType
import br.com.controleremototv.remote.RemoteReceiver
import br.com.controleremototv.remote.RemoteTv
import br.com.controleremototv.remote.RemoteViewModel
import br.com.controleremototv.remote.BluetoothRemoteTransport
import br.com.controleremototv.update.UpdateManager
import kotlinx.coroutines.launch

@Composable
fun RemoteTheme(content: @Composable () -> Unit) {
    val colors = darkColorScheme(
        primary = Color(0xFFFFB000),
        onPrimary = Color.White,
        primaryContainer = Color(0xFF3A321F),
        onPrimaryContainer = Color(0xFFFFE7A3),
        secondary = Color(0xFFFFC93C),
        background = Color(0xFF090D1F),
        surface = Color(0xFF11162B),
        surfaceVariant = Color(0xFF171D3A),
        onSurfaceVariant = Color(0xFFAEB4CF),
        outline = Color(0xFF303858),
    )
    MaterialTheme(colorScheme = colors, content = content)
}

@Composable
fun ControllerScreen(
    viewModel: RemoteViewModel,
    updateManager: UpdateManager,
    requestBluetooth: () -> Unit,
    activateTvMode: () -> Unit,
) {
    val connection by viewModel.connection.collectAsState()
    val devices by viewModel.devices.collectAsState()
    val scanning by viewModel.scanning.collectAsState()
    var manualAddress by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }
    var pairingAddress by remember { mutableStateOf<String?>(null) }
    var pairError by remember { mutableStateOf<String?>(null) }
    var text by remember { mutableStateOf("") }
    var mouseMode by remember { mutableStateOf(false) }
    var bluetoothInfo by remember { mutableStateOf(false) }
    var updateMessage by remember { mutableStateOf<String?>(null) }

    if (pairingAddress != null) {
        AlertDialog(
            onDismissRequest = { pairingAddress = null },
            title = { Text("Confirmar na TV") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Digite o PIN exibido na tela da TV.")
                    OutlinedTextField(
                        value = pin,
                        onValueChange = { pin = it.filter(Char::isDigit).take(6) },
                        label = { Text("PIN") },
                        singleLine = true,
                    )
                    pairError?.let { Text(it, color = Color(0xFFFF4D6D)) }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = pin.length == 6,
                    onClick = {
                        viewModel.pair(
                            pairingAddress!!,
                            pin,
                            { pairingAddress = null; pin = ""; pairError = null },
                            { pairError = it },
                        )
                    },
                ) { Text("Parear") }
            },
            dismissButton = { TextButton(onClick = { pairingAddress = null }) { Text("Cancelar") } },
        )
    }

    if (bluetoothInfo) {
        AlertDialog(
            onDismissRequest = { bluetoothInfo = false },
            title = { Text("Bluetooth") },
            text = { Text("O Bluetooth desta versão controla apenas o aplicativo instalado na TV. O Android não permite que um aplicativo normal emule HID físico sem APIs privilegiadas ou acesso especial do sistema.") },
            confirmButton = { TextButton(onClick = { bluetoothInfo = false }) { Text("Entendi") } },
        )
    }

    updateMessage?.let { message ->
        AlertDialog(
            onDismissRequest = { updateMessage = null },
            title = { Text("Atualização") },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = { updateMessage = null }) { Text("OK") } },
        )
    }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF11162B), Color(0xFF090D1F))))
            .padding(12.dp),
    ) {
        val landscape = maxWidth > maxHeight
        if (landscape) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(
                    Modifier.weight(0.48f).fillMaxHeight().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    StatusCard(connection, viewModel, {
                        requestBluetooth()
                        bluetoothInfo = true
                    }, activateTvMode)
                    if (mouseMode) Touchpad(viewModel, Modifier.fillMaxWidth().height(220.dp))
                    else DPad(viewModel)
                }
                Column(
                    Modifier.weight(0.52f).fillMaxHeight().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    ModeRow(mouseMode, { mouseMode = false }, { mouseMode = true })
                    ControlButtons(viewModel)
                    TextCard(viewModel, text) { text = it }
                    DiscoveryCard(devices, scanning, manualAddress, { manualAddress = it }, viewModel) { pairingAddress = it }
                    UpdateCard(updateManager) { updateMessage = it }
                }
            }
        } else {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                StatusCard(connection, viewModel, {
                    requestBluetooth()
                    bluetoothInfo = true
                }, activateTvMode)
                if (mouseMode) Touchpad(viewModel, Modifier.fillMaxWidth().height(220.dp))
                else DPad(viewModel)
                ModeRow(mouseMode, { mouseMode = false }, { mouseMode = true })
                ControlButtons(viewModel)
                TextCard(viewModel, text) { text = it }
                DiscoveryCard(devices, scanning, manualAddress, { manualAddress = it }, viewModel) { pairingAddress = it }
                UpdateCard(updateManager) { updateMessage = it }
            }
        }
    }
}

@Composable
private fun StatusCard(
    connection: ConnectionState,
    viewModel: RemoteViewModel,
    onBluetooth: () -> Unit,
    activateTvMode: () -> Unit,
) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(connection.status, fontWeight = FontWeight.Bold, color = if (connection.connected) Color(0xFF62D39B) else Color(0xFFFFB000))
            Text(connection.tvName ?: "Nenhuma TV conectada")
            Text(connection.address ?: "Procure ou informe um endereço", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onBluetooth) { Text("Bluetooth") }
                TextButton(onClick = activateTvMode) { Text("Usar nesta TV") }
                if (connection.connected) TextButton(onClick = { viewModel.disconnect() }) { Text("Desconectar") }
            }
        }
    }
}

@Composable
private fun ModeRow(mouseMode: Boolean, dpad: () -> Unit, mouse: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = dpad, Modifier.weight(1f)) { Text("D-pad") }
        OutlinedButton(onClick = mouse, Modifier.weight(1f)) { Text("Touchpad") }
    }
}

@Composable
private fun DPad(viewModel: RemoteViewModel) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        CommandButton("▲", Modifier.size(64.dp)) { viewModel.send(RemoteCommand(RemoteCommandType.UP)) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CommandButton("◀", Modifier.size(64.dp)) { viewModel.send(RemoteCommand(RemoteCommandType.LEFT)) }
            CommandButton("OK", Modifier.size(64.dp)) { viewModel.send(RemoteCommand(RemoteCommandType.CENTER)) }
            CommandButton("▶", Modifier.size(64.dp)) { viewModel.send(RemoteCommand(RemoteCommandType.RIGHT)) }
        }
        CommandButton("▼", Modifier.size(64.dp)) { viewModel.send(RemoteCommand(RemoteCommandType.DOWN)) }
    }
}

@Composable
private fun ControlButtons(viewModel: RemoteViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CommandButton("Voltar", Modifier.weight(1f).height(48.dp)) { viewModel.send(RemoteCommand(RemoteCommandType.BACK)) }
            CommandButton("Início", Modifier.weight(1f).height(48.dp)) { viewModel.send(RemoteCommand(RemoteCommandType.HOME)) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CommandButton("Menu", Modifier.weight(1f).height(48.dp)) { viewModel.send(RemoteCommand(RemoteCommandType.MENU)) }
            CommandButton("Vol-", Modifier.weight(1f).height(48.dp)) { viewModel.send(RemoteCommand(RemoteCommandType.VOLUME_DOWN)) }
            CommandButton("Vol+", Modifier.weight(1f).height(48.dp)) { viewModel.send(RemoteCommand(RemoteCommandType.VOLUME_UP)) }
            CommandButton("Mudo", Modifier.weight(1f).height(48.dp)) { viewModel.send(RemoteCommand(RemoteCommandType.MUTE)) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CommandButton("<<", Modifier.weight(1f).height(48.dp)) { viewModel.send(RemoteCommand(RemoteCommandType.REWIND)) }
            CommandButton("Play", Modifier.weight(1f).height(48.dp)) { viewModel.send(RemoteCommand(RemoteCommandType.PLAY_PAUSE)) }
            CommandButton(">>", Modifier.weight(1f).height(48.dp)) { viewModel.send(RemoteCommand(RemoteCommandType.FAST_FORWARD)) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CommandButton("Anterior", Modifier.weight(1f).height(48.dp)) { viewModel.send(RemoteCommand(RemoteCommandType.PREVIOUS)) }
            CommandButton("Próximo", Modifier.weight(1f).height(48.dp)) { viewModel.send(RemoteCommand(RemoteCommandType.NEXT)) }
        }
    }
}

@Composable
private fun TextCard(viewModel: RemoteViewModel, text: String, onTextChange: (String) -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = text, onValueChange = onTextChange, label = { Text("Digitar na TV") }, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { viewModel.send(RemoteCommand(RemoteCommandType.KEY_BACKSPACE)) }) { Text("⌫") }
                OutlinedButton(onClick = { viewModel.send(RemoteCommand(RemoteCommandType.KEY_ENTER)) }) { Text("Enter") }
                Button(onClick = {
                    viewModel.send(RemoteCommand(RemoteCommandType.TEXT, text = text))
                    onTextChange("")
                }, modifier = Modifier.weight(1f)) { Text("Enviar") }
            }
        }
    }
}

@Composable
private fun DiscoveryCard(
    devices: List<RemoteTv>,
    scanning: Boolean,
    manualAddress: String,
    onAddressChange: (String) -> Unit,
    viewModel: RemoteViewModel,
    onPair: (String) -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val bonded = remember(context) { BluetoothRemoteTransport.bondedDevices(context) }
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("TVs encontradas", fontWeight = FontWeight.Bold)
                TextButton(onClick = { viewModel.startDiscovery(); viewModel.scanNetwork() }) {
                    Text(if (scanning) "Procurando..." else "Procurar aparelhos")
                }
            }
            devices.forEach { tv ->
                OutlinedButton(onClick = { onPair(tv.address) }, Modifier.fillMaxWidth()) {
                    Text("${tv.name}  •  ${tv.address}")
                }
            }
            if (!scanning && devices.isEmpty()) {
                Text(
                    "Nenhum aparelho encontrado. Toque em procurar novamente ou informe o endereço manual.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp,
                )
            }
            if (bonded.isNotEmpty()) {
                Text("Bluetooth emparelhado", fontWeight = FontWeight.Bold)
                bonded.forEach { (name, address) ->
                    OutlinedButton(onClick = { viewModel.connectBluetooth(address, name) }, Modifier.fillMaxWidth()) {
                        Text(name)
                    }
                }
            }
            OutlinedTextField(
                value = manualAddress,
                onValueChange = onAddressChange,
                label = { Text("Endereço IP manual") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Button(onClick = {
                if (manualAddress.isNotBlank()) {
                    viewModel.addManual(manualAddress)
                    onPair(manualAddress.trim())
                }
            }, modifier = Modifier.fillMaxWidth()) { Text("Conectar") }
        }
    }
}

@Composable
private fun UpdateCard(updateManager: UpdateManager, onMessage: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Column {
                Text("Versão ${BuildConfig.VERSION_NAME}", fontWeight = FontWeight.Bold)
                Text("GitHub Releases", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
            }
            Button(enabled = !checking, onClick = {
                checking = true
                scope.launch {
                    try {
                        val update = updateManager.check(BuildConfig.GITHUB_REPOSITORY, BuildConfig.VERSION_NAME)
                        if (update == null) onMessage("Você já está na versão mais recente.")
                        else {
                            if (updateManager.canInstallPackages()) {
                                updateManager.downloadAndInstall(update)
                                onMessage("Baixando e instalando a versão ${update.versionName}.")
                            } else {
                                updateManager.requestInstallPermission(update)
                                onMessage("Autorize uma vez. Depois a atualização será baixada e instalada automaticamente.")
                            }
                        }
                    } catch (error: Exception) {
                        onMessage(error.message ?: "Não foi possível verificar atualizações.")
                    } finally {
                        checking = false
                    }
                }
            }) { Text(if (checking) "..." else "Atualizar") }
        }
    }
}

@Composable
private fun Touchpad(viewModel: RemoteViewModel, modifier: Modifier) {
    Card(modifier = modifier, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Canvas(
            Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures(onTap = { viewModel.send(RemoteCommand(RemoteCommandType.MOUSE_CLICK)) })
                }
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = { viewModel.send(RemoteCommand(RemoteCommandType.MOUSE_DOWN)) },
                        onDrag = { change, drag ->
                            viewModel.send(RemoteCommand(RemoteCommandType.MOUSE_MOVE, dx = drag.x.toInt(), dy = drag.y.toInt()))
                            change.consume()
                        },
                        onDragEnd = { viewModel.send(RemoteCommand(RemoteCommandType.MOUSE_UP)) },
                        onDragCancel = { viewModel.send(RemoteCommand(RemoteCommandType.MOUSE_UP)) },
                    )
                }
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, _, _ ->
                        if (pan.y.toInt() != 0) {
                            viewModel.send(RemoteCommand(RemoteCommandType.MOUSE_SCROLL, scroll = pan.y.toInt().coerceIn(-200, 200)))
                        }
                    }
                },
        ) {}
    }
}

@Composable
fun TvReceiverScreen(receiver: RemoteReceiver) {
    val state by receiver.state.collectAsState()
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF11162B), Color(0xFF090D1F))))
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Card(modifier = Modifier.fillMaxWidth(0.8f), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("Controle Remoto TV", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold)
                Text(if (state.running) "Receiver Wi-Fi ativo" else "Receiver desligado")
                if (!state.pin.isNullOrBlank()) {
                    Text("PIN de pareamento", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(state.pin.orEmpty(), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.primary)
                } else {
                    Text("Nenhum pareamento aguardando")
                }
                Text("Celulares pareados: ${state.devices.size}")
                state.devices.forEach { Text("• $it") }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { receiver.cancelPairing() }) { Text("Cancelar PIN") }
                    OutlinedButton(onClick = { receiver.revokeAll() }) { Text("Revogar celulares") }
                }
            }
        }
    }
}

@Composable
private fun CommandButton(text: String, modifier: Modifier, onClick: () -> Unit) {
    Button(onClick = onClick, modifier = modifier, shape = RoundedCornerShape(18.dp)) {
        Text(text, fontWeight = FontWeight.Bold)
    }
}
