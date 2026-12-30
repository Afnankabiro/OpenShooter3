package io.github.openshooter3.ui

import android.content.Context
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
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Settings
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
import androidx.compose.material3.Surface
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
import androidx.compose.ui.window.DialogProperties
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
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("openshooter3_prefs", Context.MODE_PRIVATE) }
    var showFirstLaunchNotice by remember { mutableStateOf(!prefs.getBoolean("disclaimer_accepted_v1", false)) }

    val usbState by vm.usbState.collectAsState()
    val draft by vm.draftProfile.collectAsState()
    val androidInput by vm.androidInput.collectAsState()
    val androidDebug by vm.androidEventDebug.collectAsState()
    var selectedTab by remember { mutableIntStateOf(0) }

    if (showFirstLaunchNotice) {
        FirstLaunchDisclaimerDialog(
            onAcknowledge = {
                prefs.edit().putBoolean("disclaimer_accepted_v1", true).apply()
                showFirstLaunchNotice = false
            }
        )
    }

    LaunchedEffect(usbState.profile) {
        vm.syncDraftFromController()
    }

    LaunchedEffect(selectedTab) {
        vm.isTesterTabActive = (selectedTab == 4)
        vm.usbManager.setTestMode(selectedTab == 3 || selectedTab == 4)
    }

    val tabs = listOf(
        NavTab("Home", Icons.Default.Home),
        NavTab("Mapping", Icons.Default.Gamepad),
        NavTab("Sticks", Icons.Default.Tune),
        NavTab("Motion", Icons.Default.ScreenRotation),
        NavTab("Tester", Icons.Default.Build),
        NavTab("Firmware", Icons.Default.SystemUpdate),
        NavTab("Settings", Icons.Default.Settings),
        NavTab("About", Icons.Default.Info)
    )

    Surface(
        color = FantechColors.BgCanvas,
        contentColor = FantechColors.TextPrimary,
        modifier = Modifier.fillMaxSize()
    ) {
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
                        TabContent(
                            selectedTab = selectedTab,
                            vm = vm,
                            usbState = usbState,
                            draft = draft,
                            androidInput = androidInput,
                            androidDebug = androidDebug,
                            onOpenAbout = { selectedTab = 7 }
                        )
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
                                    Text("OPENSHOOTER3", fontWeight = FontWeight.ExtraBold, color = FantechColors.TextPrimary)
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
                            androidx.compose.material3.IconButton(onClick = { selectedTab = 7 }) {
                                Icon(
                                    Icons.Default.Info,
                                    contentDescription = "About",
                                    tint = if (selectedTab == 7) FantechColors.Red else FantechColors.TextMuted
                                )
                            }
                        }
                    )
                },
                bottomBar = {
                    NavigationBar(containerColor = FantechColors.BgPanel) {
                        tabs.take(7).forEachIndexed { idx, tab ->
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
                    TabContent(
                        selectedTab = selectedTab,
                        vm = vm,
                        usbState = usbState,
                        draft = draft,
                        androidInput = androidInput,
                        androidDebug = androidDebug,
                        onOpenAbout = { selectedTab = 7 }
                    )
                }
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
                Text("OPENSHOOTER3", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.ExtraBold, color = Color.White)
                Text("USB Controller Companion", style = MaterialTheme.typography.labelSmall, color = Color(0xFFD0D3DC))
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

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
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
        }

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
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
                Text(
                    usbState.statusLog,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFFD0D3DC),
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
    androidInput: GamepadInputState,
    androidDebug: String,
    onOpenAbout: () -> Unit
) {
    when (selectedTab) {
        0 -> DashboardScreen(vm, usbState, draft, onOpenAbout)
        1 -> MappingScreen(vm, draft)
        2 -> SticksAndMotorsScreen(vm, draft)
        3 -> MotionScreen(vm, draft, usbState.inputState)
        4 -> TesterScreen(usbState.inputState, androidInput, androidDebug)
        5 -> FirmwareScreen(vm, onOpenAbout)
        6 -> SettingsScreen(vm)
        7 -> AboutScreen()
    }
}

