// SPDX-License-Identifier: GPL-3.0-only
// ImSafe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.imsafe.capture

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import uk.jj.imsafe.ImSafeApp
import uk.jj.imsafe.data.ShareKind
import uk.jj.imsafe.location.Fix
import uk.jj.imsafe.location.Locator
import uk.jj.imsafe.ui.theme.ImSafeTheme
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

sealed class LocState {
    data object Looking : LocState()
    data class Found(val fix: Fix) : LocState()
    data object NotFound : LocState()
    data object NoPermission : LocState()
}

sealed class CamState {
    data object Starting : CamState()
    data object Ready : CamState()
    data class Failed(val reason: String) : CamState()
}

class CaptureViewModel(app: Application) : AndroidViewModel(app) {
    private val _loc = MutableStateFlow<LocState>(LocState.Looking)
    val loc: StateFlow<LocState> = _loc.asStateFlow()

    private val _shareId = MutableStateFlow<String?>(null)
    val shareId: StateFlow<String?> = _shareId.asStateFlow()

    private val _cam = MutableStateFlow<CamState>(CamState.Starting)
    val cam: StateFlow<CamState> = _cam.asStateFlow()

    private val _capturing = MutableStateFlow(false)
    val capturing: StateFlow<Boolean> = _capturing.asStateFlow()

    private val _torch = MutableStateFlow(false)
    val torch: StateFlow<Boolean> = _torch.asStateFlow()

    /** Started the moment the screen opens, in the app's scope so it outlives the screen. */
    val fix: Deferred<Fix?> = ImSafeApp.instance.appScope.async {
        if (!Locator.hasPermission(app)) {
            _loc.value = LocState.NoPermission
            return@async null
        }
        val f = Locator.current(app, 15_000) ?: Locator.lastKnown(app)
        _loc.value = if (f != null) LocState.Found(f) else LocState.NotFound
        f
    }

    private var imageCapture: ImageCapture? = null
    private var camera: Camera? = null

    fun bind(context: Context, owner: LifecycleOwner, view: PreviewView, kind: ShareKind) {
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            try {
                val provider = future.get()
                val preview = Preview.Builder().build().also { it.surfaceProvider = view.surfaceProvider }
                val capture = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .setFlashMode(if (kind == ShareKind.TAXI) ImageCapture.FLASH_MODE_OFF else ImageCapture.FLASH_MODE_AUTO)
                    .build()
                provider.unbindAll()
                camera = provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, capture)
                imageCapture = capture
                _torch.value = false
                _cam.value = CamState.Ready
            } catch (e: Exception) {
                imageCapture = null
                _cam.value = CamState.Failed("The camera couldn't start")
            }
        }, ContextCompat.getMainExecutor(context))
    }

    val hasTorch: Boolean get() = camera?.cameraInfo?.hasFlashUnit() == true

    fun toggleTorch() {
        val cam = camera ?: return
        val next = !_torch.value
        try {
            cam.cameraControl.enableTorch(next)
            _torch.value = next
        } catch (_: Exception) {
        }
    }

    fun shoot(context: Context, kind: ShareKind) {
        if (_shareId.value != null || _capturing.value) return
        val capture = imageCapture
        if (capture == null) {
            sendWithoutPhoto(context, kind)
            return
        }
        _capturing.value = true
        val app = context.applicationContext
        val name = "IMG_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.UK).format(Date()) + ".jpg"
        val file = File(ImSafeApp.graph.photosDir, name)
        val options = ImageCapture.OutputFileOptions.Builder(file).build()
        try {
            capture.takePicture(options, ContextCompat.getMainExecutor(app), object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                    _shareId.value = ShareCoordinator.send(app, kind, file, fix)
                    _capturing.value = false
                }

                override fun onError(exception: ImageCaptureException) {
                    // The photo didn't work, but the location must still go.
                    file.delete()
                    _shareId.value = ShareCoordinator.send(app, kind, null, fix)
                    _capturing.value = false
                }
            })
        } catch (e: Exception) {
            _shareId.value = ShareCoordinator.send(app, kind, null, fix)
            _capturing.value = false
        }
    }

    fun sendWithoutPhoto(context: Context, kind: ShareKind) {
        if (_shareId.value != null || _capturing.value) return
        _shareId.value = ShareCoordinator.send(context.applicationContext, kind, null, fix)
    }
}

class CaptureActivity : ComponentActivity() {
    private val vm: CaptureViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val kind = if (intent.getStringExtra(EXTRA_KIND) == ShareKind.TAXI.name) ShareKind.TAXI else ShareKind.PHOTO
        setContent {
            val settings by ImSafeApp.graph.settings.flow.collectAsStateWithLifecycle()
            ImSafeTheme(settings.theme) {
                CaptureScreen(vm = vm, kind = kind, onClose = { finish() })
            }
        }
    }

    companion object {
        const val EXTRA_KIND = "kind"
        fun intent(context: Context, kind: ShareKind) =
            Intent(context, CaptureActivity::class.java).putExtra(EXTRA_KIND, kind.name)
    }
}
