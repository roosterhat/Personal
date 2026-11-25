package com.example.armcontrol

import android.app.Application
import android.bluetooth.BluetoothDevice
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.armcontrol.ble.BleManager
import com.example.armcontrol.ble.ConnectionState
import com.example.armcontrol.ephemeris.Credentials
import com.example.armcontrol.ephemeris.CredentialsStore
import com.example.armcontrol.ephemeris.EphemerisEntry
import com.example.armcontrol.ephemeris.EphemerisRepository
import com.example.armcontrol.ephemeris.InitProgress
import com.example.armcontrol.ephemeris.LocationSource
import com.example.armcontrol.ephemeris.ObjectType
import com.example.armcontrol.ephemeris.Observer
import com.example.armcontrol.ephemeris.Pointing
import com.example.armcontrol.models.CalStatusEnum
import com.example.armcontrol.models.MotorStatusEnum
import com.example.armcontrol.models.Orientation
import com.example.armcontrol.models.Position
import com.example.armcontrol.models.ScannedDevice
import com.example.armcontrol.models.Status
import com.example.armcontrol.models.SystemState
import com.example.armcontrol.ui.StarImportState
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException
import android.os.SystemClock
import kotlin.math.abs
import android.hardware.GeomagneticField

class ArmControlViewModel(application: Application) : AndroidViewModel(application) {

    private val bleManager = BleManager(application)
    private val credentialStore = CredentialsStore(application)
    private val ephemeris = EphemerisRepository(application, credentialStore)
    private val location = LocationSource(application)
    private var sendJob: Job? = null
    private var controlJob: Job? = null
    private val jogLimiter = JogLimiter(maxLeadDeg = 30f, panSign = 1f, tiltSign = 1f)


    val ephemerisProgress: StateFlow<InitProgress> = ephemeris.progress
    val connectionState: StateFlow<ConnectionState> = bleManager.connectionState
    val scannedDevices: StateFlow<List<ScannedDevice>> = bleManager.scannedDevices
    val status: StateFlow<Status?> = bleManager.status
    val orientation: StateFlow<Orientation?> = bleManager.orientation
    var systemStatuses: StateFlow<List<SystemState>> = bleManager.systemStatuses
    val position: StateFlow<Position?> = bleManager.position
    val target: StateFlow<Position?> = bleManager.target
    val objects: StateFlow<List<EphemerisEntry>> = ephemeris.entries
    private val _observer = MutableStateFlow<Observer?>(null)
    val observer: StateFlow<Observer?> = _observer.asStateFlow()
    val serialComm: StateFlow<String> = bleManager.serialComm
    var frameSize: StateFlow<Int> = bleManager.frameProcessor.frameSize.asStateFlow()
    var currentFrameSize: StateFlow<Int> = bleManager.frameProcessor.currentSize.asStateFlow()
    var frame: StateFlow<ImageBitmap?> = bleManager.frameProcessor.frame.asStateFlow()

    var isCalibrating by mutableStateOf(false)
    var isHoming by mutableStateOf(false)
    var showCal by mutableStateOf(false)
    var showCalWarning by mutableStateOf(false)

    val savedCredentials = MutableStateFlow(credentialStore.load())
    val starImport = MutableStateFlow<StarImportState>(StarImportState.Idle)

    var az: Float = 0f
    var el: Float = 0f
    var brightness: Float = 1f
    var currentTrack: EphemerisEntry? = null
    var pendingTrack: EphemerisEntry? = null
    var serialCommSubSequence: Int = 0

    /** Track tab's active type filter (null = All); lives here so it survives the panel closing. */
    var trackTypeFilter by mutableStateOf<ObjectType?>(null)


    init {
        viewModelScope.launch {
            bleManager.connectionState.collect { state ->
                controlJob?.cancel()
                controlJob = null
                if (state is ConnectionState.Connected) {
                    controlJob = launch { runControlLoops() }
                }
            }
        }
        refreshEphemeris()
    }

    private suspend fun runControlLoops() = coroutineScope {
        launch {
            delay(50)
            while (isActive) {
                setPosition()
                delay(50)
            }
        }
        launch {
            delay(200)
            while (isActive) {
                trackObject()
                delay(200)
            }
        }
        launch {
            currentFrameSize.collect { state ->
                if (frameSize.value != 0 && state == frameSize.value && frame.value == null) {
                    bleManager.frameProcessor.compile()
                }
            }
        }
    }

