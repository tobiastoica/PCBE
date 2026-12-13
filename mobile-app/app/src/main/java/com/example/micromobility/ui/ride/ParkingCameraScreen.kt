package com.example.micromobility.ui.ride

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageCapture
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import com.example.micromobility.core.media.ParkingPhotoProcessor
import com.example.micromobility.ui.theme.LocalPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class DemoAiScenario(val label: String, val filename: String) {
    COMPLIANT("Standard AI", "compliant_sidewalk_bay.jpg"),
    RAMP_VIOLATION("Demo: Ramp Blocked", "violation_ramp_blocking.jpg"),
    TIPPED_VIOLATION("Demo: Tipped", "tipped_over_parking.jpg")
}

@Composable
fun ParkingCameraDialog(
    rideId: String,
    scooterId: String,
    isUploading: Boolean,
    photoProcessor: ParkingPhotoProcessor = remember { ParkingPhotoProcessor() },
    onDismiss: () -> Unit,
    onSubmitPhoto: (ByteArray, String) -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val palette = LocalPalette.current

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                    PackageManager.PERMISSION_GRANTED
        )
    }
    var cameraInitError by remember { mutableStateOf<String?>(null) }
    var capturedBytes by remember { mutableStateOf<ByteArray?>(null) }
    var selectedScenario by remember { mutableStateOf(DemoAiScenario.COMPLIANT) }
    var isCapturing by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    val imageCapture = remember {
        ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .build()
    }

    val previewBitmap by produceState<ImageBitmap?>(initialValue = null, key1 = capturedBytes) {
        value = capturedBytes?.let { bytes ->
            withContext(Dispatchers.Default) {
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
            }
        }
    }

    Dialog(
        onDismissRequest = { if (!isUploading) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF0A141A))
                .safeDrawingPadding()
        ) {
            when {
                previewBitmap != null -> {
                    Image(
                        bitmap = previewBitmap!!,
                        contentDescription = "Parking proof preview",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                hasCameraPermission && cameraInitError == null -> {
                    CameraXViewfinder(
                        imageCapture = imageCapture,
                        onInitError = { cameraInitError = it },
                        modifier = Modifier.fillMaxSize()
                    )
                }
                else -> {
                    CameraUnavailableFallback(
                        hasCameraPermission = hasCameraPermission,
                        cameraInitError = cameraInitError,
                        isCapturing = isCapturing,
                        onRequestPermission = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                        onUseSamplePhoto = {
                            coroutineScope.launch {
                                isCapturing = true
                                capturedBytes = photoProcessor.generateSampleJpeg(scooterId)
                                isCapturing = false
                            }
                        }
                    )
                }
            }

            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color.Black.copy(alpha = 0.65f)
                ) {
                    Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                        Text(
                            text = "Parking Verification • $scooterId",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        Text(
                            text = "Park upright on kickstand, clear of sidewalks & ramps",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFD0E4EC)
                        )
                    }
                }

                IconButton(
                    onClick = onDismiss,
                    enabled = !isUploading,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.65f))
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close camera",
                        tint = Color.White
                    )
                }
            }

            Surface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(16.dp),
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (capturedBytes == null) {
                        Button(
                            onClick = {
                                if (!isCapturing && hasCameraPermission && cameraInitError == null) {
                                    isCapturing = true
                                    capturePhotoFile(
                                        context = context,
                                        imageCapture = imageCapture,
                                        onFileSaved = { photoFile ->
                                            coroutineScope.launch {
                                                val bytes = photoProcessor.processCapturedFile(photoFile)
                                                isCapturing = false
                                                if (bytes == null) {
                                                    cameraInitError = "Captured photo was empty."
                                                } else {
                                                    capturedBytes = bytes
                                                }
                                            }
                                        },
                                        onError = { msg ->
                                            isCapturing = false
                                            cameraInitError = msg
                                        }
                                    )
                                }
                            },
                            enabled = hasCameraPermission && cameraInitError == null && !isCapturing,
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = palette.emerald),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .testTag("capture_photo_button")
                        ) {
                            if (isCapturing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp,
                                    color = Color.White
                                )
                            } else {
                                Icon(imageVector = Icons.Rounded.CameraAlt, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Capture Parking Photo", fontWeight = FontWeight.Bold)
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            DemoAiScenario.entries.forEach { scenario ->
                                FilterChip(
                                    selected = selectedScenario == scenario,
                                    onClick = { if (!isUploading) selectedScenario = scenario },
                                    label = {
                                        Text(
                                            text = scenario.label,
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    }
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = { capturedBytes = null },
                                enabled = !isUploading,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Retake")
                            }

                            Button(
                                onClick = {
                                    val bytes = capturedBytes ?: return@Button
                                    onSubmitPhoto(bytes, "${rideId}_${selectedScenario.filename}")
                                },
                                enabled = !isUploading,
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = palette.emerald),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("submit_stop_ride_button")
                            ) {
                                if (isUploading) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(20.dp),
                                        strokeWidth = 2.dp,
                                        color = Color.White
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Inspecting...")
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Submit & End", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CameraUnavailableFallback(
    hasCameraPermission: Boolean,
    cameraInitError: String?,
    isCapturing: Boolean,
    onRequestPermission: () -> Unit,
    onUseSamplePhoto: () -> Unit
) {
    val palette = LocalPalette.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = Icons.Rounded.CameraAlt,
            contentDescription = null,
            tint = palette.edgeCyan,
            modifier = Modifier.size(56.dp)
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = cameraInitError ?: "Camera permission is required for parking verification",
            style = MaterialTheme.typography.titleMedium,
            color = Color.White,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "You can grant permission or use a sample photo if running on a headless emulator.",
            style = MaterialTheme.typography.bodySmall,
            color = Color(0xFF9AB0BC)
        )
        Spacer(modifier = Modifier.height(16.dp))
        if (!hasCameraPermission) {
            Button(onClick = onRequestPermission) {
                Text("Grant Camera Permission")
            }
            Spacer(modifier = Modifier.height(10.dp))
        }
        OutlinedButton(
            enabled = !isCapturing,
            onClick = onUseSamplePhoto
        ) {
            Text("Use Emulator Sample Photo", color = Color.White)
        }
    }
}