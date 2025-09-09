package com.example.camctrl.camera

import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.*
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.util.Range
import android.util.Size
import android.view.Surface
import java.util.*
import kotlin.math.roundToInt
import org.json.JSONObject
import com.example.camctrl.state.*
import com.example.camctrl.encode.VideoEncoder
import com.example.camctrl.stream.ControlWsServer

/**
 * Camera2Controller manages the Android Camera2 API functionality with preset-based configuration.
 * 
 * This includes:
 * - Camera device selection and opening
 * - Preset-based camera session management
 * - Camera request building and submission
 * - Parameter control (zoom, exposure, focus, white balance)
 * - Per-frame metadata handling and telemetry
 * - Integration with state management and streaming
 */
class Camera2Controller(
    private val context: Context,
    private val deviceCapabilities: DeviceCapabilities,
    private val presetManager: PresetManager,
    private val cameraState: CameraState,
    private val videoEncoder: VideoEncoder
) : ControlWsServer.ControlMessageHandler {
    private val TAG = "Camera2Controller"
    
    // Camera related members
    private var cameraManager: CameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var previewSurface: Surface? = null
    private var encoderSurface: Surface? = null
    private var captureRequest: CaptureRequest? = null
    private var cameraCharacteristics: CameraCharacteristics? = null
    
    // Camera ID (default to main back camera)
    private var currentCameraId = "0"
    
    // Thread handling
    private val cameraThread = HandlerThread("CameraThread").apply { start() }
    private val cameraHandler = Handler(cameraThread.looper)
    
    // Current camera settings
    private var currentZoom = 1.0f
    private var currentAeMode = CaptureRequest.CONTROL_AE_MODE_ON
    private var currentAfMode = CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO
    private var currentAwbMode = CaptureRequest.CONTROL_AWB_MODE_AUTO
    private var currentAeCompensation = 0
    private var isOisEnabled = true
    private var isEisEnabled = false
    
    // Current preset settings
    private var currentVideoSize = Size(1920, 1080)
    private var currentTargetFps = Range(30, 30)
    
    // Lock states
    private var isAeLocked = false
    private var isAwbLocked = false
    
    // Telemetry data
    private var lastCaptureResult: CaptureResult? = null
    private var telemetryHandler: Handler? = null
    
    /**
     * Set up the camera with default settings
     */
    fun setup(): Boolean {
        try {
            Log.i(TAG, "Setting up camera: $currentCameraId")
            
            // Get camera characteristics
            cameraCharacteristics = cameraManager.getCameraCharacteristics(currentCameraId)
            
            // Check camera capabilities
            val capabilities = cameraCharacteristics!!
                .get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: return false
            
            if (!capabilities.contains(
                    CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_BACKWARD_COMPATIBLE)) {
                Log.e(TAG, "Camera $currentCameraId doesn't support backward compatible mode")
                cameraState.setState(CameraState.State.ERROR, "Camera not backward compatible")
                return false
            }
            
            // Open the camera device
            cameraManager.openCamera(currentCameraId, cameraStateCallback, cameraHandler)
            
            // Apply default preset if none is set
            if (cameraState.getPreset() == null) {
                val defaultPreset = presetManager.getDefaultPreset()
                if (defaultPreset != null) {
                    applyPreset(defaultPreset)
                }
            }
            
            return true
            
        } catch (e: CameraAccessException) {
            Log.e(TAG, "Failed to access camera: ${e.message}")
            cameraState.setState(CameraState.State.ERROR, "Camera access failed: ${e.message}")
            return false
        } catch (e: SecurityException) {
            Log.e(TAG, "No camera permission: ${e.message}")
            cameraState.setState(CameraState.State.ERROR, "No camera permission")
            return false
        }
    }
    
    /**
     * Set the surfaces for preview and encoding
     */
    fun setSurfaces(previewSurface: Surface, encoderSurface: Surface) {
        this.previewSurface = previewSurface
        this.encoderSurface = encoderSurface
        
        // If camera is already opened, create a new session
        cameraDevice?.let { createCaptureSession() }
    }
    
    /**
     * Create a capture session with the provided surfaces
     */
    private fun createCaptureSession() {
        val surfaces = mutableListOf<Surface>()
        
        previewSurface?.let { surfaces.add(it) }
        encoderSurface?.let { surfaces.add(it) }
        
        if (surfaces.isEmpty()) {
            Log.e(TAG, "No surfaces available for capture session")
            return
        }
        
        try {
            cameraDevice?.createCaptureSession(surfaces, sessionStateCallback, cameraHandler)
        } catch (e: CameraAccessException) {
            Log.e(TAG, "Failed to create capture session: ${e.message}")
        }
    }
    
    /**
     * Build a capture request with the current settings
     */
    private fun buildCaptureRequest(): CaptureRequest.Builder {
        val builder = cameraDevice!!.createCaptureRequest(CameraDevice.TEMPLATE_RECORD)
        
        // Add surfaces
        previewSurface?.let { builder.addTarget(it) }
        encoderSurface?.let { builder.addTarget(it) }
        
        // Set auto-exposure mode and compensation
        builder.set(CaptureRequest.CONTROL_AE_MODE, currentAeMode)
        builder.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, currentAeCompensation)
        
        // Set auto-focus mode
        builder.set(CaptureRequest.CONTROL_AF_MODE, currentAfMode)
        
        // Set auto white-balance mode
        builder.set(CaptureRequest.CONTROL_AWB_MODE, currentAwbMode)
        
        // Set FPS range
        builder.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, currentTargetFps)
        
        // Set zoom level if device supports it (Android 10+)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            builder.set(CaptureRequest.CONTROL_ZOOM_RATIO, currentZoom)
        } else {
            // Use SCALER_CROP_REGION as fallback for older devices
            // TODO: Implement crop region calculation for older Android versions
        }
        
        // Set optical image stabilization
        if (isOisEnabled) {
            builder.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, 
                        CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON)
        } else {
            builder.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, 
                        CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_OFF)
        }
        
        // Set electronic image stabilization (video stabilization)
        if (isEisEnabled) {
            builder.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, 
                        CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON)
        } else {
            builder.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, 
                        CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF)
        }
        
        return builder
    }
    
    /**
     * Start a repeating capture request with current settings
     */
    private fun startRepeatingRequest() {
        try {
            val requestBuilder = buildCaptureRequest()
            captureRequest = requestBuilder.build()
            captureSession?.setRepeatingRequest(captureRequest!!, captureCallback, cameraHandler)
        } catch (e: CameraAccessException) {
            Log.e(TAG, "Failed to start repeating request: ${e.message}")
        }
    }
    
    /**
     * Update the capture request with new settings
     */
    private fun updateRepeatingRequest() {
        if (captureSession == null) return
        
        startRepeatingRequest()
    }
    
    /**
     * Set the zoom ratio (1.0 = no zoom)
     */
    fun setZoomRatio(ratio: Float) {
        currentZoom = ratio
        updateRepeatingRequest()
    }
    
    /**
     * Set auto exposure lock
     */
    fun setAeLock(locked: Boolean) {
        isAeLocked = locked
        updateRepeatingRequest()
    }
    
    /**
     * Set auto white balance lock
     */
    fun setAwbLock(locked: Boolean) {
        isAwbLocked = locked
        updateRepeatingRequest()
    }
    
    /**
     * Set video profile (resolution and FPS)
     */
    fun setVideoProfile(width: Int, height: Int, fps: Int, highSpeed: Boolean) {
        currentVideoSize = Size(width, height)
        currentTargetFps = Range(fps, fps)
        
        // For high-speed recording, we would need to create a constrained high-speed session
        // That's beyond the scope of this basic implementation
        
        // Recreate capture session with new settings
        if (cameraDevice != null) {
            captureSession?.close()
            createCaptureSession()
        }
    }
    
    /**
     * Switch between front and back cameras
     */
    fun switchCamera(facing: Int) {
        // Release current camera
        release()
        
        // Find camera ID with requested facing
        try {
            for (id in cameraManager.cameraIdList) {
                val characteristics = cameraManager.getCameraCharacteristics(id)
                val cameraFacing = characteristics.get(CameraCharacteristics.LENS_FACING)
                
                if (cameraFacing == facing) {
                    currentCameraId = id
                    setup()
                    break
                }
            }
        } catch (e: CameraAccessException) {
            Log.e(TAG, "Failed to get camera ID list: ${e.message}")
        }
    }
    
    /**
     * Get current telemetry data as JSON-ready map
     */
    fun getTelemetryData(): Map<String, Any> {
        val result = lastCaptureResult ?: return emptyMap()
        
        val data = mutableMapOf<String, Any>()
        
        // Auto-focus state
        result.get(CaptureResult.CONTROL_AF_STATE)?.let {
            data["af"] = it
        }
        
        // Auto-exposure state
        result.get(CaptureResult.CONTROL_AE_STATE)?.let {
            data["ae"] = it
        }
        
        // ISO / Sensitivity
        result.get(CaptureResult.SENSOR_SENSITIVITY)?.let {
            data["iso"] = it
        }
        
        // Exposure time (ns)
        result.get(CaptureResult.SENSOR_EXPOSURE_TIME)?.let {
            data["expNs"] = it
        }
        
        // Current zoom ratio
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            result.get(CaptureResult.CONTROL_ZOOM_RATIO)?.let {
                data["zoom"] = (it * 100).roundToInt() / 100.0 // Round to 2 decimal places
            }
        }
        
        // Current FPS range
        result.get(CaptureResult.CONTROL_AE_TARGET_FPS_RANGE)?.let {
            data["fps"] = it.upper
        }
        
        return data
    }
    
    /**
     * Release all camera resources
     */
    fun release() {
        captureSession?.close()
        captureSession = null
        
        cameraDevice?.close()
        cameraDevice = null
        
        // Stop the background thread
        cameraThread.quitSafely()
    }
    
    /**
     * Callback for camera device state changes
     */
    private val cameraStateCallback = object : CameraDevice.StateCallback() {
        override fun onOpened(camera: CameraDevice) {
            Log.d(TAG, "Camera opened: ${camera.id}")
            cameraDevice = camera
            
            // Create capture session if surfaces are available
            if (previewSurface != null || encoderSurface != null) {
                createCaptureSession()
            }
        }
        
        override fun onDisconnected(camera: CameraDevice) {
            Log.d(TAG, "Camera disconnected: ${camera.id}")
            camera.close()
            cameraDevice = null
        }
        
        override fun onError(camera: CameraDevice, error: Int) {
            Log.e(TAG, "Camera error: $error")
            camera.close()
            cameraDevice = null
        }
    }
    
    /**
     * Callback for capture session state changes
     */
    private val sessionStateCallback = object : CameraCaptureSession.StateCallback() {
        override fun onConfigured(session: CameraCaptureSession) {
            Log.d(TAG, "Capture session configured")
            captureSession = session
            
            // Transition to READY state when session is configured
            if (cameraState.getState() == CameraState.State.IDLE) {
                cameraState.transitionTo(CameraState.State.READY)
            }
            
            startRepeatingRequest()
        }
        
        override fun onConfigureFailed(session: CameraCaptureSession) {
            Log.e(TAG, "Failed to configure capture session")
            cameraState.setState(CameraState.State.ERROR, "Failed to configure capture session")
        }
    }
    
    /**
     * Callback for capture results
     */
    private val captureCallback = object : CameraCaptureSession.CaptureCallback() {
        override fun onCaptureCompleted(
            session: CameraCaptureSession,
            request: CaptureRequest,
            result: TotalCaptureResult
        ) {
            lastCaptureResult = result
            // Send telemetry updates periodically
            sendTelemetryUpdate()
        }
    }
    
    // --- ControlMessageHandler Implementation ---
    
    override fun handleSetPreset(presetId: String): Boolean {
        Log.d(TAG, "handleSetPreset: $presetId")
        
        val preset = presetManager.getPreset(presetId)
        if (preset == null) {
            Log.e(TAG, "Unknown preset: $presetId")
            return false
        }
        
        // Check if we're in READY state (can change presets)
        if (cameraState.getState() != CameraState.State.READY &&
            cameraState.getState() != CameraState.State.IDLE) {
            Log.w(TAG, "Cannot change preset in state: ${cameraState.getState()}")
            return false
        }
        
        return applyPreset(preset)
    }
    
    override fun handleStartStream(): Boolean {
        Log.d(TAG, "handleStartStream")
        
        if (cameraState.getState() != CameraState.State.READY) {
            Log.w(TAG, "Cannot start stream in state: ${cameraState.getState()}")
            return false
        }
        
        return startStreaming()
    }
    
    override fun handleStopStream(): Boolean {
        Log.d(TAG, "handleStopStream")
        
        if (cameraState.getState() != CameraState.State.STREAMING) {
            Log.w(TAG, "Cannot stop stream in state: ${cameraState.getState()}")
            return false
        }
        
        return stopStreaming()
    }
    
    override fun handleSetZoom(zoom: Float): Boolean {
        Log.d(TAG, "handleSetZoom: $zoom")
        
        if (cameraState.getState() == CameraState.State.IDLE) {
            Log.w(TAG, "Cannot set zoom in IDLE state")
            return false
        }
        
        currentZoom = zoom.coerceIn(1.0f, getMaxZoom())
        updateRepeatingRequest()
        return true
    }
    
    override fun handleSetFocus(mode: String, distance: Float?): Boolean {
        Log.d(TAG, "handleSetFocus: mode=$mode, distance=$distance")
        
        if (cameraState.getState() == CameraState.State.IDLE) {
            Log.w(TAG, "Cannot set focus in IDLE state")
            return false
        }
        
        currentAfMode = when (mode) {
            "OFF" -> CaptureRequest.CONTROL_AF_MODE_OFF
            "AUTO" -> CaptureRequest.CONTROL_AF_MODE_AUTO
            "CONTINUOUS_PICTURE" -> CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE
            "CONTINUOUS_VIDEO" -> CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO
            "MACRO" -> CaptureRequest.CONTROL_AF_MODE_MACRO
            else -> {
                Log.w(TAG, "Unknown focus mode: $mode")
                return false
            }
        }
        
        updateRepeatingRequest()
        return true
    }
    
    override fun handleSetExposure(mode: String, compensation: Float?): Boolean {
        Log.d(TAG, "handleSetExposure: mode=$mode, compensation=$compensation")
        
        if (cameraState.getState() == CameraState.State.IDLE) {
            Log.w(TAG, "Cannot set exposure in IDLE state")
            return false
        }
        
        currentAeMode = when (mode) {
            "OFF" -> CaptureRequest.CONTROL_AE_MODE_OFF
            "AUTO" -> CaptureRequest.CONTROL_AE_MODE_ON
            else -> {
                Log.w(TAG, "Unknown exposure mode: $mode")
                return false
            }
        }
        
        compensation?.let {
            currentAeCompensation = it.toInt()
        }
        
        updateRepeatingRequest()
        return true
    }
    
    override fun handleSetWhiteBalance(mode: String): Boolean {
        Log.d(TAG, "handleSetWhiteBalance: $mode")
        
        if (cameraState.getState() == CameraState.State.IDLE) {
            Log.w(TAG, "Cannot set white balance in IDLE state")
            return false
        }
        
        currentAwbMode = when (mode) {
            "OFF" -> CaptureRequest.CONTROL_AWB_MODE_OFF
            "AUTO" -> CaptureRequest.CONTROL_AWB_MODE_AUTO
            "DAYLIGHT" -> CaptureRequest.CONTROL_AWB_MODE_DAYLIGHT
            "CLOUDY" -> CaptureRequest.CONTROL_AWB_MODE_CLOUDY_DAYLIGHT
            "FLUORESCENT" -> CaptureRequest.CONTROL_AWB_MODE_FLUORESCENT
            "INCANDESCENT" -> CaptureRequest.CONTROL_AWB_MODE_INCANDESCENT
            else -> {
                Log.w(TAG, "Unknown white balance mode: $mode")
                return false
            }
        }
        
        updateRepeatingRequest()
        return true
    }
    
    override fun handleSwitchCamera(cameraId: Int): Boolean {
        Log.d(TAG, "handleSwitchCamera: $cameraId")
        
        if (cameraState.getState() == CameraState.State.STREAMING) {
            Log.w(TAG, "Cannot switch camera while streaming")
            return false
        }
        
        // Stop current camera
        release()
        
        // Switch to new camera
        currentCameraId = cameraId.toString()
        
        // Reinitialize
        return setup()
    }
    
    override fun handleSetStabilization(ois: Boolean, eis: Boolean): Boolean {
        Log.d(TAG, "handleSetStabilization: ois=$ois, eis=$eis")
        
        if (cameraState.getState() == CameraState.State.IDLE) {
            Log.w(TAG, "Cannot set stabilization in IDLE state")
            return false
        }
        
        isOisEnabled = ois
        isEisEnabled = eis
        
        updateRepeatingRequest()
        return true
    }
    
    // --- Private Helper Methods ---
    
    /**
     * Apply a preset to the camera
     */
    private fun applyPreset(preset: Preset): Boolean {
        try {
            Log.i(TAG, "Applying preset: ${preset.id} (${preset.size.width}x${preset.size.height}@${preset.fps}fps)")
            
            currentVideoSize = preset.size
            currentTargetFps = Range(preset.fps, preset.fps)
            
            // Update encoder with new settings
            videoEncoder.stop()
            val encoderSurface = videoEncoder.start()
            
            if (encoderSurface == null) {
                Log.e(TAG, "Failed to start encoder with preset")
                return false
            }
            
            this.encoderSurface = encoderSurface
            
            // Update camera state
            cameraState.setPreset(preset)
            
            // Recreate capture session with new encoder surface
            captureSession?.close()
            createCaptureSession()
            
            Log.i(TAG, "Preset applied successfully: ${preset.id}")
            return true
            
        } catch (e: Exception) {
            Log.e(TAG, "Failed to apply preset: ${e.message}")
            return false
        }
    }
    
    /**
     * Start streaming
     */
    private fun startStreaming(): Boolean {
        try {
            if (!cameraState.transitionTo(CameraState.State.STREAMING)) {
                return false
            }
            
            Log.i(TAG, "Streaming started")
            return true
            
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start streaming: ${e.message}")
            cameraState.setState(CameraState.State.ERROR, "Failed to start streaming: ${e.message}")
            return false
        }
    }
    
    /**
     * Stop streaming
     */
    private fun stopStreaming(): Boolean {
        try {
            if (!cameraState.transitionTo(CameraState.State.READY)) {
                return false
            }
            
            Log.i(TAG, "Streaming stopped")
            return true
            
        } catch (e: Exception) {
            Log.e(TAG, "Failed to stop streaming: ${e.message}")
            return false
        }
    }
    
    /**
     * Get maximum zoom ratio supported by current camera
     */
    private fun getMaxZoom(): Float {
        return cameraCharacteristics?.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM) ?: 1.0f
    }
    
    /**
     * Send telemetry update periodically
     */
    private fun sendTelemetryUpdate() {
        // Send telemetry every 30 frames (~1 second at 30fps)
        if (lastCaptureResult != null && Math.random() < 0.033) {
            val telemetry = getCurrentTelemetry()
            // Could broadcast telemetry via ControlWsServer here
        }
    }
    
    /**
     * Get current telemetry data as JSON
     */
    private fun getCurrentTelemetry(): JSONObject {
        val telemetry = JSONObject()
        val result = lastCaptureResult
        
        if (result != null) {
            // Auto-focus state
            result.get(CaptureResult.CONTROL_AF_STATE)?.let {
                telemetry.put("afState", it)
            }
            
            // Auto-exposure state
            result.get(CaptureResult.CONTROL_AE_STATE)?.let {
                telemetry.put("aeState", it)
            }
            
            // ISO sensitivity
            result.get(CaptureResult.SENSOR_SENSITIVITY)?.let {
                telemetry.put("iso", it)
            }
            
            // Exposure time (convert to ms)
            result.get(CaptureResult.SENSOR_EXPOSURE_TIME)?.let {
                telemetry.put("exposureMs", it / 1_000_000.0)
            }
            
            // Current zoom ratio
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                result.get(CaptureResult.CONTROL_ZOOM_RATIO)?.let {
                    telemetry.put("zoom", (it * 100).roundToInt() / 100.0)
                }
            }
        }
        
        // Add current preset info
        cameraState.getPreset()?.let { preset ->
            telemetry.put("preset", preset.id)
            telemetry.put("resolution", "${preset.size.width}x${preset.size.height}")
            telemetry.put("fps", preset.fps)
        }
        
        // Add camera state
        telemetry.put("state", cameraState.getState().name)
        
        return telemetry
    }
}