@Composable
private fun SettingsScreen(vm: ControllerViewModel) {
    val loggingEnabled by vm.loggingEnabled.collectAsState()
    val logFileLabel by vm.logFileLabel.collectAsState()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Spacer(Modifier.height(4.dp))
        PanelCard {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Logging", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Enable logging", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            if (loggingEnabled && logFileLabel.isNotBlank()) {
                                "Saving to: $logFileLabel"
                            } else {
                                "When enabled, logs are saved in Downloads/OpenShooter3"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = FantechColors.TextMuted
                        )
                    }
                    Switch(
                        checked = loggingEnabled,
                        onCheckedChange = { vm.setLoggingEnabled(it) }
                    )
                }
                Text(
                    "Logs connection, profile load/save/switch, chunk retries, and errors to a timestamped .log file " +
                        "(one per enable). Useful when reporting bugs — attach the file from Downloads/OpenShooter3.",
                    style = MaterialTheme.typography.labelSmall,
                    color = FantechColors.TextMuted
                )
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}

private object AboutCopy {
    const val OPEN_SOURCE_BODY =
        "OpenShooter3 is an unofficial, independent open-source USB controller companion released under the MIT License and provided \"AS IS\" without warranty of any kind, express or implied."
    const val NO_AFFILIATION_BODY =
        "The developer of OpenShooter3 is not affiliated with, endorsed by, or connected to Fantech, GameSir, JieLi, Microsoft, or any other controller brand or hardware manufacturer. All product names and trademarks belong to their respective owners."
    const val FIRMWARE_RISK_BODY =
        "Flashing firmware over USB HID or UDisk recovery writes directly to your controller's internal flash memory and carries serious risk of permanently bricking or damaging the hardware — especially if you flash an incompatible or corrupted .ufw file, lose battery/USB power, or unplug the cable mid-update. Firmware flashing is done strictly at your own risk."
}

@Composable
private fun NoticeSectionText(
    heading: String,
    body: String,
    headingColor: Color = Color.White,
    bodyColor: Color = FantechColors.TextMuted
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(heading, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = headingColor)
        Text(body, style = MaterialTheme.typography.bodySmall, color = bodyColor)
    }
}

