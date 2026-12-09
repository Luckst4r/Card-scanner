package com.luckst4r.cardscanner.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.SystemClock
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.luckst4r.cardscanner.CardScannerApp
import com.luckst4r.cardscanner.data.ScanStatus
import com.luckst4r.cardscanner.data.ScannedCard
import com.luckst4r.cardscanner.scan.MotionTrigger
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.Executors

@Composable
fun ScanScreen(app: CardScannerApp) {
    val context = LocalContext.current
    var hasPermission by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { hasPermission = it }
    LaunchedEffect(Unit) { if (!hasPermission) launcher.launch(Manifest.permission.CAMERA) }

    if (!hasPermission) {
        Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center) {
            Text("The camera is needed to scan cards.")
            Spacer(Modifier.padding(8.dp))
            Button(onClick = { launcher.launch(Manifest.permission.CAMERA) }) { Text("Allow camera") }
        }
        return
    }
    CameraScanner(app)
}

@Composable
private fun CameraScanner(app: CardScannerApp) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val settings by app.settings.settings.collectAsState()
    val expectingBack by app.scans.expectingBack.collectAsState()
    val counts by app.database.cards().observeCounts().collectAsState(initial = emptyList())
    val recent by app.database.cards().observe(ScanStatus.entries, "", 1).collectAsState(initial = emptyList())

    var sessionCount by remember { mutableIntStateOf(0) }
    var message by remember { mutableStateOf("Start with the stand empty, then slide cards in.") }
    var torch by remember { mutableStateOf(false) }
    var camera by remember { mutableStateOf<Camera?>(null) }

    val trigger = remember { MotionTrigger() }
    trigger.settleMillis = settings.settleMillis
    val imageCapture = remember {
        ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .build()
    }
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    var capturing by remember { mutableStateOf(false) }

    fun capture() {
        if (capturing) return
        capturing = true
        val temp = File(app.scans.photoDir, ".capture_${System.currentTimeMillis()}.jpg")
        imageCapture.takePicture(
            ImageCapture.OutputFileOptions.Builder(temp).build(),
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                    capturing = false
                    scope.launch {
                        val card = app.scans.onPhotoCaptured(temp)
                        if (card.backImage.isNotBlank()) {
                            message = "${card.sku}: back saved"
                        } else {
                            sessionCount++
                            message = "${card.sku}: saved, identifying..."
                        }
                    }
                }

                override fun onError(exception: ImageCaptureException) {
                    capturing = false
                    message = "Photo failed: ${exception.message}"
                    Log.w("ScanScreen", "Capture failed", exception)
                }
            },
        )
    }

    LaunchedEffect(Unit) {
        app.shutterPresses.collect {
            trigger.onManualCapture(SystemClock.elapsedRealtime())
            capture()
        }
    }

    DisposableEffect(lifecycleOwner) {
        onDispose {
            ProcessCameraProvider.getInstance(context).get().unbindAll()
            analysisExecutor.shutdown()
        }
    }

    Box(Modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                val previewView = PreviewView(ctx)
                val providerFuture = ProcessCameraProvider.getInstance(ctx)
                providerFuture.addListener({
                    val provider = providerFuture.get()
                    val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
                    val analysis = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()
                    analysis.setAnalyzer(analysisExecutor) { image ->
                        try {
                            val plane = image.planes[0]
                            val sig = MotionTrigger.signature(
                                plane.buffer, image.width, image.height, plane.rowStride, plane.pixelStride,
                            )
                            val fire = trigger.onFrame(sig, SystemClock.elapsedRealtime())
                            if (fire && app.settings.settings.value.autoCapture) {
                                ContextCompat.getMainExecutor(ctx).execute { capture() }
                            }
                        } finally {
                            image.close()
                        }
                    }
                    provider.unbindAll()
                    camera = provider.bindToLifecycle(
                        lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, imageCapture, analysis,
                    )
                }, ContextCompat.getMainExecutor(ctx))
                previewView
            },
        )

        // Status panel
        Column(
            Modifier.align(Alignment.TopCenter).fillMaxWidth()
                .background(Color(0xAA000000)).padding(12.dp),
        ) {
            val byStatus = counts.associate { it.status to it.count }
            val total = counts.sumOf { it.count }
            Text("Box ${settings.boxNumber}  |  this session: $sessionCount  |  total: $total")
            Text(
                "Waiting: ${byStatus[ScanStatus.PENDING] ?: 0}   " +
                    "Need review: ${(byStatus[ScanStatus.NEEDS_REVIEW] ?: 0) + (byStatus[ScanStatus.NO_MATCH] ?: 0)}   " +
                    "Errors: ${byStatus[ScanStatus.ERROR] ?: 0}",
            )
            recent.firstOrNull()?.let { Text("Last: ${describe(it)}") }
            Text(message)
            if (expectingBack) Text("Flip the card: the next photo is its back.", color = Color(0xFFFFD54F))
            if (settings.cardSightApiKey.isBlank()) {
                Text("Add your CardSight API key in Settings to identify cards.", color = Color(0xFFFF8A80))
            }
        }

        // Controls
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .background(Color(0xAA000000)).padding(12.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                FilterChip(
                    selected = settings.autoCapture,
                    onClick = { app.settings.update { it.copy(autoCapture = !it.autoCapture) } },
                    label = { Text("Hands-free") },
                )
                FilterChip(
                    selected = torch,
                    onClick = { torch = !torch; camera?.cameraControl?.enableTorch(torch) },
                    label = { Text("Light") },
                )
                OutlinedButton(onClick = {
                    trigger.reset()
                    message = "Learning the empty stand again. Clear it for a moment."
                }) { Text("Reset stand") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    trigger.onManualCapture(SystemClock.elapsedRealtime())
                    capture()
                }) { Text("Capture") }
                OutlinedButton(onClick = {
                    scope.launch { app.scans.undoLast(); message = "Removed the last card." }
                }) { Text("Undo last") }
                if (expectingBack) {
                    OutlinedButton(onClick = { app.scans.skipBack() }) { Text("Skip back") }
                }
            }
        }
    }
}

private fun describe(card: ScannedCard): String = when (card.status) {
    ScanStatus.PENDING -> "${card.sku} identifying..."
    ScanStatus.ERROR -> "${card.sku} error: ${card.errorMessage}"
    ScanStatus.NO_MATCH -> "${card.sku} no match${card.errorMessage?.let { " ($it)" } ?: ""}"
    else -> "${card.sku} ${card.suggestedTitle()} (${card.confidence.ifBlank { "checked" }})"
}