    fun saveCredentials(c: Credentials) {
        credentialStore.save(c)
        savedCredentials.value = c
    }
    fun removeCredentials() {
        credentialStore.clear()
        savedCredentials.value = null
    }

    fun refreshEphemeris() {
        viewModelScope.launch { ephemeris.refresh() }
    }

    fun refreshLocation() {
        viewModelScope.launch {
            location.currentObserver()?.let { _observer.value = it }
        }
    }

    fun isBluetoothEnabled() = bleManager.isBluetoothEnabled()

    fun startScan() = bleManager.startScan()
    fun stopScan() = bleManager.stopScan()

    fun connect(device: BluetoothDevice) {
        bleManager.connect(device)
        resetValues()
    }

    fun disconnect() {
        bleManager.disconnect()
        resetValues()
    }

    fun resetValues() {
        currentTrack = null
        isCalibrating = false
        isHoming = false
        showCal = false
        showCalWarning = false
        az = 0f
        el = 0f
        jogLimiter.reset()
    }

    /** Call when the finger leaves the pad. The limiter keeps the lead small, so nothing needs correcting. */
    fun endJog() {
        az = 0f
        el = 0f
        jogLimiter.reset()
    }

    fun setPosition() {
        if (sendJob?.isActive == true || (az == 0f && el == 0f) || currentTrack != null) return
        val t = target.value
        val p = position.value
        var pan = az * 10
        var tilt = -el * 5
        if (t != null && p != null) {
            val limited = jogLimiter.limit(pan, tilt, t, p, SystemClock.elapsedRealtime())
            pan = limited.first
            tilt = limited.second
        }
        if (abs(pan) < 0.05f && abs(tilt) < 0.05f) return
        sendJob = viewModelScope.launch {
            bleManager.sendDeltaCoordinates(pan, tilt)
        }
    }

    fun trackObject() {
        if (sendJob?.isActive == true || currentTrack == null || observer.value == null) return

        sendJob = viewModelScope.launch {
            val azEl = Pointing.azEl(currentTrack!!, observer.value!!)
            bleManager.sendTrackingCoordinates(azEl.azimuthDeg.toFloat(), azEl.elevationDeg.toFloat())
        }
    }

    fun setTrackObject(obj: EphemerisEntry, force: Boolean = false) {
        if(!isCalibrated() && !force) {
            showCalWarning = true
            pendingTrack = obj
        }
        else if(obj == currentTrack) {
            stopTracking()
        }
        else {
            showCalWarning = false
            currentTrack = obj
            pendingTrack = null
            sendJob = viewModelScope.launch {
                bleManager.setHoldPosition(true)
            }
        }
    }

    fun home() {
        if (sendJob?.isActive == true) return
        sendJob = viewModelScope.launch {
            isHoming = true
            bleManager.home()
            delay(500)
            while (status.value?.motorStatus == MotorStatusEnum.HOMING)
                delay(100)
            isHoming = false
        }
    }

    fun toggleLaser() {
        if (sendJob?.isActive == true) return
        sendJob = viewModelScope.launch {
            bleManager.setLaser(!(status.value?.laserEnabled ?: false))
        }
    }

    fun toggleMotors() {
        if (sendJob?.isActive == true || (status.value?.motorStatus ?: 0) != MotorStatusEnum.IDLE) return
        sendJob = viewModelScope.launch {
            bleManager.setMotor((status.value?.motorStatus) == MotorStatusEnum.DISABLED)
        }
    }

    fun zero() {
        if (sendJob?.isActive == true) return
        sendJob = viewModelScope.launch {
            bleManager.zero()
        }
    }

    fun toggleHoldPosition() {
        if (sendJob?.isActive == true) return
        sendJob = viewModelScope.launch {
            bleManager.setHoldPosition(!(status.value?.holdPosition ?: false))
        }
    }

    fun setPos(az: Float, el: Float) {
        if (sendJob?.isActive == true) return
        sendJob = viewModelScope.launch {
            bleManager.sendAbsoluteCoordinates(az, el)
        }
    }

