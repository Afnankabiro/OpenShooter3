package io.github.openshooter3.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Gamepad
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.openshooter3.protocol.ControllerProfile
import io.github.openshooter3.protocol.GamepadButton
import io.github.openshooter3.protocol.MotorConfig
import io.github.openshooter3.usb.ConnectionState
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OpenShooter3App(vm: ControllerViewModel) {
    val usbState by vm.usbState.collectAsState()
    val draft by vm.draftProfile.collectAsState()
    val androidInput by vm.androidInput.collectAsState()
    var selectedTab by remember { mutableIntStateOf(0) }

    LaunchedEffect(usbState.profile) {
        vm.syncDraftFromController()
    }

    val tabs = listOf(
        "Home" to Icons.Default.Home,
        "Mapping" to Icons.Default.Gamepad,
        "Sticks" to Icons.Default.Tune,
        "Tester" to Icons.Default.Build,
        "Firmware" to Icons.Default.SystemUpdate
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("OpenShooter3", fontWeight = FontWeight.Bold)
                        Text(
                            usbState.statusLog,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    TextButton(onClick = { vm.usbManager.scanAndConnect() }) {
                        Text(
                            if (usbState.connectionState == ConnectionState.CONNECTED_CONFIG) "Reconnect" else "Scan USB"
                        )
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar {
                tabs.forEachIndexed { idx, (title, icon) ->
                    NavigationBarItem(
                        selected = selectedTab == idx,
                        onClick = { selectedTab = idx },
                        icon = { Icon(icon, contentDescription = title) },
                        label = { Text(title) }
                    )
                }
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp)
        ) {
            when (selectedTab) {
                0 -> DashboardScreen(vm, usbState.deviceName, usbState.firmwareVersion, usbState.connectionState, usbState.activeProfileIndex, draft)
                1 -> MappingScreen(vm, draft)
                2 -> SticksAndMotorsScreen(vm, draft)
                3 -> TesterScreen(usbState.inputState, androidInput)
                4 -> FirmwareScreen(vm)
            }
        }
    }
}

@Composable
private fun DashboardScreen(
    vm: ControllerViewModel,
    deviceName: String,
    fwVersion: String,
    connState: ConnectionState,
    activeProfile: Int,
    draft: ControllerProfile
) {
    val usbState by vm.usbState.collectAsState()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Spacer(Modifier.height(4.dp))
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val badgeColor = when (connState) {
                    ConnectionState.CONNECTED_CONFIG -> Color(0xFF4CAF50)
                    ConnectionState.CONNECTED_GAMEPAD_OTHER_MODE -> Color(0xFFFFB300)
                    ConnectionState.CONNECTED_UDISK_DFU -> Color(0xFFFFB300)
                    ConnectionState.PERMISSION_REQUIRED -> Color(0xFF40C4FF)
                    ConnectionState.DISCONNECTED -> Color(0xFFFF5252)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.size(10.dp).background(badgeColor, CircleShape))
                    Text(deviceName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                }
                Text("State: $connState • FW: $fwVersion", style = MaterialTheme.typography.bodySmall)
                if (connState == ConnectionState.CONNECTED_GAMEPAD_OTHER_MODE) {
                    Text(
                        "Controller is in standard HID/Gamepad mode rather than Software Mode (0x0284:0x028C). Tap 'Probe HID' below to inspect its USB descriptors and test whether it responds to config commands.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFFFD54F)
                    )
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            val clipboard = LocalClipboardManager.current
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("USB & Input Diagnostics", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = { vm.usbManager.probeDiagnostics() }) { Text("Probe HID") }
                        TextButton(onClick = { vm.usbManager.scanAndConnect() }) { Text("Refresh") }
                    }
                }
                if (usbState.detectedUsbDevices.isEmpty()) {
                    Text("No USB-OTG devices visible to Android.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    usbState.detectedUsbDevices.forEach { dev ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("${dev.productName} (${dev.vidPidHex})", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                                Text("${dev.interfaceSummary} • Perm=${dev.hasPermission}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            OutlinedButton(onClick = { vm.usbManager.connectByDeviceId(dev.deviceId) }) {
                                Text("Connect")
                            }
                        }
                    }
                }
                if (usbState.detectedInputDevices.isNotEmpty()) {
                    Text("Android Input Gamepads:", style = MaterialTheme.typography.labelMedium)
                    usbState.detectedInputDevices.forEach { inp ->
                        Text(
                            "• ${inp.name} (0x%04X:0x%04X)".format(inp.vendorId, inp.productId),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (usbState.diagnosticsLog.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Probe Output:", style = MaterialTheme.typography.labelMedium)
                        TextButton(onClick = { clipboard.setText(AnnotatedString(usbState.diagnosticsLog)) }) {
                            Text("Copy Log")
                        }
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF0A0D12), RoundedCornerShape(8.dp))
                            .padding(10.dp)
                    ) {
                        Text(
                            usbState.diagnosticsLog,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = Color(0xFFB8E986)
                        )
                    }
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("On-Board Profiles", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    (1..4).forEach { idx ->
                        FilterChip(
                            selected = activeProfile == idx,
                            onClick = { vm.switchProfile(idx) },
                            label = { Text("P$idx") },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                OutlinedTextField(
                    value = draft.profileName,
                    onValueChange = { vm.updateProfileName(it) },
                    label = { Text("Profile Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = { vm.saveDraftToController() },
                    enabled = connState == ConnectionState.CONNECTED_CONFIG,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Save Profile $activeProfile to Controller")
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Calibration", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { vm.usbManager.setCalibration(1) }, modifier = Modifier.weight(1f)) {
                        Text("Start")
                    }
                    OutlinedButton(onClick = { vm.usbManager.setCalibration(0) }, modifier = Modifier.weight(1f)) {
                        Text("Finish / Stop")
                    }
                }
                usbState.calibrationStatus?.let { cal ->
                    Text(
                        "Mode ${cal.mode}: LT=${cal.ltDone} RT=${cal.rtDone} LS=${cal.lsDone} RS=${cal.rsDone} Gyro=${cal.sensorDone}",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                "Unofficial open-source companion app for Shooter III (WGP13S). Not affiliated with Fantech.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(14.dp)
            )
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun MappingScreen(vm: ControllerViewModel, draft: ControllerProfile) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Button & Paddle Mapping", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { vm.resetMappingsToDefault() }) { Text("Reset") }
                Button(onClick = { vm.saveDraftToController() }) { Text("Apply") }
            }
        }

        ControllerProfile.MAPPABLE_SLOTS.forEach { slot ->
            var expanded by remember { mutableStateOf(false) }
            val currentTarget = draft.keyMappings[slot] ?: slot
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(slot.label, fontWeight = FontWeight.Medium)
                    Box {
                        OutlinedButton(onClick = { expanded = true }) {
                            Text(currentTarget.label)
                        }
                        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                            ControllerProfile.TARGET_OPTIONS.forEach { option ->
                                DropdownMenuItem(
                                    text = { Text(option.label) },
                                    onClick = {
                                        vm.remapButton(slot, option)
                                        expanded = false
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun SticksAndMotorsScreen(vm: ControllerViewModel, draft: ControllerProfile) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Spacer(Modifier.height(4.dp))
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Left Stick", style = MaterialTheme.typography.titleMedium)
                Text("Center Deadzone: ${draft.leftStick.centerDeadzone}%")
                Slider(
                    value = draft.leftStick.centerDeadzone.toFloat(),
                    onValueChange = { v -> vm.updateLeftStick { copy(centerDeadzone = v.roundToInt().coerceAtMost(edgeDeadzone)) } },
                    valueRange = 0f..50f
                )
                Text("Outer Deadzone: ${draft.leftStick.edgeDeadzone}%")
                Slider(
                    value = draft.leftStick.edgeDeadzone.toFloat(),
                    onValueChange = { v -> vm.updateLeftStick { copy(edgeDeadzone = v.roundToInt().coerceAtLeast(centerDeadzone)) } },
                    valueRange = 50f..100f
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Raw Deadzone")
                    Switch(checked = draft.leftStick.rawDeadzone, onCheckedChange = { v -> vm.updateLeftStick { copy(rawDeadzone = v) } })
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Right Stick", style = MaterialTheme.typography.titleMedium)
                Text("Center Deadzone: ${draft.rightStick.centerDeadzone}%")
                Slider(
                    value = draft.rightStick.centerDeadzone.toFloat(),
                    onValueChange = { v -> vm.updateRightStick { copy(centerDeadzone = v.roundToInt().coerceAtMost(edgeDeadzone)) } },
                    valueRange = 0f..50f
                )
                Text("Outer Deadzone: ${draft.rightStick.edgeDeadzone}%")
                Slider(
                    value = draft.rightStick.edgeDeadzone.toFloat(),
                    onValueChange = { v -> vm.updateRightStick { copy(edgeDeadzone = v.roundToInt().coerceAtLeast(centerDeadzone)) } },
                    valueRange = 50f..100f
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Raw Deadzone")
                    Switch(checked = draft.rightStick.rawDeadzone, onCheckedChange = { v -> vm.updateRightStick { copy(rawDeadzone = v) } })
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Triggers (LT / RT)", style = MaterialTheme.typography.titleMedium)
                Text("LT Range: ${draft.triggers.leftCenterDeadzone}% – ${draft.triggers.leftEdgeDeadzone}%")
                Slider(
                    value = draft.triggers.leftCenterDeadzone.toFloat(),
                    onValueChange = { v -> vm.updateTriggers { copy(leftCenterDeadzone = v.roundToInt().coerceAtMost(leftEdgeDeadzone - 1)) } },
                    valueRange = 0f..50f
                )
                Slider(
                    value = draft.triggers.leftEdgeDeadzone.toFloat(),
                    onValueChange = { v -> vm.updateTriggers { copy(leftEdgeDeadzone = v.roundToInt().coerceAtLeast(leftCenterDeadzone + 1)) } },
                    valueRange = 50f..100f
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("LT Quick Trigger (Hair Trigger)")
                    Switch(checked = draft.triggers.leftQuickTrigger, onCheckedChange = { v -> vm.updateTriggers { copy(leftQuickTrigger = v) } })
                }

                Text("RT Range: ${draft.triggers.rightCenterDeadzone}% – ${draft.triggers.rightEdgeDeadzone}%")
                Slider(
                    value = draft.triggers.rightCenterDeadzone.toFloat(),
                    onValueChange = { v -> vm.updateTriggers { copy(rightCenterDeadzone = v.roundToInt().coerceAtMost(rightEdgeDeadzone - 1)) } },
                    valueRange = 0f..50f
                )
                Slider(
                    value = draft.triggers.rightEdgeDeadzone.toFloat(),
                    onValueChange = { v -> vm.updateTriggers { copy(rightEdgeDeadzone = v.roundToInt().coerceAtLeast(rightCenterDeadzone + 1)) } },
                    valueRange = 50f..100f
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("RT Quick Trigger (Hair Trigger)")
                    Switch(checked = draft.triggers.rightQuickTrigger, onCheckedChange = { v -> vm.updateTriggers { copy(rightQuickTrigger = v) } })
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Layout & D-Pad", style = MaterialTheme.typography.titleMedium)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Swap D-Pad & Left Stick")
                    Switch(checked = draft.swapDpadAndLeftStick, onCheckedChange = { v -> vm.updateProfileFlags { copy(swapDpadAndLeftStick = v) } })
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("D-Pad Diagonal Lock (4-Way)")
                    Switch(checked = draft.dpadDiagonalLock, onCheckedChange = { v -> vm.updateProfileFlags { copy(dpadDiagonalLock = v) } })
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Swap A/B & X/Y (Switch Layout)")
                    Switch(checked = draft.abxySwitch, onCheckedChange = { v -> vm.updateProfileFlags { copy(abxySwitch = v) } })
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Vibration Motors", style = MaterialTheme.typography.titleMedium)
                Text("Left Motor: ${draft.motor.leftVibration}%")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    MotorConfig.LEVELS.forEach { lvl ->
                        FilterChip(
                            selected = draft.motor.leftVibration == lvl,
                            onClick = { vm.updateMotor { copy(leftVibration = lvl) } },
                            label = { Text("$lvl%") },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                Text("Right Motor: ${draft.motor.rightVibration}%")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    MotorConfig.LEVELS.forEach { lvl ->
                        FilterChip(
                            selected = draft.motor.rightVibration == lvl,
                            onClick = { vm.updateMotor { copy(rightVibration = lvl) } },
                            label = { Text("$lvl%") },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { vm.testRumble() }, modifier = Modifier.weight(1f)) { Text("Test Rumble") }
                    OutlinedButton(onClick = { vm.stopRumble() }, modifier = Modifier.weight(1f)) { Text("Stop") }
                }
            }
        }

        Button(onClick = { vm.saveDraftToController() }, modifier = Modifier.fillMaxWidth()) {
            Text("Save Sticks, Triggers & Motors to Controller")
        }
        Spacer(Modifier.height(12.dp))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TesterScreen(
    hidState: io.github.openshooter3.protocol.GamepadInputState,
    androidState: io.github.openshooter3.protocol.GamepadInputState
) {
    val activeButtons = hidState.buttons + androidState.buttons
    val lx = if (hidState.leftStickX != 0f) hidState.leftStickX else androidState.leftStickX
    val ly = if (hidState.leftStickY != 0f) hidState.leftStickY else androidState.leftStickY
    val rx = if (hidState.rightStickX != 0f) hidState.rightStickX else androidState.rightStickX
    val ry = if (hidState.rightStickY != 0f) hidState.rightStickY else androidState.rightStickY
    val lt = maxOf(hidState.leftTrigger, androidState.leftTrigger)
    val rt = maxOf(hidState.rightTrigger, androidState.rightTrigger)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Spacer(Modifier.height(4.dp))
        Text("Live Controller Tester", style = MaterialTheme.typography.titleMedium)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            StickVisualizer("Left Stick", lx, ly)
            StickVisualizer("Right Stick", rx, ry)
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Triggers (LT: $lt / 255, RT: $rt / 255)")
                LinearProgressIndicator(progress = { lt / 255f }, modifier = Modifier.fillMaxWidth())
                LinearProgressIndicator(progress = { rt / 255f }, modifier = Modifier.fillMaxWidth())
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Active Buttons", style = MaterialTheme.typography.titleSmall)
                if (activeButtons.isEmpty()) {
                    Text("Press any button on the controller...", color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        activeButtons.sorted().forEach { btn ->
                            Box(
                                modifier = Modifier
                                    .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp))
                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Text(btn, color = Color.White, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun StickVisualizer(label: String, x: Float, y: Float) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        Canvas(
            modifier = Modifier
                .size(130.dp)
                .border(1.dp, MaterialTheme.colorScheme.surfaceVariant, CircleShape)
        ) {
            val r = size.minDimension / 2f
            val center = Offset(r, r)
            drawCircle(color = Color(0xFF2B3240), radius = r, style = Stroke(width = 3f))
            drawLine(Color(0xFF2B3240), Offset(0f, r), Offset(size.width, r), strokeWidth = 2f)
            drawLine(Color(0xFF2B3240), Offset(r, 0f), Offset(r, size.height), strokeWidth = 2f)
            val dot = Offset(
                (center.x + x.coerceIn(-1f, 1f) * (r - 12f)),
                (center.y + y.coerceIn(-1f, 1f) * (r - 12f))
            )
            drawCircle(color = Color(0xFFFF5252), radius = 10f, center = dot)
        }
        Text("X: ${"%.2f".format(x)}  Y: ${"%.2f".format(y)}", style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun FirmwareScreen(vm: ControllerViewModel) {
    val context = LocalContext.current
    val usbState by vm.usbState.collectAsState()
    val ufwStatus by vm.ufwStatus.collectAsState()
    val selectedUfw by vm.selectedUfw.collectAsState()
    var showConfirm by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            if (bytes != null) {
                vm.loadUfwBytes(bytes, uri.lastPathSegment ?: "firmware.ufw")
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Spacer(Modifier.height(4.dp))
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("In-App Firmware Update (JieLi DFU)", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Select an official No_Key .ufw firmware file from your device storage. Do not unplug the controller while flashing.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedButton(
                    onClick = { picker.launch(arrayOf("*/*")) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Select .ufw Firmware File")
                }
                Text(ufwStatus, style = MaterialTheme.typography.bodySmall)

                usbState.dfuProgress?.let { pct ->
                    LinearProgressIndicator(progress = { pct / 100f }, modifier = Modifier.fillMaxWidth())
                    Text("Progress: $pct%")
                }

                Button(
                    onClick = { showConfirm = true },
                    enabled = selectedUfw != null && usbState.connectionState == ConnectionState.CONNECTED_CONFIG,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Flash Firmware Over USB HID")
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("UDisk Recovery Mode", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Switches the controller into JieLi UDisk Mass Storage mode (0xF2) for recovery.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedButton(
                    onClick = { vm.usbManager.enterUDiskRecoveryMode() },
                    enabled = usbState.connectionState == ConnectionState.CONNECTED_CONFIG,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Enter UDisk DFU Mode")
                }
            }
        }
    }

    if (showConfirm) {
        AlertDialog(
            onDismissRequest = { showConfirm = false },
            title = { Text("Confirm Firmware Flash") },
            text = {
                Text("Flashing ${selectedUfw?.pid ?: "firmware"} (${selectedUfw?.fileSize ?: 0} bytes). Keep USB-OTG connected until finished.")
            },
            confirmButton = {
                Button(onClick = {
                    showConfirm = false
                    vm.startFirmwareFlash()
                }) { Text("Flash Now") }
            },
            dismissButton = {
                TextButton(onClick = { showConfirm = false }) { Text("Cancel") }
            }
        )
    }
}