@Composable
private fun FirstLaunchDisclaimerDialog(onAcknowledge: () -> Unit) {
    AlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        containerColor = FantechColors.BgCard,
        title = {
            Text(
                "Welcome to OpenShooter3",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                NoticeSectionText("1. Independent Open-Source Project", AboutCopy.OPEN_SOURCE_BODY)
                NoticeSectionText("2. No Affiliation", AboutCopy.NO_AFFILIATION_BODY)
                NoticeSectionText(
                    "3. Firmware Flashing Risks",
                    AboutCopy.FIRMWARE_RISK_BODY,
                    headingColor = FantechColors.Amber,
                    bodyColor = Color(0xFFE6D5B8)
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onAcknowledge,
                colors = ButtonDefaults.buttonColors(containerColor = FantechColors.Red)
            ) {
                Text("I Understand & Accept", color = Color.White)
            }
        }
    )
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
    draft: ControllerProfile,
    onOpenAbout: () -> Unit
) {
    val connState = usbState.connectionState
    var showFactoryResetDialog by remember { mutableStateOf(false) }

    if (showFactoryResetDialog) {
        AlertDialog(
            onDismissRequest = { showFactoryResetDialog = false },
            title = { Text("Reset to Factory Settings?") },
            text = {
                Text(
                    "This will reset Profile ${usbState.activeProfileIndex} on the controller " +
                        "(button mappings, stick & trigger deadzones, vibration, and gyro config) " +
                        "back to factory defaults and write it to the controller."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showFactoryResetDialog = false
                        vm.factoryResetController()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = FantechColors.Red)
                ) {
                    Text("Factory Reset", color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { showFactoryResetDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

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
                Text(
                    "Driver: ${usbState.capabilities.brand} • ${usbState.capabilities.displayName} (${usbState.activeDriverId})",
                    style = MaterialTheme.typography.bodySmall,
                    color = FantechColors.TextMuted
                )
                Text("State: $connState  •  Firmware: ${usbState.firmwareVersion}", style = MaterialTheme.typography.bodySmall)
                if (connState == ConnectionState.CONNECTED_GAMEPAD_OTHER_MODE) {
                    Text(
                        usbState.statusLog,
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
                if (usbState.capabilities.supportsFactoryReset) {
                    OutlinedButton(
                        onClick = { showFactoryResetDialog = true },
                        enabled = connState == ConnectionState.CONNECTED_CONFIG,
                        border = BorderStroke(
                            1.dp,
                            FantechColors.Red.copy(alpha = if (connState == ConnectionState.CONNECTED_CONFIG) 0.75f else 0.3f)
                        ),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Reset Controller to Factory Settings")
                    }
                }
            }
        }

        if (usbState.capabilities.supportsCalibration) {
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
                        TextButton(onClick = { vm.usbManager.dumpUsbDescriptors() }) { Text("Dump USB Info") }
                        TextButton(onClick = { vm.usbManager.probeT7Protocol() }) { Text("Probe T7") }
                        TextButton(onClick = { vm.usbManager.scanAndConnect() }) { Text("Refresh") }
                    }
                }
                Text(
                    "Only Fantech Shooter III (WGP13S) is supported right now. Want your controller added? Tap 'Dump USB Info' -> 'Copy Log' in each wired/dongle mode and send it with your controller model.",
                    style = MaterialTheme.typography.labelSmall,
                    color = FantechColors.TextMuted
                )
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
                        Text("Diagnostic Output:", style = MaterialTheme.typography.labelMedium)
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

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "Unofficial open-source USB controller companion. Currently only Fantech Shooter III (WGP13S) is supported — share your controller model and 'Dump USB Info' log to request support for other controllers. Not affiliated with Fantech or any manufacturer.",
                style = MaterialTheme.typography.bodySmall,
                color = FantechColors.TextMuted,
                modifier = Modifier.weight(1f).padding(end = 8.dp)
            )
            TextButton(onClick = onOpenAbout) {
                Text("About")
            }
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
private fun MotionScreen(vm: ControllerViewModel, draft: ControllerProfile, inputState: GamepadInputState) {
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
                Text("Motion Axis & Stick Mapping", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                MotionPcStyleDiagram(m, inputState)
            }
        }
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
private fun MotionPcStyleDiagram(m: MotionConfig, inputState: GamepadInputState) {
    val active = m.activateBehavior != 0
    val yawActive = active && (m.motionAxis == 0 || m.motionAxis == 1)
    val rollActive = active && (m.motionAxis == 0 || m.motionAxis == 2)
    val stickX = if (m.mapToRightStick) inputState.rightStickX else inputState.leftStickX
    val stickY = if (m.mapToRightStick) inputState.rightStickY else inputState.leftStickY

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Left: Controller Gyro Yaw / Roll diagram (matching PC static/motion icons)
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Canvas(
                modifier = Modifier
                    .size(180.dp, 120.dp)
                    .background(FantechColors.BgCanvas, RoundedCornerShape(10.dp))
                    .border(1.dp, FantechColors.Border, RoundedCornerShape(10.dp))
            ) {
                val cx = size.width / 2f
                val cy = size.height / 2f

                // Minimalist controller body outline
                drawRoundRect(
                    color = Color(0xFF2D2F37),
                    topLeft = Offset(cx - 52f, cy - 24f),
                    size = Size(104f, 48f),
                    cornerRadius = CornerRadius(20f, 20f)
                )
                drawRoundRect(
                    color = if (active) FantechColors.Red else FantechColors.Border,
                    topLeft = Offset(cx - 52f, cy - 24f),
                    size = Size(104f, 48f),
                    cornerRadius = CornerRadius(20f, 20f),
                    style = Stroke(width = 3f)
                )

                // Yaw arc + arrowheads (horizontal rotation)
                if (yawActive) {
                    drawArc(
                        color = FantechColors.Red,
                        startAngle = 200f,
                        sweepAngle = 140f,
                        useCenter = false,
                        topLeft = Offset(cx - 72f, cy - 44f),
                        size = Size(144f, 38f),
                        style = Stroke(width = 4.5f)
                    )
                    drawCircle(FantechColors.Red, 5f, Offset(cx - 67f, cy - 30f))
                    drawCircle(FantechColors.Red, 5f, Offset(cx + 67f, cy - 30f))
                }

                // Roll arc + endpoints (tilt side-to-side)
                if (rollActive) {
                    drawArc(
                        color = Color(0xFF40C4FF),
                        startAngle = 20f,
                        sweepAngle = 140f,
                        useCenter = false,
                        topLeft = Offset(cx - 64f, cy + 6f),
                        size = Size(128f, 38f),
                        style = Stroke(width = 4.5f)
                    )
                    drawCircle(Color(0xFF40C4FF), 5f, Offset(cx - 59f, cy + 31f))
                    drawCircle(Color(0xFF40C4FF), 5f, Offset(cx + 59f, cy + 31f))
                }
            }
            Text(
                when {
                    !active -> "Gyro: Off"
                    m.motionAxis == 1 -> "Gyro: Yaw"
                    m.motionAxis == 2 -> "Gyro: Roll"
                    else -> "Gyro: Yaw + Roll"
                },
                style = MaterialTheme.typography.labelMedium,
                color = if (active) Color.White else FantechColors.TextMuted
            )
        }

        // Right: Stick Output Axis indicator (Aim RS / Steer LS + Active X/Y + Invert badges)
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(contentAlignment = Alignment.Center) {
                Canvas(
                    modifier = Modifier
                        .size(120.dp)
                        .background(FantechColors.BgCanvas, CircleShape)
                        .border(2.dp, if (active) FantechColors.Red else FantechColors.Border, CircleShape)
                ) {
                    val r = size.minDimension / 2f
                    val c = Offset(r, r)
                    drawCircle(Color(0xFF2D2F37), r * 0.42f, c)
                    val hColor = if (active) FantechColors.Red else FantechColors.TextMuted
                    // Horizontal X axis
                    drawLine(hColor, Offset(16f, r), Offset(size.width - 16f, r), strokeWidth = 4f)
                    drawCircle(hColor, 5f, Offset(16f, r))
                    drawCircle(hColor, 5f, Offset(size.width - 16f, r))
                    // Vertical Y axis (active only when activeAxis == 0)
                    if (m.activeAxis == 0) {
                        drawLine(hColor, Offset(r, 16f), Offset(r, size.height - 16f), strokeWidth = 4f)
                        drawCircle(hColor, 5f, Offset(r, 16f))
                        drawCircle(hColor, 5f, Offset(r, size.height - 16f))
                    }
                    // Live PC-style MotionIndicator crosshair (driven by LS/RS stick output)
                    val pos = Offset(
                        c.x + stickX.coerceIn(-1f, 1f) * (r - 18f),
                        c.y + stickY.coerceIn(-1f, 1f) * (r - 18f)
                    )
                    drawCircle(Color(0xFF1A1C21), 14f, c)
                    drawLine(Color.White, Offset(pos.x - 9f, pos.y), Offset(pos.x + 9f, pos.y), strokeWidth = 3f)
                    drawLine(Color.White, Offset(pos.x, pos.y - 9f), Offset(pos.x, pos.y + 9f), strokeWidth = 3f)
                    drawCircle(FantechColors.Red, 4.5f, pos)
                }
                Text(
                    if (m.mapToRightStick) "RS" else "LS",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.ExtraBold,
                    color = Color.White
                )
            }
            val invTags = buildList {
                if (m.invertX) add("Inv X")
                if (m.invertY) add("Inv Y")
            }.joinToString(" ")
            Text(
                (if (m.mapToRightStick) "Aim (RS)" else "Steer (LS)") +
                    (if (m.activeAxis == 0) " • X+Y" else " • X") +
                    (if (invTags.isNotEmpty()) " ($invTags)" else ""),
                style = MaterialTheme.typography.labelMedium,
                color = if (active) Color.White else FantechColors.TextMuted
            )
        }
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
    androidState: GamepadInputState,
    androidDebug: String
) {
    val activeButtons = hidState.buttons + androidState.buttons
    val lx = if (hidState.leftStickX != 0f) hidState.leftStickX else androidState.leftStickX
    val ly = if (hidState.leftStickY != 0f) hidState.leftStickY else androidState.leftStickY
    val rx = if (hidState.rightStickX != 0f) hidState.rightStickX else androidState.rightStickX
    val ry = if (hidState.rightStickY != 0f) hidState.rightStickY else androidState.rightStickY
    val lt = maxOf(hidState.leftTrigger, androidState.leftTrigger)
    val rt = maxOf(hidState.rightTrigger, androidState.rightTrigger)

    val merged = GamepadInputState(
        leftStickX = lx,
        leftStickY = ly,
        rightStickX = rx,
        rightStickY = ry,
        leftTrigger = lt,
        rightTrigger = rt,
        dpadHat = hidState.dpadHat,
        buttons = activeButtons,
        rawStatusHex = hidState.rawStatusHex
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Spacer(Modifier.height(4.dp))
        Text("Live Controller Tester", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Color.White)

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
                Text("Triggers (LT: $lt / 255, RT: $rt / 255)", color = Color.White)
                LinearProgressIndicator(progress = { lt / 255f }, color = FantechColors.Red, modifier = Modifier.fillMaxWidth())
                LinearProgressIndicator(progress = { rt / 255f }, color = FantechColors.Red, modifier = Modifier.fillMaxWidth())
            }
        }

        PanelCard {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Active Buttons", style = MaterialTheme.typography.titleSmall, color = Color.White)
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
                if (hidState.rawStatusHex.isNotEmpty()) {
                    Text(
                        "HID Raw[5..11]: ${hidState.rawStatusHex}",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = FantechColors.TextMuted
                    )
                }
                if (hidState.rawReportHex.isNotEmpty()) {
                    Text(
                        "HID[0..31]: ${hidState.rawReportHex}",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = FantechColors.TextMuted
                    )
                }
                if (androidDebug.isNotEmpty()) {
                    Text(
                        "Android Input: $androidDebug",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = Color(0xFF40C4FF)
                    )
                }
                Text(
                    "Note: Turbo is handled internally by controller hardware and does not report a standalone key.",
                    style = MaterialTheme.typography.labelSmall,
                    color = FantechColors.TextMuted
                )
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
            .height(175.dp)
    ) {
        val w = size.width
        val h = size.height
        val cx = w / 2f
        val cy = h * 0.50f
        val bodyW = minOf(w * 0.88f, h * 1.75f)
        val bodyH = bodyW * 0.44f
        val u = bodyW / 340f // Responsive scale unit

        fun active(vararg names: String): Boolean = names.any { it in highlightedButtons }
        fun btnColor(base: Color = Color(0xFF434652), vararg names: String): Color =
            if (active(*names)) FantechColors.Red else base

        // Left & Right ergonomic grips
        drawRoundRect(
            color = Color(0xFF25272E),
            topLeft = Offset(cx - bodyW * 0.48f, cy - bodyH * 0.10f),
            size = Size(bodyW * 0.24f, bodyH * 0.78f),
            cornerRadius = CornerRadius(32f * u, 32f * u)
        )
        drawRoundRect(
            color = Color(0xFF25272E),
            topLeft = Offset(cx + bodyW * 0.24f, cy - bodyH * 0.10f),
            size = Size(bodyW * 0.24f, bodyH * 0.78f),
            cornerRadius = CornerRadius(32f * u, 32f * u)
        )

        // Triggers LT / RT above body
        val ltFill = ((inputState?.leftTrigger ?: 0) / 255f).coerceIn(0f, 1f)
        val rtFill = ((inputState?.rightTrigger ?: 0) / 255f).coerceIn(0f, 1f)
        drawRoundRect(Color(0xFF1A1C21), Offset(cx - bodyW * 0.38f, cy - bodyH * 0.72f), Size(44f * u, 16f * u), CornerRadius(6f * u, 6f * u))
        if (ltFill > 0.05f || active("LT")) {
            drawRoundRect(FantechColors.Red, Offset(cx - bodyW * 0.38f, cy - bodyH * 0.72f), Size(44f * u * maxOf(ltFill, if (active("LT")) 1f else 0f), 16f * u), CornerRadius(6f * u, 6f * u))
        }
        drawRoundRect(Color(0xFF1A1C21), Offset(cx + bodyW * 0.38f - 44f * u, cy - bodyH * 0.72f), Size(44f * u, 16f * u), CornerRadius(6f * u, 6f * u))
        if (rtFill > 0.05f || active("RT")) {
            drawRoundRect(FantechColors.Red, Offset(cx + bodyW * 0.38f - 44f * u, cy - bodyH * 0.72f), Size(44f * u * maxOf(rtFill, if (active("RT")) 1f else 0f), 16f * u), CornerRadius(6f * u, 6f * u))
        }

        // Bumpers LB / RB
        drawRoundRect(btnColor(names = arrayOf("LB")), Offset(cx - bodyW * 0.40f, cy - bodyH * 0.55f), Size(56f * u, 14f * u), CornerRadius(7f * u, 7f * u))
        drawRoundRect(btnColor(names = arrayOf("RB")), Offset(cx + bodyW * 0.40f - 56f * u, cy - bodyH * 0.55f), Size(56f * u, 14f * u), CornerRadius(7f * u, 7f * u))

        // Main controller body
        drawRoundRect(
            color = Color(0xFF2D2F37),
            topLeft = Offset(cx - bodyW / 2f, cy - bodyH / 2f),
            size = Size(bodyW, bodyH),
            cornerRadius = CornerRadius(44f * u, 44f * u)
        )
        drawRoundRect(
            color = FantechColors.Border,
            topLeft = Offset(cx - bodyW / 2f, cy - bodyH / 2f),
            size = Size(bodyW, bodyH),
            cornerRadius = CornerRadius(44f * u, 44f * u),
            style = Stroke(width = 2.5f * u)
        )

        // Left Stick (top-left Xbox layout)
        val lsCenter = Offset(cx - bodyW * 0.27f, cy - bodyH * 0.10f)
        drawCircle(Color(0xFF17181C), 25f * u, lsCenter)
        val lsKnob = if (inputState != null) {
            Offset(lsCenter.x + inputState.leftStickX * 15f * u, lsCenter.y + inputState.leftStickY * 15f * u)
        } else lsCenter
        drawCircle(btnColor(Color(0xFF6B7080), "LSB", "LSB (L3)"), 16f * u, lsKnob)

        // 4-Way D-Pad (bottom-left)
        val dpad = Offset(cx - bodyW * 0.14f, cy + bodyH * 0.24f)
        val arm = 13f * u
        drawRoundRect(btnColor(names = arrayOf("Up", "D-Pad Up")), Offset(dpad.x - arm / 2f, dpad.y - arm * 1.45f), Size(arm, arm), CornerRadius(3f * u, 3f * u))
        drawRoundRect(btnColor(names = arrayOf("Down", "D-Pad Down")), Offset(dpad.x - arm / 2f, dpad.y + arm * 0.45f), Size(arm, arm), CornerRadius(3f * u, 3f * u))
        drawRoundRect(btnColor(names = arrayOf("Left", "D-Pad Left")), Offset(dpad.x - arm * 1.45f, dpad.y - arm / 2f), Size(arm, arm), CornerRadius(3f * u, 3f * u))
        drawRoundRect(btnColor(names = arrayOf("Right", "D-Pad Right")), Offset(dpad.x + arm * 0.45f, dpad.y - arm / 2f), Size(arm, arm), CornerRadius(3f * u, 3f * u))
        drawCircle(Color(0xFF343640), 5f * u, dpad)

        // Right Stick (bottom-right)
        val rsCenter = Offset(cx + bodyW * 0.14f, cy + bodyH * 0.24f)
        drawCircle(Color(0xFF17181C), 25f * u, rsCenter)
        val rsKnob = if (inputState != null) {
            Offset(rsCenter.x + inputState.rightStickX * 15f * u, rsCenter.y + inputState.rightStickY * 15f * u)
        } else rsCenter
        drawCircle(btnColor(Color(0xFF6B7080), "RSB", "RSB (R3)"), 16f * u, rsKnob)

        // Center cluster: Select, Home, Start, Turbo (left), Snap (right)
        drawCircle(btnColor(names = arrayOf("Select")), 7f * u, Offset(cx - 24f * u, cy - 10f * u))
        drawCircle(btnColor(Color(0xFF525663), "Home"), 11f * u, Offset(cx, cy - 12f * u))
        drawCircle(btnColor(names = arrayOf("Start")), 7f * u, Offset(cx + 24f * u, cy - 10f * u))
        drawRoundRect(btnColor(names = arrayOf("Turbo", "M")), Offset(cx - 19f * u, cy + 10f * u), Size(14f * u, 9f * u), CornerRadius(3f * u, 3f * u))
        drawRoundRect(btnColor(names = arrayOf("Snap", "Capture")), Offset(cx + 5f * u, cy + 10f * u), Size(14f * u, 9f * u), CornerRadius(3f * u, 3f * u))

        // Face buttons Y (top), A (bottom), X (left), B (right)
        val face = Offset(cx + bodyW * 0.28f, cy - bodyH * 0.10f)
        drawCircle(btnColor(Color(0xFF474A56), "Y"), 11f * u, Offset(face.x, face.y - 21f * u))
        drawCircle(btnColor(Color(0xFF474A56), "A"), 11f * u, Offset(face.x, face.y + 21f * u))
        drawCircle(btnColor(Color(0xFF474A56), "X"), 11f * u, Offset(face.x - 21f * u, face.y))
        drawCircle(btnColor(Color(0xFF474A56), "B"), 11f * u, Offset(face.x + 21f * u, face.y))

        // Rear Paddles L4 / R4
        drawRoundRect(btnColor(names = arrayOf("L4", "L4 Paddle")), Offset(cx - bodyW * 0.34f, cy + bodyH * 0.56f), Size(38f * u, 11f * u), CornerRadius(5f * u, 5f * u))
        drawRoundRect(btnColor(names = arrayOf("R4", "R4 Paddle")), Offset(cx + bodyW * 0.34f - 38f * u, cy + bodyH * 0.56f), Size(38f * u, 11f * u), CornerRadius(5f * u, 5f * u))
    }
}

@Composable
private fun StickVisualizer(label: String, x: Float, y: Float) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = Color.White)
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
        Text("X: ${"%.2f".format(x)}  Y: ${"%.2f".format(y)}", style = MaterialTheme.typography.labelSmall, color = FantechColors.TextMuted)
    }
}

