package io.github.openshooter3.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Gamepad
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.ScreenRotation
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
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.openshooter3.protocol.ControllerProfile
import io.github.openshooter3.protocol.GamepadButton
import io.github.openshooter3.protocol.GamepadInputState
import io.github.openshooter3.protocol.MotionConfig
import io.github.openshooter3.protocol.MotorConfig
import io.github.openshooter3.usb.ConnectionState
import io.github.openshooter3.usb.ControllerSessionState
import kotlin.math.roundToInt

private data class NavTab(val label: String, val icon: ImageVector)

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
        NavTab("Home", Icons.Default.Home),
        NavTab("Mapping", Icons.Default.Gamepad),
        NavTab("Sticks", Icons.Default.Tune),
        NavTab("Motion", Icons.Default.ScreenRotation),
        NavTab("Tester", Icons.Default.Build),
        NavTab("Firmware", Icons.Default.SystemUpdate)
    )

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(FantechColors.BgCanvas)
            .systemBarsPadding()
    ) {
        val isWide = maxWidth >= 640.dp

        if (isWide) {
            Row(modifier = Modifier.fillMaxSize()) {
                SidebarNavigation(
                    tabs = tabs,
                    selectedTab = selectedTab,
                    onSelectTab = { selectedTab = it },
                    usbState = usbState,
                    onSelectProfile = { vm.switchProfile(it) },
                    onSaveProfile = { vm.saveDraftToController() },
                    onScanUsb = { vm.usbManager.scanAndConnect() }
                )
                Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    DesktopHeaderBar(usbState = usbState, onSave = { vm.saveDraftToController() })
                    Box(modifier = Modifier.weight(1f).padding(horizontal = 20.dp, vertical = 12.dp)) {
                        TabContent(selectedTab, vm, usbState, draft, androidInput)
                    }
                }
            }
        } else {
            Scaffold(
                containerColor = FantechColors.BgCanvas,
                topBar = {
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = FantechColors.BgPanel),
                        title = {
                            Column {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("SHOOTER III", fontWeight = FontWeight.ExtraBold, color = FantechColors.TextPrimary)
                                    ConnectionDot(usbState.connectionState)
                                }
                                Text(
                                    usbState.statusLog,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = FantechColors.TextMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        },
                        actions = {
                            if (usbState.connectionState == ConnectionState.CONNECTED_CONFIG) {
                                TextButton(onClick = { vm.saveDraftToController() }) {
                                    Text("Save", color = FantechColors.Red, fontWeight = FontWeight.Bold)
                                }
                            }
                            TextButton(onClick = { vm.usbManager.scanAndConnect() }) {
                                Text("Scan")
                            }
                        }
                    )
                },
                bottomBar = {
                    NavigationBar(containerColor = FantechColors.BgPanel) {
                        tabs.forEachIndexed { idx, tab ->
                            NavigationBarItem(
                                selected = selectedTab == idx,
                                onClick = { selectedTab = idx },
                                icon = { Icon(tab.icon, contentDescription = tab.label) },
                                label = { Text(tab.label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            )
                        }
                    }
                }
            ) { padding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .padding(horizontal = 14.dp)
                ) {
                    TabContent(selectedTab, vm, usbState, draft, androidInput)
                }
            }
        }
    }
}

