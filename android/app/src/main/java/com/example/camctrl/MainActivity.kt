package com.example.camctrl

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.example.camctrl.camera.Camera2Controller
import com.example.camctrl.databinding.ActivityMainBinding
import com.example.camctrl.encode.VideoEncoder
import com.example.camctrl.state.*
import com.example.camctrl.stream.*
import kotlinx.coroutines.*

class MainActivity : AppCompatActivity(), CameraState.StateChangeListener {
    private val TAG = "MainActivity"
    
    private lateinit var binding: ActivityMainBinding
    
    // Core state management
    private lateinit var deviceCapabilities: DeviceCapabilities
    private lateinit var presetManager: PresetManager
    private lateinit var cameraState: CameraState
    
    // Camera and encoding
    private lateinit var videoEncoder: VideoEncoder
    private lateinit var camera2Controller: Camera2Controller
    
    // Streaming servers
    private lateinit var controlServer: ControlWsServer
    private lateinit var previewServer: PreviewWsServer
    private lateinit var rtspStreamer: RtspStreamer
    
    // Configuration
    private val CONTROL_PORT = 8080
    private val PREVIEW_PORT = 8081
    private val JETSON_HOST = "192.168.1.100" // TODO: Make configurable
    
    private val PERMISSIONS_REQUEST_CODE = 10
    private val REQUIRED_PERMISSIONS = arrayOf(
        Manifest.permission.CAMERA,
        Manifest.permission.RECORD_AUDIO,
        Manifest.permission.WRITE_EXTERNAL_STORAGE,
        Manifest.permission.INTERNET
    )
    
