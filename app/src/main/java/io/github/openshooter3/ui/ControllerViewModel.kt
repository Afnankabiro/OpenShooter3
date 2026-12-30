package io.github.openshooter3.ui

import android.app.Application
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.lifecycle.AndroidViewModel
import io.github.openshooter3.dfu.UfwImage
import io.github.openshooter3.logging.AppLogger
import io.github.openshooter3.protocol.ControllerProfile
import io.github.openshooter3.protocol.GamepadButton
import io.github.openshooter3.protocol.GamepadInputState
import io.github.openshooter3.protocol.MotionConfig
import io.github.openshooter3.protocol.MotorConfig
import io.github.openshooter3.protocol.StickConfig
import io.github.openshooter3.protocol.TriggerConfig
import io.github.openshooter3.usb.ConnectionState
import io.github.openshooter3.usb.ControllerSessionState
import io.github.openshooter3.usb.UsbControllerManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class ControllerViewModel(application: Application) : AndroidViewModel(application) {
    val usbManager = UsbControllerManager(application)
    val usbState: StateFlow<ControllerSessionState> = usbManager.state

    private val _draftProfile = MutableStateFlow(ControllerProfile())
    val draftProfile: StateFlow<ControllerProfile> = _draftProfile.asStateFlow()

    private val _androidInput = MutableStateFlow(GamepadInputState())
    val androidInput: StateFlow<GamepadInputState> = _androidInput.asStateFlow()

    private val _selectedUfw = MutableStateFlow<UfwImage?>(null)
    val selectedUfw: StateFlow<UfwImage?> = _selectedUfw.asStateFlow()

    private val _ufwStatus = MutableStateFlow("No .ufw file selected")
    val ufwStatus: StateFlow<String> = _ufwStatus.asStateFlow()

    private val _loggingEnabled = MutableStateFlow(AppLogger.isEnabled)
    val loggingEnabled: StateFlow<Boolean> = _loggingEnabled.asStateFlow()

    private val _logFileLabel = MutableStateFlow(AppLogger.fileLabel)
    val logFileLabel: StateFlow<String> = _logFileLabel.asStateFlow()

    private val _androidEventDebug = MutableStateFlow("")
    val androidEventDebug: StateFlow<String> = _androidEventDebug.asStateFlow()

    private val heldKeyButtons = mutableSetOf<String>()
    private val heldHatButtons = mutableSetOf<String>()
    var isTesterTabActive: Boolean = false

    init {
        AppLogger.init(application)
        _loggingEnabled.value = AppLogger.isEnabled
        _logFileLabel.value = AppLogger.fileLabel
        usbManager.register()
    }

    fun setLoggingEnabled(enabled: Boolean) {
        AppLogger.setEnabled(getApplication(), enabled)
        _loggingEnabled.value = AppLogger.isEnabled
        _logFileLabel.value = AppLogger.fileLabel
        AppLogger.log("Settings", "loggingEnabled=$enabled file=${AppLogger.fileLabel.ifBlank { "(none)" }}")
    }

    fun syncDraftFromController() {
        _draftProfile.value = usbState.value.profile
    }

    fun updateProfileName(name: String) {
        _draftProfile.value = _draftProfile.value.copy(profileName = name.take(31))
    }

    fun remapButton(slot: GamepadButton, target: GamepadButton) {
        val next = _draftProfile.value.keyMappings.toMutableMap()
        next[slot] = target
        _draftProfile.value = _draftProfile.value.copy(keyMappings = next)
    }

    fun resetMappingsToDefault() {
        _draftProfile.value = _draftProfile.value.copy(keyMappings = ControllerProfile.defaultMappings())
    }

    fun updateLeftStick(transform: StickConfig.() -> StickConfig) {
        _draftProfile.value = _draftProfile.value.copy(leftStick = _draftProfile.value.leftStick.transform())
    }

    fun updateRightStick(transform: StickConfig.() -> StickConfig) {
        _draftProfile.value = _draftProfile.value.copy(rightStick = _draftProfile.value.rightStick.transform())
    }

    fun updateTriggers(transform: TriggerConfig.() -> TriggerConfig) {
        _draftProfile.value = _draftProfile.value.copy(triggers = _draftProfile.value.triggers.transform())
    }

    fun updateMotion(transform: MotionConfig.() -> MotionConfig) {
        _draftProfile.value = _draftProfile.value.copy(motion = _draftProfile.value.motion.transform())
    }

    fun updateProfileFlags(transform: ControllerProfile.() -> ControllerProfile) {
        _draftProfile.value = _draftProfile.value.copy().transform()
    }

    fun updateMotor(transform: MotorConfig.() -> MotorConfig) {
        _draftProfile.value = _draftProfile.value.copy(motor = _draftProfile.value.motor.transform())
    }

    fun saveDraftToController() {
        usbManager.saveProfile(_draftProfile.value)
    }

    fun factoryResetController() {
        val idx = usbManager.state.value.activeProfileIndex
        val reset = usbManager.createFactoryDefaultProfile(
            profileIndex = idx,
            preserveRawFrom = _draftProfile.value.rawBytes
        )
        _draftProfile.value = reset
        if (usbManager.state.value.connectionState == ConnectionState.CONNECTED_CONFIG) {
            usbManager.saveProfile(reset, statusMessage = "Reset Profile $idx to factory settings")
        }
    }

    fun switchProfile(index: Int) {
        usbManager.loadProfile(index)
    }

    fun testRumble() {
        val m = _draftProfile.value.motor
        usbManager.testVibration(m.leftVibration * 255 / 100, m.rightVibration * 255 / 100)
    }

    fun stopRumble() {
        usbManager.testVibration(0, 0)
    }

    fun loadUfwBytes(bytes: ByteArray, fileName: String) {
        val parsed = UfwImage.parse(bytes)
        _selectedUfw.value = parsed
        _ufwStatus.value = if (parsed != null) {
            "$fileName • Chip: ${parsed.pid} • Entries: ${parsed.entries.size} • Size: ${parsed.fileSize} B"
        } else {
            "$fileName • Invalid or encrypted .ufw (expected No_Key .ufw image)"
        }
    }

    fun startFirmwareFlash() {
        val img = _selectedUfw.value ?: return
        usbManager.flashHidFirmware(img.rawBytes)
    }

    fun onAndroidKeyEvent(event: KeyEvent): Boolean {
        when (event.keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP,
            KeyEvent.KEYCODE_VOLUME_DOWN,
            KeyEvent.KEYCODE_VOLUME_MUTE,
            KeyEvent.KEYCODE_BACK,
            KeyEvent.KEYCODE_HOME,
            KeyEvent.KEYCODE_APP_SWITCH,
            KeyEvent.KEYCODE_POWER -> return false
        }
        // Ignore synthetic D-Pad events generated from joystick axes (scanCode == 0 and no GAMEPAD flag)
        val isSyntheticDpad = event.scanCode == 0 &&
            (event.source and android.view.InputDevice.SOURCE_GAMEPAD) == 0 &&
            event.keyCode in setOf(
                KeyEvent.KEYCODE_DPAD_UP,
                KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_DPAD_LEFT,
                KeyEvent.KEYCODE_DPAD_RIGHT
            )
        if (isSyntheticDpad) return false
        val label = when (event.keyCode) {
            KeyEvent.KEYCODE_BUTTON_A -> "A"
            KeyEvent.KEYCODE_BUTTON_B -> "B"
            KeyEvent.KEYCODE_BUTTON_X -> "X"
            KeyEvent.KEYCODE_BUTTON_Y -> "Y"
            KeyEvent.KEYCODE_BUTTON_L1 -> "LB"
            KeyEvent.KEYCODE_BUTTON_R1 -> "RB"
            KeyEvent.KEYCODE_BUTTON_L2 -> "LT"
            KeyEvent.KEYCODE_BUTTON_R2 -> "RT"
            KeyEvent.KEYCODE_BUTTON_THUMBL -> "LSB"
            KeyEvent.KEYCODE_BUTTON_THUMBR -> "RSB"
            KeyEvent.KEYCODE_BUTTON_START -> "Start"
            KeyEvent.KEYCODE_BUTTON_SELECT -> "Select"
            KeyEvent.KEYCODE_BUTTON_MODE -> "Home"
            KeyEvent.KEYCODE_BUTTON_C -> "Snap"
            KeyEvent.KEYCODE_BUTTON_Z -> "Turbo"
            KeyEvent.KEYCODE_MEDIA_RECORD, KeyEvent.KEYCODE_SYSRQ -> "Snap"
            KeyEvent.KEYCODE_DPAD_UP -> "Up"
            KeyEvent.KEYCODE_DPAD_DOWN -> "Down"
            KeyEvent.KEYCODE_DPAD_LEFT -> "Left"
            KeyEvent.KEYCODE_DPAD_RIGHT -> "Right"
            else -> "Key(${event.keyCode}/sc=${event.scanCode})"
        }
        if (event.action == KeyEvent.ACTION_DOWN) {
            heldKeyButtons.add(label)
        } else if (event.action == KeyEvent.ACTION_UP) {
            heldKeyButtons.remove(label)
        }
        _androidEventDebug.value = "Key=${KeyEvent.keyCodeToString(event.keyCode)} sc=${event.scanCode} act=${event.action} src=0x${event.source.toString(16)}"
        _androidInput.value = _androidInput.value.copy(buttons = (heldKeyButtons + heldHatButtons))
        return true
    }

    fun onAndroidMotionEvent(event: MotionEvent) {
        val lx = event.getAxisValue(MotionEvent.AXIS_X)
        val ly = event.getAxisValue(MotionEvent.AXIS_Y)
        val rx = event.getAxisValue(MotionEvent.AXIS_Z)
        val ry = event.getAxisValue(MotionEvent.AXIS_RZ)
        val ltRaw = maxOf(
            event.getAxisValue(MotionEvent.AXIS_LTRIGGER),
            event.getAxisValue(MotionEvent.AXIS_BRAKE)
        )
        val rtRaw = maxOf(
            event.getAxisValue(MotionEvent.AXIS_RTRIGGER),
            event.getAxisValue(MotionEvent.AXIS_GAS)
        )
        val lt = (ltRaw.coerceIn(0f, 1f) * 255).toInt()
        val rt = (rtRaw.coerceIn(0f, 1f) * 255).toInt()

        val hatX = event.getAxisValue(MotionEvent.AXIS_HAT_X)
        val hatY = event.getAxisValue(MotionEvent.AXIS_HAT_Y)
        heldHatButtons.clear()
        if (hatY <= -0.5f) heldHatButtons.add("Up")
        if (hatY >= 0.5f) heldHatButtons.add("Down")
        if (hatX <= -0.5f) heldHatButtons.add("Left")
        if (hatX >= 0.5f) heldHatButtons.add("Right")

        _androidEventDebug.value = "Hat=(${"%.1f".format(hatX)}, ${"%.1f".format(hatY)}) LS=(${"%.2f".format(lx)}, ${"%.2f".format(ly)})"
        _androidInput.value = _androidInput.value.copy(
            leftStickX = lx,
            leftStickY = ly,
            rightStickX = rx,
            rightStickY = ry,
            leftTrigger = lt,
            rightTrigger = rt,
            buttons = (heldKeyButtons + heldHatButtons)
        )
    }

    override fun onCleared() {
        super.onCleared()
        usbManager.unregister()
    }
}
