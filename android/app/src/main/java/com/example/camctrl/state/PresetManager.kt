package com.example.camctrl.state

import android.util.Log
import android.util.Size
import org.json.JSONArray
import org.json.JSONObject

/**
 * PresetManager manages camera presets based on device capabilities.
 * 
 * This class creates device-appropriate presets by filtering the full preset list
 * against the discovered capabilities. For example, P4K60 is only available on
 * Samsung Galaxy S23/S24 with LEVEL_3 hardware support.
 */
class PresetManager(private val deviceCapabilities: DeviceCapabilities) {
    private val TAG = "PresetManager"
    
    // Full preset definitions (before device filtering)
    private val allPresets = listOf(
        Preset("P4K60", "4K@60fps", Size(3840, 2160), 60, 
               requiredLevel = "LEVEL_3", requiredDevices = listOf("SM-S911", "SM-S918", "SM-S921", "SM-S926", "SM-S928")),
        Preset("P4K30", "4K@30fps", Size(3840, 2160), 30, 
               requiredLevel = "FULL"),
        Preset("P1080p60", "1080p@60fps", Size(1920, 1080), 60,
               requiredLevel = "FULL"),
        Preset("P1080p30", "1080p@30fps", Size(1920, 1080), 30,
               requiredLevel = "LIMITED"),
        Preset("P720p30", "720p@30fps", Size(1280, 720), 30,
               requiredLevel = "LEGACY")
    )
    
    private var availablePresets: List<Preset>? = null
    
    /**
     * Get presets available on this device
     */
    fun getAvailablePresets(): List<Preset> {
        if (availablePresets != null) {
            return availablePresets!!
        }
        
        val caps = deviceCapabilities.getCapabilities()
        val device = caps.optString("device", "")
        val cameras = caps.optJSONArray("cameras")
        
        // Find main back camera capabilities
        val mainCamera = findMainBackCamera(cameras)
        if (mainCamera == null) {
            Log.w(TAG, "No main back camera found, using basic presets")
            availablePresets = listOf(allPresets.last()) // Just 720p30
            return availablePresets!!
        }
        
        val level = mainCamera.optString("level", "LEGACY")
        val availableSizes = parseAvailableSizes(mainCamera.optJSONArray("sizes"))
        val availableFps = parseAvailableFps(mainCamera.optJSONArray("fps"))
        
        // Filter presets based on device capabilities
        val filtered = mutableListOf<Preset>()
        
        for (preset in allPresets) {
            if (isPresetSupported(preset, device, level, availableSizes, availableFps)) {
                filtered.add(preset)
                Log.d(TAG, "Preset ${preset.id} is supported")
            } else {
                Log.d(TAG, "Preset ${preset.id} is NOT supported - level: $level, device: $device")
            }
        }
        
        availablePresets = filtered
        Log.i(TAG, "Available presets: ${filtered.map { it.id }}")
        return availablePresets!!
    }
    
    /**
     * Get preset by ID
     */
    fun getPreset(presetId: String): Preset? {
        return getAvailablePresets().find { it.id == presetId }
    }
    
    /**
     * Get presets as JSON array for web interface
     */
    fun getPresetsJson(): JSONArray {
        val array = JSONArray()
        getAvailablePresets().forEach { preset ->
            val obj = JSONObject()
            obj.put("id", preset.id)
            obj.put("name", preset.name)
            obj.put("width", preset.size.width)
            obj.put("height", preset.size.height)
            obj.put("fps", preset.fps)
            array.put(obj)
        }
        return array
    }
    
    /**
     * Get default preset (highest quality available)
     */
    fun getDefaultPreset(): Preset? {
        val available = getAvailablePresets()
        return available.firstOrNull() // Presets are ordered by quality
    }
    
    /**
     * Check if a preset is supported on this device
     */
    private fun isPresetSupported(
        preset: Preset,
        device: String,
        level: String,
        availableSizes: Set<Size>,
        availableFps: Set<Int>
    ): Boolean {
        // Check hardware level requirement
        if (!isLevelSupported(preset.requiredLevel, level)) {
            return false
        }
        
        // Check device requirement (for Samsung-specific presets)
        if (preset.requiredDevices.isNotEmpty()) {
            val deviceSupported = preset.requiredDevices.any { device.contains(it) }
            if (!deviceSupported) {
                return false
            }
        }
        
        // Check size availability
        if (!availableSizes.contains(preset.size)) {
            return false
        }
        
        // Check FPS availability
        if (!availableFps.contains(preset.fps)) {
            return false
        }
        
        return true
    }
    
    /**
     * Check if device hardware level meets requirement
     */
    private fun isLevelSupported(required: String, actual: String): Boolean {
        val levels = mapOf(
            "LEGACY" to 0,
            "LIMITED" to 1,
            "FULL" to 2,
            "LEVEL_3" to 3
        )
        
        val requiredLevel = levels[required] ?: 0
        val actualLevel = levels[actual] ?: 0
        
        return actualLevel >= requiredLevel
    }
    
    /**
     * Parse available sizes from camera info
     */
    private fun parseAvailableSizes(sizesArray: JSONArray?): Set<Size> {
        val sizes = mutableSetOf<Size>()
        
        if (sizesArray != null) {
            for (i in 0 until sizesArray.length()) {
                val sizeStr = sizesArray.optString(i)
                val parts = sizeStr.split("x")
                if (parts.size == 2) {
                    try {
                        val width = parts[0].toInt()
                        val height = parts[1].toInt()
                        sizes.add(Size(width, height))
                    } catch (e: NumberFormatException) {
                        Log.w(TAG, "Invalid size format: $sizeStr")
                    }
                }
            }
        }
        
        return sizes
    }
    
    /**
     * Parse available FPS from camera info
     */
    private fun parseAvailableFps(fpsArray: JSONArray?): Set<Int> {
        val fps = mutableSetOf<Int>()
        
        if (fpsArray != null) {
            for (i in 0 until fpsArray.length()) {
                fps.add(fpsArray.optInt(i))
            }
        }
        
        return fps
    }
    
    /**
     * Find main back camera from cameras array
     */
    private fun findMainBackCamera(cameras: JSONArray?): JSONObject? {
        if (cameras == null) return null
        
        // Look for back-facing camera with highest capability level
        var best: JSONObject? = null
        var bestLevel = -1
        
        for (i in 0 until cameras.length()) {
            val camera = cameras.optJSONObject(i)
            if (camera?.optString("facing") == "BACK") {
                val level = camera.optString("level", "LEGACY")
                val levelValue = when(level) {
                    "LEVEL_3" -> 3
                    "FULL" -> 2 
                    "LIMITED" -> 1
                    else -> 0
                }
                
                if (levelValue > bestLevel) {
                    best = camera
                    bestLevel = levelValue
                }
            }
        }
        
        return best
    }
}

/**
 * Data class representing a camera preset
 */
data class Preset(
    val id: String,
    val name: String,
    val size: Size,
    val fps: Int,
    val requiredLevel: String = "LEGACY",
    val requiredDevices: List<String> = emptyList()
)
