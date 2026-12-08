package com.senplo.plocare.scanner

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageAnalysis
import androidx.camera.mlkit.vision.MlKitAnalyzer
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode

@Composable
actual fun CodeScannerView(
    frame: ScanFrame,
    onCodesScanned: (List<String>) -> Unit,
    modifier: Modifier,
    permissionPrompt: @Composable (requestPermission: () -> Unit) -> Unit,
    fallback: @Composable () -> Unit,
) {
    val context = LocalContext.current
    if (!context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)) {
        Box(modifier) { fallback() }
        return
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    var granted by remember { mutableStateOf(context.hasCameraPermission()) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    // Re-check on resume so a grant or revoke made in system settings applies on return.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) granted = context.hasCameraPermission()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    if (!granted) {
        Box(modifier) { permissionPrompt { permissionLauncher.launch(Manifest.permission.CAMERA) } }
        return
    }

    val currentOnCodesScanned by rememberUpdatedState(onCodesScanned)
    val controller = remember { LifecycleCameraController(context) }
    val previewView = remember { PreviewView(context).apply { this.controller = controller } }

    DisposableEffect(controller, lifecycleOwner, frame) {
        val scanner = BarcodeScanning.getClient(frame.scannerOptions())
        val executor = ContextCompat.getMainExecutor(context)
        controller.setEnabledUseCases(CameraController.IMAGE_ANALYSIS)
        // View-referenced boxes share the preview's coordinates, so the guide frame sits at the preview centre.
        controller.setImageAnalysisAnalyzer(
            executor,
            MlKitAnalyzer(listOf(scanner), ImageAnalysis.COORDINATE_SYSTEM_VIEW_REFERENCED, executor) { result ->
                val codes = result.getValue(scanner).orEmpty().mapNotNull { barcode ->
                    val text = barcode.rawValue ?: return@mapNotNull null
                    // An unknown box sorts last.
                    val box = barcode.boundingBox
                    ScannedCode(text, box?.exactCenterX() ?: Float.POSITIVE_INFINITY, box?.exactCenterY() ?: Float.POSITIVE_INFINITY)
                }
                if (codes.isNotEmpty()) {
                    currentOnCodesScanned(codes.nearestFirst(previewView.width / 2f, previewView.height / 2f))
                }
            },
        )
        controller.bindToLifecycle(lifecycleOwner)
        onDispose {
            controller.clearImageAnalysisAnalyzer()
            controller.unbind()
            scanner.close()
        }
    }

    Box(modifier) {
        AndroidView(modifier = Modifier.fillMaxSize(), factory = { previewView })
        ScanFrameOverlay(frame, Modifier.align(Alignment.Center))
    }
}

private fun Context.hasCameraPermission(): Boolean =
    ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

private fun ScanFrame.scannerOptions(): BarcodeScannerOptions = when (this) {
    ScanFrame.QR -> BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
    ScanFrame.BARCODE -> BarcodeScannerOptions.Builder().setBarcodeFormats(
        Barcode.FORMAT_CODE_128,
        Barcode.FORMAT_CODE_39,
        Barcode.FORMAT_CODE_93,
        Barcode.FORMAT_CODABAR,
        Barcode.FORMAT_EAN_13,
        Barcode.FORMAT_EAN_8,
        Barcode.FORMAT_ITF,
        Barcode.FORMAT_UPC_A,
        Barcode.FORMAT_UPC_E,
    ).build()
}