    // Coroutine scope for async operations
    private val mainScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        
        if (allPermissionsGranted()) {
            initializeApp()
        } else {
            ActivityCompat.requestPermissions(
                this, REQUIRED_PERMISSIONS, PERMISSIONS_REQUEST_CODE
            )
        }
    }
    
    /**
     * Initialize the complete application architecture
     */
    private fun initializeApp() {
        Log.i(TAG, "Initializing CamCtrl2 architecture")
        
        try {
            // Phase 1: Initialize state management
            initializeStateManagement()
            
            // Phase 2: Initialize streaming infrastructure
            initializeStreamingServers()
            
            // Phase 3: Initialize camera and encoder
            initializeCameraSystem()
            
            // Phase 4: Start services
            startServices()
            
            // Phase 5: Set up UI
            setupUI()
            
            Log.i(TAG, "CamCtrl2 initialized successfully")
            updateStatusDisplay("Ready - Control: $CONTROL_PORT, Preview: $PREVIEW_PORT")
            
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize app: ${e.message}", e)
            showError("Initialization failed: ${e.message}")
        }
    }
    
    /**
     * Phase 1: Initialize state management classes
     */
    private fun initializeStateManagement() {
        Log.d(TAG, "Phase 1: Initializing state management")
        
        // Device capabilities discovery
        deviceCapabilities = DeviceCapabilities(this)
        val caps = deviceCapabilities.discover()
        Log.i(TAG, "Device capabilities discovered: ${caps.optString("device")}")
        
        // Preset management
        presetManager = PresetManager(deviceCapabilities)
        val availablePresets = presetManager.getAvailablePresets()
        Log.i(TAG, "Available presets: ${availablePresets.map { it.id }}")
        
        // Camera state management
        cameraState = CameraState()
        cameraState.addListener(this)
    }
    
    /**
     * Phase 2: Initialize streaming servers
     */
    private fun initializeStreamingServers() {
        Log.d(TAG, "Phase 2: Initializing streaming servers")
        
        // Control WebSocket server (JSON messages)
        controlServer = ControlWsServer(CONTROL_PORT, deviceCapabilities, presetManager, cameraState)
        
        // Preview WebSocket server (H.264 binary stream)
        previewServer = PreviewWsServer(PREVIEW_PORT)
        
        // RTSP streamer for Jetson
        rtspStreamer = RtspStreamer(JETSON_HOST)
    }
    
    /**
     * Phase 3: Initialize camera and encoder
     */
    private fun initializeCameraSystem() {
        Log.d(TAG, "Phase 3: Initializing camera system")
        
        // Create video encoder with default settings (will be updated by presets)
        videoEncoder = VideoEncoder(1920, 1080, 30)
        
        // Set streaming endpoints on encoder
        videoEncoder.setStreamingEndpoints(previewServer, rtspStreamer)
        
        // Create camera controller with dependencies
        camera2Controller = Camera2Controller(
            this, deviceCapabilities, presetManager, cameraState, videoEncoder
        )
        
        // Set camera controller as message handler for control server
        controlServer.messageHandler = camera2Controller
    }
    
    /**
     * Phase 4: Start all services
     */
    private fun startServices() {
        Log.d(TAG, "Phase 4: Starting services")
        
        // Start WebSocket servers
        controlServer.start()
        previewServer.start()
        
        // Connect to RTSP server (async)
        mainScope.launch {
            try {
                if (rtspStreamer.connect()) {
                    Log.i(TAG, "Connected to RTSP server at $JETSON_HOST")
                } else {
                    Log.w(TAG, "Failed to connect to RTSP server - streaming to Mac only")
                }
            } catch (e: Exception) {
                Log.w(TAG, "RTSP connection error: ${e.message}")
            }
        }
        
        // Initialize camera system
        if (!camera2Controller.setup()) {
            throw RuntimeException("Failed to setup camera")
        }
    }
    
    /**
     * Phase 5: Set up UI elements
     */
    private fun setupUI() {
        Log.d(TAG, "Phase 5: Setting up UI")
        
        // Status display
        updateStatusDisplay("Initializing...")
        
        // Set up preview view
        binding.previewView.holder.addCallback(object : android.view.SurfaceHolder.Callback {
            override fun surfaceCreated(holder: android.view.SurfaceHolder) {
                Log.d(TAG, "Preview surface created")
            }
            
            override fun surfaceChanged(holder: android.view.SurfaceHolder, format: Int, width: Int, height: Int) {
                Log.d(TAG, "Preview surface changed: ${width}x${height}")
                // TODO: Set preview surface on camera controller
            }
            
            override fun surfaceDestroyed(holder: android.view.SurfaceHolder) {
                Log.d(TAG, "Preview surface destroyed")
            }
        })
        
        // Set up control buttons
        setupControlButtons()
    }
    
    /**
     * Set up UI control buttons
     */
    private fun setupControlButtons() {
        // Streaming control
        binding.streamButton.setOnClickListener {
            when (cameraState.getState()) {
                CameraState.State.READY -> {
                    camera2Controller.handleStartStream()
                }
                CameraState.State.STREAMING -> {
                    camera2Controller.handleStopStream()
                }
                else -> {
                    Log.w(TAG, "Cannot toggle streaming in state: ${cameraState.getState()}")
                }
            }
        }
        
        // Zoom control
        binding.zoomSlider.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: android.widget.SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    val zoomRatio = 1.0f + (progress / 20.0f) // Scale 0-100 to 1.0-6.0
                    camera2Controller.handleSetZoom(zoomRatio)
                }
            }
            override fun onStartTrackingTouch(seekBar: android.widget.SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: android.widget.SeekBar?) {}
        })
        
        // Preset selection (if available presets > 1)
        val presets = presetManager.getAvailablePresets()
        if (presets.size > 1) {
            // TODO: Create preset selection UI
            Log.d(TAG, "Multiple presets available: ${presets.map { it.id }}")
        }
    }
    
    /**
     * Update status display
     */
    private fun updateStatusDisplay(status: String) {
        runOnUiThread {
            binding.statusText.text = status
        }
    }
    
    /**
     * Show error message
     */
    private fun showError(message: String) {
        runOnUiThread {
            Toast.makeText(this, message, Toast.LENGTH_LONG).show()
            binding.statusText.text = "Error: $message"
        }
    }
    
    // --- CameraState.StateChangeListener Implementation ---
    
    override fun onStateChanged(oldState: CameraState.State, newState: CameraState.State) {
        Log.i(TAG, "Camera state changed: $oldState → $newState")
        
        runOnUiThread {
            when (newState) {
                CameraState.State.IDLE -> {
                    updateStatusDisplay("Camera idle")
                    binding.streamButton.text = "Initialize"
                    binding.streamButton.isEnabled = true
                }
                CameraState.State.READY -> {
                    updateStatusDisplay("Camera ready")
                    binding.streamButton.text = "Start Stream"
                    binding.streamButton.isEnabled = true
                }
                CameraState.State.STREAMING -> {
                    updateStatusDisplay("Streaming active")
                    binding.streamButton.text = "Stop Stream"
                    binding.streamButton.isEnabled = true
                }
                CameraState.State.ERROR -> {
                    val error = cameraState.getError() ?: "Unknown error"
                    updateStatusDisplay("Error: $error")
                    binding.streamButton.text = "Reset"
                    binding.streamButton.isEnabled = true
                }
            }
        }
        
        // Broadcast state update to web clients
        controlServer.broadcastStateUpdate()
    }
    
    override fun onPresetChanged(preset: Preset?) {
        Log.i(TAG, "Preset changed: ${preset?.id}")
        runOnUiThread {
            if (preset != null) {
                updateStatusDisplay("Preset: ${preset.name}")
            }
        }
    }
    
    override fun onError(message: String) {
        Log.e(TAG, "Camera error: $message")
        showError(message)
    }
    
    // --- Lifecycle Management ---
    
    private fun allPermissionsGranted() = REQUIRED_PERMISSIONS.all {
        ContextCompat.checkSelfPermission(baseContext, it) == PackageManager.PERMISSION_GRANTED
    }
    
    override fun onRequestPermissionsResult(
        requestCode: Int, permissions: Array<String>, grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == PERMISSIONS_REQUEST_CODE) {
            if (allPermissionsGranted()) {
                initializeApp()
            } else {
                Toast.makeText(this, "Permissions not granted by the user.", Toast.LENGTH_SHORT).show()
                finish()
            }
        }
    }
    
    override fun onDestroy() {
        super.onDestroy()
        Log.i(TAG, "Shutting down CamCtrl2")
        
        try {
            // Cancel all coroutines
            mainScope.cancel()
            
            // Stop streaming servers
            controlServer.stop()
            previewServer.stop()
            rtspStreamer.disconnect()
            
            // Release camera and encoder
            camera2Controller.release()
            videoEncoder.stop()
            
            // Remove state listeners
            cameraState.removeListener(this)
            
        } catch (e: Exception) {
            Log.e(TAG, "Error during shutdown: ${e.message}")
        }
    }
    
    override fun onPause() {
        super.onPause()
        // Stop streaming but keep camera ready
        if (cameraState.getState() == CameraState.State.STREAMING) {
            camera2Controller.handleStopStream()
        }
    }
    
    override fun onResume() {
        super.onResume()
        // Resume streaming if we were streaming before
        // This could be enhanced with saved state
    }
}
