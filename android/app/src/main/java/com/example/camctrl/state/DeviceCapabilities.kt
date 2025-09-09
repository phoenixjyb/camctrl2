package com.example.camctrl.state

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.util.Log
import android.util.Range
import android.util.Size
import org.json.JSONArray
import org.json.JSONObject

/**
 * DeviceCapabilities discovers and manages device-specific camera capabilities.
 * 
 * This class probes the device's camera system to determine:
 * - Available cameras and their characteristics
 * - Supported resolutions and frame rates
 * - Available white balance, autofocus, and exposure modes
 * - Hardware support levels and features
 */
class DeviceCapabilities(private val context: Context) {
    private val TAG = "DeviceCapabilities"
    
    private val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    
    // Discovered capabilities
    private var capabilities: JSONObject? = null
    
    /**
     * Probe device capabilities and build capabilities JSON
     */
    fun discover(): JSONObject {
        if (capabilities != null) {
            return capabilities!!
        }
        
        try {
            val caps = JSONObject()
            
            // Device information
            caps.put("device", android.os.Build.MODEL)
            caps.put("sdk", android.os.Build.VERSION.SDK_INT)
            
            // Camera information
            val camerasArray = JSONArray()
            for (cameraId in cameraManager.cameraIdList) {
                val cameraInfo = probeCameraCapabilities(cameraId)  
                if (cameraInfo != null) {
                    camerasArray.put(cameraInfo)
                }
            }
            caps.put("cameras", camerasArray)
            
            // Global capabilities (from main back camera if available)
            val mainCamera = getMainBackCamera()
            if (mainCamera != null) {
                val characteristics = cameraManager.getCameraCharacteristics(mainCamera)
                
                // White balance modes
                caps.put("wb", getWhiteBalanceModes(characteristics))
                
                // Autofocus modes  
                caps.put("af", getAutofocusModes(characteristics))
                
                // Auto exposure compensation
                caps.put("aeComp", getExposureCompensationInfo(characteristics))
            }
            
            capabilities = caps
            Log.d(TAG, "Device capabilities discovered: $caps")
            return caps
            
        } catch (e: Exception) {
            Log.e(TAG, "Failed to discover capabilities: ${e.message}")
            return JSONObject().apply {
                put("error", "Failed to discover capabilities")
            }
        }
    }
    