@Composable
private fun SidebarNavigation(
    tabs: List<NavTab>,
    selectedTab: Int,
    onSelectTab: (Int) -> Unit,
    usbState: ControllerSessionState,
    onSelectProfile: (Int) -> Unit,
    onSaveProfile: () -> Unit,
    onScanUsb: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(216.dp)
            .fillMaxHeight()
            .background(FantechColors.BgPanel)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(vertical = 6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp, 24.dp)
                    .background(FantechColors.Red, RoundedCornerShape(3.dp))
            )
            Column {
                Text("OPENSHOOTER3", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.ExtraBold)
                Text("WGP13S Companion", style = MaterialTheme.typography.labelSmall, color = FantechColors.TextMuted)
            }
        }

        HorizontalDivider(color = FantechColors.Border)

        Text("PROFILES", style = MaterialTheme.typography.labelSmall, color = FantechColors.TextMuted)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            (1..4).forEach { idx ->
                val active = usbState.activeProfileIndex == idx
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .height(34.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (active) FantechColors.Red else FantechColors.BgCard)
                        .border(1.dp, if (active) FantechColors.Red else FantechColors.Border, RoundedCornerShape(6.dp))
                        .clickable { onSelectProfile(idx) }
                ) {
                    Text("P$idx", fontWeight = FontWeight.Bold, color = Color.White, style = MaterialTheme.typography.labelMedium)
                }
            }
        }

        Spacer(Modifier.height(4.dp))
        Text("CONFIGURATION", style = MaterialTheme.typography.labelSmall, color = FantechColors.TextMuted)

        tabs.forEachIndexed { idx, tab ->
            val selected = selectedTab == idx
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (selected) FantechColors.BgElevated else Color.Transparent)
                    .border(
                        width = if (selected) 1.dp else 0.dp,
                        color = if (selected) FantechColors.Red else Color.Transparent,
                        shape = RoundedCornerShape(8.dp)
                    )
                    .clickable { onSelectTab(idx) }
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .height(18.dp)
                        .background(if (selected) FantechColors.Red else Color.Transparent, RoundedCornerShape(2.dp))
                )
                Icon(
                    tab.icon,
                    contentDescription = tab.label,
                    tint = if (selected) FantechColors.Red else FantechColors.TextMuted,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    tab.label,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    color = if (selected) FantechColors.TextPrimary else FantechColors.TextMuted,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }

        Spacer(Modifier.weight(1f))

        Button(
            onClick = onSaveProfile,
            enabled = usbState.connectionState == ConnectionState.CONNECTED_CONFIG,
            colors = ButtonDefaults.buttonColors(containerColor = FantechColors.Red),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Save to Controller", fontWeight = FontWeight.Bold)
        }
        OutlinedButton(
            onClick = onScanUsb,
            border = BorderStroke(1.dp, FantechColors.Border),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Scan USB")
        }
    }
}