@Composable
private fun FirmwareScreen(vm: ControllerViewModel, onOpenAbout: () -> Unit) {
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
                    "Select an official No_Key .ufw firmware file from your device storage. Flashing carries hardware bricking risk if interrupted or mismatched — do not unplug the controller while flashing.",
                    style = MaterialTheme.typography.bodySmall,
                    color = FantechColors.TextMuted
                )
                TextButton(onClick = onOpenAbout) {
                    Text("View About & Firmware Risk Notice")
                }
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

@Composable
private fun AboutScreen() {
    val context = LocalContext.current
    val versionName = remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "1.0.0"
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Spacer(Modifier.height(4.dp))

        PanelCard {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("About OpenShooter3 (v$versionName)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                NoticeSectionText("Open-Source Project (MIT License)", AboutCopy.OPEN_SOURCE_BODY)
                Text(
                    "Source: https://github.com/Afnankabiro/OpenShooter3",
                    style = MaterialTheme.typography.bodySmall,
                    color = FantechColors.TextMuted
                )
            }
        }

        PanelCard {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Supported Controllers & Requests", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                NoticeSectionText(
                    "Currently Supported",
                    "Only the Fantech Shooter III (WGP13S) controller is supported right now. Other USB controllers connect safely in read-only diagnostic mode."
                )
                NoticeSectionText(
                    "Request Support for Your Controller",
                    "Want your controller model added? Go to Home → USB & Input Diagnostics → Dump USB Info → Copy Log in each wired/dongle mode and send it along with your exact controller brand and model name."
                )
            }
        }

        PanelCard {
            NoticeSectionText("No Affiliation", AboutCopy.NO_AFFILIATION_BODY)
        }

        PanelCard {
            NoticeSectionText(
                "Firmware Flashing Risks",
                AboutCopy.FIRMWARE_RISK_BODY,
                headingColor = FantechColors.Amber,
                bodyColor = Color(0xFFE6D5B8)
            )
        }

        Spacer(Modifier.height(12.dp))
    }
}
