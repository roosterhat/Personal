package com.example.armcontrol.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.GpsFixed
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.ScreenRotation
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.outlined.FlashlightOn
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material3.Icon
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import com.example.armcontrol.ArmControlViewModel
import com.example.armcontrol.models.SystemStatusEnum
import java.util.Locale
import kotlin.math.hypot
import kotlin.math.min


private fun fmt(v: Float): String = String.format(Locale.US, "%+6.2f", v)
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ControlScreen(viewModel: ArmControlViewModel) {
    val status by viewModel.status.collectAsState()
    val orientation by viewModel.orientation.collectAsState()
    val systemStatues by viewModel.systemStatuses.collectAsState()
    val objects by viewModel.objects.collectAsState()
    val credentials by viewModel.savedCredentials.collectAsState()
    val starImportState by viewModel.starImport.collectAsState()
    val serialComm by viewModel.serialComm.collectAsState()
    val frameSize by viewModel.frameSize.collectAsState()
    val currentFrameSize by viewModel.currentFrameSize.collectAsState()
    val frame by viewModel.frame.collectAsState()

    var handleX by remember { mutableFloatStateOf(0.5f) }
    var handleY by remember { mutableFloatStateOf(0.5f) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Astral Compass", fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.width(10.dp))
                        StatusChip(
                            label = status?.systemStatus?.name ?: "OFFLINE",
                            active = status?.systemStatus == SystemStatusEnum.TRACKING
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                actions = {
                    TextButton(onClick = { viewModel.disconnect() }) { Text("Disconnect") }
                }
            )
        }
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .padding(padding)
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .align(Alignment.TopCenter),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                ReadoutCard(
                    targetAz = viewModel.target.value?.azimuth ?: 0f,
                    targetEl = viewModel.target.value?.elevation ?: 0f,
                    actualAz = viewModel.position.value?.azimuth ?: 0f,
                    actualEl = viewModel.position.value?.elevation ?: 0f,
                    trackLabel = viewModel.currentTrack?.let { "${it.name} · ${it.type}" },
                    modifier = Modifier.widthIn(max = 360.dp).fillMaxWidth()
                )

                Spacer(Modifier.height(20.dp))

                PanTiltPad(
                    x = handleX,
                    y = handleY,
                    onDrag = { _x, _y ->
                        val r = 0.5f
                        var x = _x - r
                        var y = _y - r

                        val rat = min(r / hypot(x, y), 1f)

                        x *= rat
                        y *= rat

                        handleX = r + x
                        handleY = r + y

                        viewModel.az = x
                        viewModel.el = y
                    },
                    onReset = {
                        handleX = 0.5f
                        handleY = 0.5f
                        viewModel.endJog()
                    }
                )

                Spacer(Modifier.height(20.dp))

                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.widthIn(max = 360.dp).fillMaxWidth()
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        ControlTile(
                            label = "Home",
                            icon = Icons.Outlined.Home,
                            onClick = { viewModel.home() },
                            enabled = !viewModel.isHoming,
                            loading = viewModel.isHoming,
                            modifier = Modifier.weight(1f)
                        )
                        ControlTile(
                            label = "Zero",
                            icon = Icons.Outlined.MyLocation,
                            onClick = { viewModel.zero() },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        val tracking = (status?.systemStatus ?: SystemStatusEnum.IDLE) == SystemStatusEnum.TRACKING
                        ControlTile(
                            label = "Track",
                            icon = Icons.Outlined.GpsFixed,
                            active = tracking,
                            onClick = { viewModel.stopTracking() },
                            modifier = Modifier.weight(1f)
                        )
                        ControlTile(
                            label = "Hold",
                            icon = Icons.Outlined.Lock,
                            active = status?.holdPosition ?: false,
                            onClick = { viewModel.toggleHoldPosition() },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    ControlTile(
                        label = "Laser",
                        icon = Icons.Outlined.FlashlightOn,
                        active = status?.laserEnabled ?: false,
                        accent = Color(0xFFE53935),
                        onClick = { viewModel.toggleLaser() },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
            SlideUpTabPanel(
                tabs = listOf(
                    BottomTabItem(
                        label = "Telemetry",
                        icon = Icons.Outlined.ScreenRotation,
                        content = {
                            Column(modifier = Modifier.align(Alignment.BottomCenter),
                                horizontalAlignment = Alignment.CenterHorizontally)
                            {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Surface (
                                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                        modifier = Modifier.padding(4.dp),
                                        shape = RoundedCornerShape(20.dp)
                                    ) {
                                        OrientationIndicator3D(
                                            roll = -(orientation?.RPY?.get(1) ?: 0f),
                                            pitch = -(orientation?.RPY?.get(0) ?: 0f),
                                            yaw = -(orientation?.RPY?.get(2) ?: 0f),
                                            modifier = Modifier.size(130.dp)
                                        )
                                    }

                                    val rows = buildList {
                                        status?.let {
                                            add("Status" to "${it.systemStatus}")
                                            add("Motors" to "${it.motorStatus}")
                                            add("Serial" to if(it.serialReady) "CONNECTED" else "ERROR")
                                            add("LM" to "(${it.limitSwitch[0]}, ${it.limitSwitch[1]})")
                                            add("IMU" to "${it.IMU_hz}hz")
                                            add("CAM" to "${it.CAM_hz}hz")
                                            add("GyroCal" to "${it.gyroCalStatus}")
                                            add("MagCal" to "${it.magCalStatus}")
                                            add("North" to "${it.northOffset}°")
                                        }
                                        orientation?.let {
                                            add("RPY" to "(${fmt(it.RPY[0])}, ${fmt(it.RPY[1])}, ${fmt(it.RPY[2])})")
                                            add("Bias" to "(${fmt(it.bias[0])}, ${fmt(it.bias[1])}, ${fmt(it.bias[2])})")
                                            add("Gyro" to "(${fmt(it.gyro[0])}, ${fmt(it.gyro[1])}, ${fmt(it.gyro[2])})")
                                            add("Acc" to "(${fmt(it.acceleration[0])}, ${fmt(it.acceleration[1])}, ${fmt(it.acceleration[2])})")
                                            add("Rot" to "(${fmt(it.rotationEstimate[0])}, ${fmt(it.rotationEstimate[1])}, ${fmt(it.rotationEstimate[2])})")
                                            add("Track" to "${it.rotationInlinerCount}, ${String.format(Locale.US, "%.3f", it.rotationResidualRMS)}, ${String.format(Locale.US, "%.3f", it.rotation_dt)}s")
                                        }
                                    }

                                    TelemetryTable(rows = rows, modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    ),
                    BottomTabItem(
                        label = "Threads",
                        icon = Icons.Outlined.Memory,
                        scrollable = false,
                        height = 460.dp,
                        content = { TaskMonitorPanel(systemStatues) }
                    ),
                    BottomTabItem(
                        label = "Track",
                        icon = Icons.Outlined.GpsFixed,
                        scrollable = false,
                        height = 460.dp,
                        content = {
                            CelestialSearchContent(
                                objects,
                                { viewModel.setTrackObject(it) },
                                viewModel.currentTrack,
                                selectedType = viewModel.trackTypeFilter,
                                onSelectedTypeChange = { viewModel.trackTypeFilter = it }
                            )
                        }
                    ),
                    BottomTabItem(
                        label = "Cal",
                        icon = Icons.Outlined.Build,
                        content = {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    ControlTile(
                                        label = "Calibrate",
                                        icon = Icons.Outlined.Build,
                                        onClick = { viewModel.showCal = true },
                                        active = true,
                                        showState = false,
                                        modifier = Modifier.weight(1f)
                                    )
                                    ControlTile(
                                        label = "Reset",
                                        icon = Icons.Outlined.RestartAlt,
                                        onClick = { viewModel.reset() },
                                        active = true,
                                        accent = Color(0xFFE53935),
                                        showState = false,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    ControlTile(
                                        label = "Home",
                                        icon = Icons.Outlined.Home,
                                        onClick = { viewModel.home() },
                                        enabled = !viewModel.isHoming,
                                        loading = viewModel.isHoming,
                                        modifier = Modifier.weight(1f)
                                    )
                                    ControlTile(
                                        label = "Zero",
                                        icon = Icons.Outlined.MyLocation,
                                        onClick = { viewModel.zero() },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    ControlTile(
                                        label = "AZ 360",
                                        icon = Icons.Outlined.Sync,
                                        onClick = { viewModel.spin360() },
                                        modifier = Modifier.weight(1f)
                                    )
                                    ControlTile(
                                        label = "EL 90",
                                        icon = Icons.Outlined.ArrowUpward,
                                        onClick = { viewModel.setPos(0f, 90f) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    ),
                    BottomTabItem(
                        label = "Settings",
                        icon = Icons.Outlined.Settings,
                        scrollable = false,
                        height = 700.dp,
                        content = { SettingsContent(
                            credentials,
                            { viewModel.saveCredentials(it) },
                            { viewModel.removeCredentials() },
                            starImportState,
                            { viewModel.importStarFile(it) },
                            { viewModel.clearCacheAndReload() },
                            viewModel.brightness,
                            { viewModel.setBrightnessValue(it) },
                            serialComm,
                            frame,
                            frameSize,
                            currentFrameSize,
                            { viewModel.requestFrame() }
                        )}
                    ),
                ),
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }

        viewModel.showCalWarning.let { state ->
            if(state && viewModel.pendingTrack != null) {
                CalibrationWarningDialog(
                    onCalibrate = { viewModel.calibrateAndTrack(viewModel.pendingTrack!!) },
                    onTrackAnyway = { viewModel.setTrackObject(viewModel.pendingTrack!!, true) },
                    onCancel = { viewModel.showCalWarning = false }
                )
            }
        }

        viewModel.showCal.let { state ->
            if(state && status != null && orientation != null) {
                CalibrationDialog(
                    status!!,
                    orientation!!,
                    serialComm.substring(min(viewModel.serialCommSubSequence, serialComm.length)),
                    { viewModel.calibrateGyro() },
                    { viewModel.calibrateMag() },
                    { viewModel.calibrateFocalPX() },
                    { viewModel.cancelMagCalibration() },
                    { viewModel.cancelFocalCalibration() },
                    { viewModel.showCal = false }
                )
            }
        }
    }
}

private fun fmtDeg(v: Float): String = String.format(Locale.US, "%7.2f°", v)

@Composable
private fun StatusChip(label: String, active: Boolean) {
    val dot = if (active) Color(0xFF3DDC84) else MaterialTheme.colorScheme.outline
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f))
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
        Spacer(Modifier.width(6.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ReadoutCard(
    targetAz: Float,
    targetEl: Float,
    actualAz: Float,
    actualEl: Float,
    trackLabel: String?,
    modifier: Modifier = Modifier
) {
    val mono = FontFamily.Monospace
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // Always occupy the same height so the card doesn't jump when tracking starts/stops.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().height(20.dp)
            ) {
                val tint = if (trackLabel != null) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                Icon(
                    Icons.Outlined.GpsFixed,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    trackLabel ?: "No object tracked",
                    style = MaterialTheme.typography.titleSmall,
                    color = tint,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(Modifier.fillMaxWidth()) {
                ReadoutColumn("TARGET", targetAz, targetEl, mono, Modifier.weight(1f))
                Box(
                    Modifier
                        .width(1.dp)
                        .height(56.dp)
                        .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                        .align(Alignment.CenterVertically)
                )
                ReadoutColumn("ACTUAL", actualAz, actualEl, mono, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun ReadoutColumn(title: String, az: Float, el: Float, mono: FontFamily, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            title,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            letterSpacing = 1.5.sp
        )
        Spacer(Modifier.height(6.dp))
        Row {
            Text("AZ ", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(fmtDeg(az), style = MaterialTheme.typography.titleMedium, fontFamily = mono, fontWeight = FontWeight.Medium)
        }
        Row {
            Text("EL ", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(fmtDeg(el), style = MaterialTheme.typography.titleMedium, fontFamily = mono, fontWeight = FontWeight.Medium)
        }
    }
}

/** active == null -> plain action button; true/false -> toggle with state coloring. */
@Composable
private fun ControlTile(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean? = null,
    accent: Color = Color(0xFF1E9E4A),
    enabled: Boolean = true,
    loading: Boolean = false,
    showState: Boolean = true
) {
    val container = when (active) {
        true -> accent
        false -> MaterialTheme.colorScheme.surfaceVariant
        null -> MaterialTheme.colorScheme.secondaryContainer
    }
    val content = when (active) {
        true -> Color.White
        false -> MaterialTheme.colorScheme.onSurfaceVariant
        null -> MaterialTheme.colorScheme.onSecondaryContainer
    }
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = container,
            contentColor = content,
            disabledContainerColor = container.copy(alpha = 0.6f),
            disabledContentColor = content.copy(alpha = 0.6f)
        ),
        modifier = modifier.height(60.dp)
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
                color = LocalContentColor.current
            )
        } else {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.Start) {
                Text(label, fontWeight = FontWeight.SemiBold)
                if (active != null && showState) {
                    Text(
                        if (active) "ON" else "OFF",
                        style = MaterialTheme.typography.labelSmall,
                        color = content.copy(alpha = 0.8f)
                    )
                }
            }
        }
    }
}
