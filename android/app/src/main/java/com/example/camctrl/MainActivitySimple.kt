package com.example.camctrl

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.example.camctrl.databinding.ActivityMainBinding

/**
 * Simple MainActivity for testing basic initialization
 */
class MainActivitySimple : AppCompatActivity() {
    private val TAG = "MainActivitySimple"
    
    private lateinit var binding: ActivityMainBinding
    
    private val PERMISSIONS_REQUEST_CODE = 10
    private val REQUIRED_PERMISSIONS = arrayOf(
        Manifest.permission.CAMERA,
        Manifest.permission.RECORD_AUDIO,
        Manifest.permission.INTERNET
    )
    
    // WRITE_EXTERNAL_STORAGE is only needed on older Android versions
    private val CONDITIONAL_PERMISSIONS = if (android.os.Build.VERSION.SDK_INT < 33) {
        arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE)
    } else {
        emptyArray()
    }
    
    private val ALL_PERMISSIONS = REQUIRED_PERMISSIONS + CONDITIONAL_PERMISSIONS
    
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        Log.i(TAG, "=== CamCtrl2 Simple Test Starting ===")
        
        try {
            binding = ActivityMainBinding.inflate(layoutInflater)
            setContentView(binding.root)
            
            Log.i(TAG, "Layout inflated successfully")
            
            binding.statusText.text = "Simple test mode - Checking permissions..."
            
            if (allPermissionsGranted()) {
                Log.i(TAG, "All permissions granted")
                initializeSimpleTest()
            } else {
                Log.i(TAG, "Requesting permissions")
                ActivityCompat.requestPermissions(
                    this, ALL_PERMISSIONS, PERMISSIONS_REQUEST_CODE
                )
            }
            
        } catch (e: Exception) {
            Log.e(TAG, "Error in onCreate: ${e.message}", e)
            Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }
    
    private fun initializeSimpleTest() {
        Log.i(TAG, "=== Starting Simple Initialization Test ===")
        
        try {
            // Test 1: Basic UI update
            binding.statusText.text = "Testing basic components..."
            Log.i(TAG, "✓ UI update works")
            
            // Test 2: Try to create DeviceCapabilities
            val deviceCaps = com.example.camctrl.state.DeviceCapabilities(this)
            Log.i(TAG, "✓ DeviceCapabilities created")
            
            // Test 3: Try capability discovery
            val caps = deviceCaps.discover()
            Log.i(TAG, "✓ Capabilities discovered: $caps")
            
            // Test 4: Create preset manager
            val presetManager = com.example.camctrl.state.PresetManager(deviceCaps)
            Log.i(TAG, "✓ PresetManager created")
            
            val presets = presetManager.getAvailablePresets()
            Log.i(TAG, "✓ Available presets: ${presets.size}")
            
            // Test 5: Create camera state
            val cameraState = com.example.camctrl.state.CameraState()
            Log.i(TAG, "✓ CameraState created")
            
            // Success!
            binding.statusText.text = "✓ All basic components working! Ready for servers..."
            Log.i(TAG, "=== Basic initialization test PASSED ===")
            
            // Test 6: Try WebSocket servers
            testWebSocketServers()
            
        } catch (e: Exception) {
            Log.e(TAG, "Simple test failed: ${e.message}", e)
            binding.statusText.text = "Test failed: ${e.message}"
            Toast.makeText(this, "Test failed: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }
    
    private fun testWebSocketServers() {
        Log.i(TAG, "=== Testing WebSocket Servers ===")
        
        try {
            // Test control server creation
            val deviceCaps = com.example.camctrl.state.DeviceCapabilities(this)
            val presetManager = com.example.camctrl.state.PresetManager(deviceCaps)
            val cameraState = com.example.camctrl.state.CameraState()
            
            val controlServer = com.example.camctrl.stream.ControlWsServer(8080, deviceCaps, presetManager, cameraState)
            Log.i(TAG, "✓ ControlWsServer created")
            
            // Try to start it
            controlServer.start()
            Log.i(TAG, "✓ ControlWsServer started on port 8080")
            
            // Test preview server
            val previewServer = com.example.camctrl.stream.PreviewWsServer(8081)
            Log.i(TAG, "✓ PreviewWsServer created")
            
            previewServer.start()
            Log.i(TAG, "✓ PreviewWsServer started on port 8081")
            
            binding.statusText.text = "✓ Servers running! Control: 8080, Preview: 8081"
            Log.i(TAG, "=== WebSocket servers test PASSED ===")
            
        } catch (e: Exception) {
            Log.e(TAG, "WebSocket server test failed: ${e.message}", e)
            binding.statusText.text = "Server test failed: ${e.message}"
        }
    }
    
    private fun allPermissionsGranted(): Boolean {
        Log.i(TAG, "Checking permissions. ALL_PERMISSIONS = ${ALL_PERMISSIONS.toList()}")
        
        val results = ALL_PERMISSIONS.map { permission ->
            val granted = ContextCompat.checkSelfPermission(baseContext, permission) == PackageManager.PERMISSION_GRANTED
            Log.i(TAG, "Permission $permission: $granted")
            permission to granted
        }
        
        val allGranted = results.all { it.second }
        Log.i(TAG, "All permissions granted: $allGranted")
        return allGranted
    }
    
    override fun onRequestPermissionsResult(
        requestCode: Int, permissions: Array<String>, grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == PERMISSIONS_REQUEST_CODE) {
            if (allPermissionsGranted()) {
                initializeSimpleTest()
            } else {
                Toast.makeText(this, "Permissions not granted by the user.", Toast.LENGTH_SHORT).show()
                finish()
            }
        }
    }
}