    /**
     * Probe capabilities for a specific camera
     */
    private fun probeCameraCapabilities(cameraId: String): JSONObject? {
        try {
            val characteristics = cameraManager.getCameraCharacteristics(cameraId)
            val cameraInfo = JSONObject()
            
            cameraInfo.put("id", cameraId.toInt())
            
            // Camera facing
            val facing = characteristics.get(CameraCharacteristics.LENS_FACING)
            cameraInfo.put("facing", when(facing) {
                CameraCharacteristics.LENS_FACING_BACK -> "BACK"
                CameraCharacteristics.LENS_FACING_FRONT -> "FRONT"
                else -> "EXTERNAL"
            })
            
            // Hardware support level
            val level = characteristics.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)
            cameraInfo.put("level", when(level) {
                CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY -> "LEGACY"
                CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "LIMITED"
                CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "FULL"
                CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "LEVEL_3"
                else -> "UNKNOWN"
            })
            
            // Available FPS ranges
            val fpsRanges = characteristics.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
            val fpsArray = JSONArray()
            fpsRanges?.forEach { range ->
                // Only include ranges where min == max (fixed fps) or common variable ranges
                if (range.lower == range.upper || isUsefulFpsRange(range)) {
                    fpsArray.put(range.upper)
                }
            }
            cameraInfo.put("fps", fpsArray)
            
            // Available sizes (video sizes specifically)
            val sizeArray = JSONArray()
            val streamMap = characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            streamMap?.getOutputSizes(android.media.MediaRecorder::class.java)?.let { sizes ->
                // Filter to common/useful sizes
                sizes.filter { isUsefulSize(it) }
                    .sortedByDescending { it.width * it.height }
                    .forEach { size ->
                        sizeArray.put("${size.width}x${size.height}")
                    }
            }
            cameraInfo.put("sizes", sizeArray)
            
            return cameraInfo
            
        } catch (e: Exception) {
            Log.w(TAG, "Failed to probe camera $cameraId: ${e.message}")
            return null
        }
    }
    
    /**
     * Get available white balance modes
     */
    private fun getWhiteBalanceModes(characteristics: CameraCharacteristics): JSONArray {
        val wbArray = JSONArray()
        val wbModes = characteristics.get(CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES)
        
        wbModes?.forEach { mode ->
            when (mode) {
                CameraCharacteristics.CONTROL_AWB_MODE_OFF -> wbArray.put("OFF")
                CameraCharacteristics.CONTROL_AWB_MODE_AUTO -> wbArray.put("AUTO")
                CameraCharacteristics.CONTROL_AWB_MODE_DAYLIGHT -> wbArray.put("DAYLIGHT")
                CameraCharacteristics.CONTROL_AWB_MODE_CLOUDY_DAYLIGHT -> wbArray.put("CLOUDY")
                CameraCharacteristics.CONTROL_AWB_MODE_FLUORESCENT -> wbArray.put("FLUORESCENT")
                CameraCharacteristics.CONTROL_AWB_MODE_INCANDESCENT -> wbArray.put("INCANDESCENT")
                // Add other modes as needed
            }
        }
        
        return wbArray
    }
    
    /**
     * Get available autofocus modes
     */
    private fun getAutofocusModes(characteristics: CameraCharacteristics): JSONArray {
        val afArray = JSONArray()
        val afModes = characteristics.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)
        
        afModes?.forEach { mode ->
            when (mode) {
                CameraCharacteristics.CONTROL_AF_MODE_OFF -> afArray.put("OFF")
                CameraCharacteristics.CONTROL_AF_MODE_AUTO -> afArray.put("AUTO")
                CameraCharacteristics.CONTROL_AF_MODE_CONTINUOUS_PICTURE -> afArray.put("CONTINUOUS_PICTURE")
                CameraCharacteristics.CONTROL_AF_MODE_CONTINUOUS_VIDEO -> afArray.put("CONTINUOUS_VIDEO")
                CameraCharacteristics.CONTROL_AF_MODE_MACRO -> afArray.put("MACRO")
            }
        }
        
        return afArray
    }
    
    /**
     * Get exposure compensation information
     */
    private fun getExposureCompensationInfo(characteristics: CameraCharacteristics): JSONObject {
        val aeComp = JSONObject()
        
        val range = characteristics.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)
        val step = characteristics.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP)
        
        if (range != null && step != null) {
            aeComp.put("step", step.toFloat())
            aeComp.put("min", range.lower * step.toFloat())
            aeComp.put("max", range.upper * step.toFloat())
        }
        
        return aeComp
    }
    
    /**
     * Get the main back camera ID (usually camera "0")
     */
    private fun getMainBackCamera(): String? {
        try {
            for (cameraId in cameraManager.cameraIdList) {
                val characteristics = cameraManager.getCameraCharacteristics(cameraId)
                val facing = characteristics.get(CameraCharacteristics.LENS_FACING)
                
                if (facing == CameraCharacteristics.LENS_FACING_BACK) {
                    // Prefer logical multi-camera if available
                    val capabilities = characteristics.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
                    if (capabilities?.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA) == true) {
                        return cameraId
                    }
                    // Otherwise return first back camera found
                    if (cameraId == "0") return cameraId
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error finding main back camera: ${e.message}")
        }
        return null
    }
    
    /**
     * Check if FPS range is useful for our application
     */
    private fun isUsefulFpsRange(range: Range<Int>): Boolean {
        // Include ranges that are commonly used
        val useful = listOf(15, 24, 30, 60)
        return useful.contains(range.upper) || useful.contains(range.lower)
    }
    
    /**
     * Check if size is useful for our application
     */
    private fun isUsefulSize(size: Size): Boolean {
        // Common video resolutions
        val usefulSizes = listOf(
            Size(3840, 2160), // 4K
            Size(2560, 1440), // 1440p
            Size(1920, 1080), // 1080p
            Size(1280, 720),  // 720p
            Size(1088, 1088), // Square
            Size(640, 480)    // VGA
        )
        
        return usefulSizes.contains(size) || 
               size.width >= 1280 && size.height >= 720 // Include other HD+ sizes
    }
    
    /**
     * Get discovered capabilities JSON
     */
    fun getCapabilities(): JSONObject {
        return capabilities ?: discover()
    }
}