    fun setDeltaPos(az: Float, el: Float) {
        if (sendJob?.isActive == true) return
        sendJob = viewModelScope.launch {
            bleManager.sendDeltaCoordinates(az, el)
        }
    }

    fun spin360() {
        if (sendJob?.isActive == true) return
        sendJob = viewModelScope.launch {
            bleManager.spin360()
        }
    }

    fun reset() {
        sendJob = viewModelScope.launch {
            bleManager.resetDevice()
        }
    }

    fun requestFrame() {
        sendJob = viewModelScope.launch {
            bleManager.getFrame()
        }
    }

    fun calibrateGyro() {
        if (sendJob?.isActive == true) return
        sendJob = viewModelScope.launch {
            isCalibrating = true
            bleManager.calibrateGyro()
            delay(500)
            while (status.value?.gyroCalStatus == CalStatusEnum.RUNNING)
                delay(100)
            isCalibrating = false
        }
    }

    fun calibrateMag() {
        if (sendJob?.isActive == true) return
        sendJob = viewModelScope.launch {
            isCalibrating = true
            val geoData = getGeomagneticData(observer.value!!.latitudeDeg, observer.value!!.longitudeDeg, observer.value!!.altitudeM)
            bleManager.calibrateMag(geoData.first, geoData.second)
            delay(500)
            while (status.value?.magCalStatus == CalStatusEnum.RUNNING)
                delay(100)
            isCalibrating = false
        }
    }

    fun calibrateFocalPX() {
        if (sendJob?.isActive == true) return
        sendJob = viewModelScope.launch {
            isCalibrating = true
            serialCommSubSequence = serialComm.value.length
            bleManager.calibrateFocalPX()
            delay(500)
            while (status.value?.focalCalStatus == CalStatusEnum.RUNNING)
                delay(100)
            isCalibrating = false
        }
    }

    fun cancelMagCalibration() {
        sendJob = viewModelScope.launch {
            bleManager.cancelMagCalibration()
        }
    }

    fun cancelFocalCalibration() {
        sendJob = viewModelScope.launch {
            bleManager.cancelFocalCalibration()
        }
    }

    fun calibrateAndTrack(obj: EphemerisEntry) {
        viewModelScope.launch {
            showCal = true
            showCalWarning = false
            while (showCal && !isCalibrated())
                delay(100)

            if(isCalibrated())
                setTrackObject(obj)
        }
    }

    fun stopTracking() {
        if (sendJob?.isActive == true) return

        currentTrack = null
        sendJob = viewModelScope.launch {
            bleManager.stopTrack()
            bleManager.setHoldPosition(false)
        }
    }

    fun setBrightnessValue(value: Float) {
        if (sendJob?.isActive == true) return

        brightness = value
        sendJob = viewModelScope.launch {
            bleManager.setBrightness(brightness)
        }
    }

    fun importStarFile(uri: Uri) = viewModelScope.launch {
        val name = ephemeris.displayName(uri) ?: "catalog.csv"
        starImport.value = StarImportState.Importing(name, null)
        starImport.value = try {
            val n = ephemeris.importStarCatalog(uri) { p ->
                starImport.value = StarImportState.Importing(name, p)
            }
            StarImportState.Done(name, n)
        } catch (e: CancellationException) { throw e
        } catch (e: Exception) {
            StarImportState.Failed(name, e.message ?: "Import failed")
        }
    }

    fun clearCacheAndReload() = viewModelScope.launch {
        ephemeris.clearCache()
        ephemeris.refresh(force = true)
    }

    fun isCalibrated(): Boolean {
        return status.value?.gyroCalStatus == CalStatusEnum.CALIBRATED
                && status.value?.magCalStatus == CalStatusEnum.CALIBRATED
    }

    fun getGeomagneticData(lat: Double, lon: Double, altM: Double = 0.0): Pair<Float, Float> {
        val g = GeomagneticField(lat.toFloat(), lon.toFloat(), altM.toFloat(), System.currentTimeMillis())
        val bzUt = -g.z / 1000f          // g.z is nT, positive DOWN; your body/ref frame is z-up
        val declinationDeg = g.declination // east positive, degrees
        return bzUt to declinationDeg
    }

    override fun onCleared() {
        super.onCleared()
        disconnect()
    }
}