@Composable
private fun DesktopHeaderBar(usbState: ControllerSessionState, onSave: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(FantechColors.BgPanel)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ConnectionDot(usbState.connectionState)
            Column {
                Text(
                    "${usbState.deviceName}  •  FW ${usbState.firmwareVersion}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    usbState.statusLog,
                    style = MaterialTheme.typography.labelSmall,
                    color = FantechColors.TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (usbState.connectionState == ConnectionState.CONNECTED_CONFIG) {
            OutlinedButton(
                onClick = onSave,
                border = BorderStroke(1.dp, FantechColors.Red)
            ) {
                Text("Apply Profile ${usbState.activeProfileIndex}", color = FantechColors.Red, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun ConnectionDot(state: ConnectionState) {
    val color = when (state) {
        ConnectionState.CONNECTED_CONFIG -> FantechColors.Green
        ConnectionState.CONNECTED_GAMEPAD_OTHER_MODE, ConnectionState.CONNECTED_UDISK_DFU -> FantechColors.Amber
        ConnectionState.PERMISSION_REQUIRED -> Color(0xFF40C4FF)
        ConnectionState.DISCONNECTED -> FantechColors.Red
    }
    Box(Modifier.size(10.dp).background(color, CircleShape))
}

@Composable
private fun TabContent(
    selectedTab: Int,
    vm: ControllerViewModel,
    usbState: ControllerSessionState,
    draft: ControllerProfile,
    androidInput: GamepadInputState
) {
    when (selectedTab) {
        0 -> DashboardScreen(vm, usbState, draft)
        1 -> MappingScreen(vm, draft)
        2 -> SticksAndMotorsScreen(vm, draft)
        3 -> MotionScreen(vm, draft)
        4 -> TesterScreen(usbState.inputState, androidInput)
        5 -> FirmwareScreen(vm)
    }
}

@Composable
private fun PanelCard(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = FantechColors.BgCard),
        border = BorderStroke(1.dp, FantechColors.Border),
        shape = RoundedCornerShape(10.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        Box(Modifier.padding(16.dp)) {
            content()
        }
    }
}

@Composable
private fun DashboardScreen(
    vm: ControllerViewModel,
    usbState: ControllerSessionState,
    draft: ControllerProfile
) {
    val connState = usbState.connectionState
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Spacer(Modifier.height(4.dp))
        PanelCard {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ConnectionDot(connState)
                    Text(usbState.deviceName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
                Text("State: $connState  •  Firmware: ${usbState.firmwareVersion}", style = MaterialTheme.typography.bodySmall)
                if (connState == ConnectionState.CONNECTED_GAMEPAD_OTHER_MODE) {
                    Text(
                        "Controller is in non-config mode. Switch to PC XInput mode (0x045E:0x028E) for full configuration, or tap 'Probe HID' below.",
                        style = MaterialTheme.typography.bodySmall,
                        color = FantechColors.Amber
                    )
                }
            }
        }

        PanelCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("On-Board Profiles", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    (1..4).forEach { idx ->
                        FilterChip(
                            selected = usbState.activeProfileIndex == idx,
                            onClick = { vm.switchProfile(idx) },
                            label = { Text("Profile $idx") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = FantechColors.Red,
                                selectedLabelColor = Color.White
                            ),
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
                    colors = ButtonDefaults.buttonColors(containerColor = FantechColors.Red),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Save Profile ${usbState.activeProfileIndex} to Controller")
                }
            }
        }

        PanelCard {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Calibration", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { vm.usbManager.setCalibration(1) }, modifier = Modifier.weight(1f)) {
                        Text("Start Calibration")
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

        PanelCard {
            val clipboard = LocalClipboardManager.current
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("USB & Input Diagnostics", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = { vm.usbManager.probeDiagnostics() }) { Text("Probe HID") }
                        TextButton(onClick = { vm.usbManager.scanAndConnect() }) { Text("Refresh") }
                    }
                }
                if (usbState.detectedUsbDevices.isEmpty()) {
                    Text("No USB-OTG devices visible to Android.", style = MaterialTheme.typography.bodySmall, color = FantechColors.TextMuted)
                } else {
                    usbState.detectedUsbDevices.forEach { dev ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("${dev.productName} (${dev.vidPidHex})", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                                Text("${dev.interfaceSummary} • Perm=${dev.hasPermission}", style = MaterialTheme.typography.labelSmall, color = FantechColors.TextMuted)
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
                            color = FantechColors.TextMuted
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

        Text(
            "Unofficial independent open-source companion app for Shooter III (WGP13S). Not affiliated with Fantech.",
            style = MaterialTheme.typography.bodySmall,
            color = FantechColors.TextMuted,
            modifier = Modifier.padding(vertical = 4.dp)
        )
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun MappingScreen(vm: ControllerViewModel, draft: ControllerProfile) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Button & Paddle Mapping", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { vm.resetMappingsToDefault() }) { Text("Reset") }
                Button(
                    onClick = { vm.saveDraftToController() },
                    colors = ButtonDefaults.buttonColors(containerColor = FantechColors.Red)
                ) { Text("Apply") }
            }
        }

        PanelCard {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                GamepadDiagramCanvas(
                    highlightedButtons = draft.keyMappings
                        .filter { (slot, target) -> slot != target }
                        .keys
                        .map { it.label }
                        .toSet(),
                    inputState = null
                )
                Text(
                    "Remapped buttons & paddles highlighted in red",
                    style = MaterialTheme.typography.labelSmall,
                    color = FantechColors.TextMuted
                )
            }
        }

        ControllerProfile.MAPPABLE_SLOTS.forEach { slot ->
            var expanded by remember { mutableStateOf(false) }
            val currentTarget = draft.keyMappings[slot] ?: slot
            val isRemapped = currentTarget != slot
            Card(
                colors = CardDefaults.cardColors(containerColor = FantechColors.BgCard),
                border = BorderStroke(1.dp, if (isRemapped) FantechColors.Red else FantechColors.Border),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(slot.label, fontWeight = FontWeight.SemiBold)
                        if (isRemapped) {
                            Text("Mapped → ${currentTarget.label}", style = MaterialTheme.typography.labelSmall, color = FantechColors.Red)
                        }
                    }
                    Box {
                        OutlinedButton(
                            onClick = { expanded = true },
                            border = BorderStroke(1.dp, if (isRemapped) FantechColors.Red else FantechColors.Border)
                        ) {
                            Text(currentTarget.label, color = if (isRemapped) FantechColors.Red else FantechColors.TextPrimary)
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
        PanelCard {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Left Stick", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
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

        PanelCard {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Right Stick", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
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

        PanelCard {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Triggers (LT / RT)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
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

        PanelCard {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Layout & D-Pad", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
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

        PanelCard {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Vibration Motors", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text("Left Motor: ${draft.motor.leftVibration}%")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    MotorConfig.LEVELS.forEach { lvl ->
                        FilterChip(
                            selected = draft.motor.leftVibration == lvl,
                            onClick = { vm.updateMotor { copy(leftVibration = lvl) } },
                            label = { Text("$lvl%") },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = FantechColors.Red, selectedLabelColor = Color.White),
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
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = FantechColors.Red, selectedLabelColor = Color.White),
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

        Button(
            onClick = { vm.saveDraftToController() },
            colors = ButtonDefaults.buttonColors(containerColor = FantechColors.Red),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Save Sticks, Triggers & Motors")
        }
        Spacer(Modifier.height(12.dp))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MotionScreen(vm: ControllerViewModel, draft: ControllerProfile) {
    val m = draft.motion
    var btnExpanded by remember { mutableStateOf(false) }

    val behaviorLabels = listOf("Off", "Press to turn on", "Always On", "Press to turn off")
    val responseLabels = listOf(1 to "Aggressive", 2 to "Default", 3 to "Smooth", 4 to "Custom")

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Spacer(Modifier.height(4.dp))
        PanelCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Gyroscope Activation", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text("Activate Method", style = MaterialTheme.typography.labelMedium, color = FantechColors.TextMuted)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    behaviorLabels.forEachIndexed { idx, label ->
                        FilterChip(
                            selected = m.activateBehavior == idx,
                            onClick = { vm.updateMotion { copy(activateBehavior = idx) } },
                            label = { Text(label) },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = FantechColors.Red, selectedLabelColor = Color.White)
                        )
                    }
                }

                if (m.activateBehavior == 1 || m.activateBehavior == 3) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Activate Button", fontWeight = FontWeight.Medium)
                        Box {
                            OutlinedButton(onClick = { btnExpanded = true }) {
                                Text(m.activateButton.label)
                            }
                            DropdownMenu(expanded = btnExpanded, onDismissRequest = { btnExpanded = false }) {
                                ControllerProfile.TARGET_OPTIONS.forEach { option ->
                                    DropdownMenuItem(
                                        text = { Text(option.label) },
                                        onClick = {
                                            vm.updateMotion { copy(activateButton = option) }
                                            btnExpanded = false
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        PanelCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Gyroscope Target & Axes", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text("Output Stick (Map To)", style = MaterialTheme.typography.labelMedium, color = FantechColors.TextMuted)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    FilterChip(
                        selected = m.mapToRightStick,
                        onClick = { vm.updateMotion { copy(mapToRightStick = true) } },
                        label = { Text("Aim (Right Stick)") },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = FantechColors.Red, selectedLabelColor = Color.White),
                        modifier = Modifier.weight(1f)
                    )
                    FilterChip(
                        selected = !m.mapToRightStick,
                        onClick = { vm.updateMotion { copy(mapToRightStick = false) } },
                        label = { Text("Steer (Left Stick)") },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = FantechColors.Red, selectedLabelColor = Color.White),
                        modifier = Modifier.weight(1f)
                    )
                }

                Text("Active Stick Axis", style = MaterialTheme.typography.labelMedium, color = FantechColors.TextMuted)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    FilterChip(
                        selected = m.activeAxis == 0,
                        onClick = { vm.updateMotion { copy(activeAxis = 0) } },
                        label = { Text("X + Y (Both)") },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = FantechColors.Red, selectedLabelColor = Color.White),
                        modifier = Modifier.weight(1f)
                    )
                    FilterChip(
                        selected = m.activeAxis == 1,
                        onClick = { vm.updateMotion { copy(activeAxis = 1) } },
                        label = { Text("Horizontal Only") },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = FantechColors.Red, selectedLabelColor = Color.White),
                        modifier = Modifier.weight(1f)
                    )
                }

                Text("Gyro Motion Axis", style = MaterialTheme.typography.labelMedium, color = FantechColors.TextMuted)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf(0 to "Yaw + Roll", 1 to "Yaw", 2 to "Roll").forEach { (axisId, axisLabel) ->
                        FilterChip(
                            selected = m.motionAxis == axisId,
                            onClick = { vm.updateMotion { copy(motionAxis = axisId) } },
                            label = { Text(axisLabel) },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = FantechColors.Red, selectedLabelColor = Color.White),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Invert X Axis")
                    Switch(checked = m.invertX, onCheckedChange = { v -> vm.updateMotion { copy(invertX = v) } })
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Invert Y Axis")
                    Switch(checked = m.invertY, onCheckedChange = { v -> vm.updateMotion { copy(invertY = v) } })
                }
            }
        }

        PanelCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Response Curve & Anti-Deadzone", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    responseLabels.forEach { (lvl, label) ->
                        FilterChip(
                            selected = m.responseLevel == lvl,
                            onClick = { vm.updateMotion { copy(responseLevel = lvl) } },
                            label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = FantechColors.Red, selectedLabelColor = Color.White),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                MotionCurvePreview(m)

                Text("Anti-Deadzone: ${m.antiDeadzone}%")
                Slider(
                    value = m.antiDeadzone.toFloat(),
                    onValueChange = { v -> vm.updateMotion { copy(antiDeadzone = v.roundToInt()) } },
                    valueRange = 0f..100f
                )

                if (m.responseLevel == 4) {
                    Text("Custom Curve Point 1 (In: ${m.originalData1}, Out: ${m.targetData1})", style = MaterialTheme.typography.labelSmall)
                    Slider(
                        value = m.originalData1.toFloat(),
                        onValueChange = { v -> vm.updateMotion { copy(originalData1 = v.roundToInt()) } },
                        valueRange = 0f..255f
                    )
                    Slider(
                        value = m.targetData1.toFloat(),
                        onValueChange = { v -> vm.updateMotion { copy(targetData1 = v.roundToInt()) } },
                        valueRange = 0f..127f
                    )
                }
            }
        }

        Button(
            onClick = { vm.saveDraftToController() },
            colors = ButtonDefaults.buttonColors(containerColor = FantechColors.Red),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Save Gyroscope Settings to Controller")
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun MotionCurvePreview(m: MotionConfig) {
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(130.dp)
            .background(FantechColors.BgCanvas, RoundedCornerShape(8.dp))
            .border(1.dp, FantechColors.Border, RoundedCornerShape(8.dp))
            .padding(12.dp)
    ) {
        val w = size.width
        val h = size.height
        for (i in 1..3) {
            val y = h * i / 4f
            val x = w * i / 4f
            drawLine(Color(0xFF2C2E35), Offset(0f, y), Offset(w, y), strokeWidth = 1.5f)
            drawLine(Color(0xFF2C2E35), Offset(x, 0f), Offset(x, h), strokeWidth = 1.5f)
        }
        val (p1x, p1y, p2x, p2y) = when (m.responseLevel) {
            1 -> listOf(0.20f, 0.45f, 0.60f, 0.90f) // Aggressive
            2 -> listOf(0.35f, 0.35f, 0.70f, 0.70f) // Default linear
            3 -> listOf(0.45f, 0.20f, 0.80f, 0.65f) // Smooth
            else -> listOf(
                (m.originalData1 / 255f).coerceIn(0f, 1f),
                (m.targetData1 / 127f).coerceIn(0f, 1f),
                (m.originalData2 / 255f).coerceIn(0f, 1f),
                (m.targetData2 / 127f).coerceIn(0f, 1f)
            )
        }
        val antiY = (m.antiDeadzone / 100f) * 0.3f
        val path = Path().apply {
            moveTo(0f, h * (1f - antiY))
            lineTo(w * p1x, h * (1f - p1y))
            lineTo(w * p2x, h * (1f - p2y))
            lineTo(w, 0f)
        }
        drawPath(path = path, color = FantechColors.Red, style = Stroke(width = 4f))
        drawCircle(Color.White, radius = 6f, center = Offset(w * p1x, h * (1f - p1y)))
        drawCircle(Color.White, radius = 6f, center = Offset(w * p2x, h * (1f - p2y)))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TesterScreen(
    hidState: GamepadInputState,
    androidState: GamepadInputState
) {
    val activeButtons = hidState.buttons + androidState.buttons
    val lx = if (hidState.leftStickX != 0f) hidState.leftStickX else androidState.leftStickX
    val ly = if (hidState.leftStickY != 0f) hidState.leftStickY else androidState.leftStickY
    val rx = if (hidState.rightStickX != 0f) hidState.rightStickX else androidState.rightStickX
    val ry = if (hidState.rightStickY != 0f) hidState.rightStickY else androidState.rightStickY
    val lt = maxOf(hidState.leftTrigger, androidState.leftTrigger)
    val rt = maxOf(hidState.rightTrigger, androidState.rightTrigger)

    val merged = GamepadInputState(lx, ly, rx, ry, lt, rt, hidState.dpadHat, activeButtons)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Spacer(Modifier.height(4.dp))
        Text("Live Controller Tester", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)

        PanelCard {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                GamepadDiagramCanvas(highlightedButtons = activeButtons, inputState = merged)
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            StickVisualizer("Left Stick", lx, ly)
            StickVisualizer("Right Stick", rx, ry)
        }

        PanelCard {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Triggers (LT: $lt / 255, RT: $rt / 255)")
                LinearProgressIndicator(progress = { lt / 255f }, color = FantechColors.Red, modifier = Modifier.fillMaxWidth())
                LinearProgressIndicator(progress = { rt / 255f }, color = FantechColors.Red, modifier = Modifier.fillMaxWidth())
            }
        }

        PanelCard {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Active Buttons", style = MaterialTheme.typography.titleSmall)
                if (activeButtons.isEmpty()) {
                    Text("Press any button on the controller...", color = FantechColors.TextMuted)
                } else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        activeButtons.sorted().forEach { btn ->
                            Box(
                                modifier = Modifier
                                    .background(FantechColors.Red, RoundedCornerShape(8.dp))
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
private fun GamepadDiagramCanvas(
    highlightedButtons: Set<String>,
    inputState: GamepadInputState?
) {
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(170.dp)
    ) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val bodyW = minOf(size.width * 0.78f, 340f)
        val bodyH = 120f

        // Clean-room controller silhouette
        drawRoundRect(
            color = Color(0xFF2D2F36),
            topLeft = Offset(cx - bodyW / 2f, cy - bodyH / 2f),
            size = Size(bodyW, bodyH),
            cornerRadius = CornerRadius(44f, 44f)
        )
        drawRoundRect(
            color = FantechColors.Border,
            topLeft = Offset(cx - bodyW / 2f, cy - bodyH / 2f),
            size = Size(bodyW, bodyH),
            cornerRadius = CornerRadius(44f, 44f),
            style = Stroke(width = 3f)
        )

        fun btnColor(name: String, base: Color = Color(0xFF474A54)): Color =
            if (name in highlightedButtons) FantechColors.Red else base

        // Bumpers LB / RB
        drawRoundRect(btnColor("LB"), Offset(cx - bodyW * 0.36f, cy - bodyH * 0.56f), Size(48f, 12f), CornerRadius(6f, 6f))
        drawRoundRect(btnColor("RB"), Offset(cx + bodyW * 0.36f - 48f, cy - bodyH * 0.56f), Size(48f, 12f), CornerRadius(6f, 6f))

        // Left Stick (with live deflection if testing)
        val lsCenter = Offset(cx - bodyW * 0.25f, cy - 10f)
        drawCircle(Color(0xFF1A1C21), 22f, lsCenter)
        val lsKnob = if (inputState != null) {
            Offset(lsCenter.x + inputState.leftStickX * 14f, lsCenter.y + inputState.leftStickY * 14f)
        } else lsCenter
        drawCircle(btnColor("LSB (L3)", Color(0xFF6B7080)), 14f, lsKnob)

        // D-Pad
        val dpadCenter = Offset(cx - bodyW * 0.12f, cy + 24f)
        drawRect(btnColor("D-Pad Up", btnColor("Up")), Offset(dpadCenter.x - 6f, dpadCenter.y - 18f), Size(12f, 12f))
        drawRect(btnColor("D-Pad Down", btnColor("Down")), Offset(dpadCenter.x - 6f, dpadCenter.y + 6f), Size(12f, 12f))
        drawRect(btnColor("D-Pad Left", btnColor("Left")), Offset(dpadCenter.x - 18f, dpadCenter.y - 6f), Size(12f, 12f))
        drawRect(btnColor("D-Pad Right", btnColor("Right")), Offset(dpadCenter.x + 6f, dpadCenter.y - 6f), Size(12f, 12f))

        // Right Stick
        val rsCenter = Offset(cx + bodyW * 0.12f, cy + 24f)
        drawCircle(Color(0xFF1A1C21), 22f, rsCenter)
        val rsKnob = if (inputState != null) {
            Offset(rsCenter.x + inputState.rightStickX * 14f, rsCenter.y + inputState.rightStickY * 14f)
        } else rsCenter
        drawCircle(btnColor("RSB (R3)", Color(0xFF6B7080)), 14f, rsKnob)

        // Face buttons A / B / X / Y
        val faceCenter = Offset(cx + bodyW * 0.26f, cy - 10f)
        drawCircle(btnColor("Y"), 10f, Offset(faceCenter.x, faceCenter.y - 18f))
        drawCircle(btnColor("A"), 10f, Offset(faceCenter.x, faceCenter.y + 18f))
        drawCircle(btnColor("X"), 10f, Offset(faceCenter.x - 18f, faceCenter.y))
        drawCircle(btnColor("B"), 10f, Offset(faceCenter.x + 18f, faceCenter.y))

        // Back paddles L4 / R4 indicators
        drawRoundRect(btnColor("L4 Paddle", btnColor("L4")), Offset(cx - bodyW * 0.30f, cy + bodyH * 0.42f), Size(32f, 10f), CornerRadius(5f, 5f))
        drawRoundRect(btnColor("R4 Paddle", btnColor("R4")), Offset(cx + bodyW * 0.30f - 32f, cy + bodyH * 0.42f), Size(32f, 10f), CornerRadius(5f, 5f))
    }
}

@Composable
private fun StickVisualizer(label: String, x: Float, y: Float) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        Canvas(
            modifier = Modifier
                .size(130.dp)
                .border(1.dp, FantechColors.Border, CircleShape)
        ) {
            val r = size.minDimension / 2f
            val center = Offset(r, r)
            drawCircle(color = FantechColors.Border, radius = r, style = Stroke(width = 3f))
            drawLine(FantechColors.Border, Offset(0f, r), Offset(size.width, r), strokeWidth = 2f)
            drawLine(FantechColors.Border, Offset(r, 0f), Offset(r, size.height), strokeWidth = 2f)
            val dot = Offset(
                (center.x + x.coerceIn(-1f, 1f) * (r - 12f)),
                (center.y + y.coerceIn(-1f, 1f) * (r - 12f))
            )
            drawCircle(color = FantechColors.Red, radius = 10f, center = dot)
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
        PanelCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("In-App Firmware Update (JieLi DFU)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    "Select an official No_Key .ufw firmware file from your device storage. Do not unplug the controller while flashing.",
                    style = MaterialTheme.typography.bodySmall,
                    color = FantechColors.TextMuted
                )
                OutlinedButton(
                    onClick = { picker.launch(arrayOf("*/*")) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Select .ufw Firmware File")
                }
                Text(ufwStatus, style = MaterialTheme.typography.bodySmall)

                usbState.dfuProgress?.let { pct ->
                    LinearProgressIndicator(progress = { pct / 100f }, color = FantechColors.Red, modifier = Modifier.fillMaxWidth())
                    Text("Progress: $pct%")
                }

                Button(
                    onClick = { showConfirm = true },
                    enabled = selectedUfw != null && usbState.connectionState == ConnectionState.CONNECTED_CONFIG,
                    colors = ButtonDefaults.buttonColors(containerColor = FantechColors.Red),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Flash Firmware Over USB HID")
                }
            }
        }

        PanelCard {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("UDisk Recovery Mode", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    "Switches the controller into JieLi UDisk Mass Storage mode (0xF2) for recovery.",
                    style = MaterialTheme.typography.bodySmall,
                    color = FantechColors.TextMuted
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
                Button(
                    onClick = {
                        showConfirm = false
                        vm.startFirmwareFlash()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = FantechColors.Red)
                ) { Text("Flash Now") }
            },
            dismissButton = {
                TextButton(onClick = { showConfirm = false }) { Text("Cancel") }
            }
        )
    }
}
