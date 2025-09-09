package com.example.camctrl.state

import org.json.JSONObject
import org.json.JSONArray

/**
 * JsonProtocol defines the standardized JSON message format for camera control.
 * 
 * All messages use the format: { "t": "message_type", ...data }
 * The "t" field identifies the message type for routing and handling.
 */
object JsonProtocol {
    
    // Message Types
    object MessageTypes {
        // Client → Server (Control)
        const val GET_CAPABILITIES = "getCaps"
        const val GET_PRESETS = "getPresets"
        const val SET_PRESET = "setPreset"
        const val START_STREAM = "startStream"
        const val STOP_STREAM = "stopStream"
        const val GET_STATE = "getState"
        const val SET_ZOOM = "setZoom"
        const val SET_FOCUS = "setFocus"
        const val SET_EXPOSURE = "setExposure"
        const val SET_WHITE_BALANCE = "setWB"
        const val SWITCH_CAMERA = "switchCamera"
        const val SET_STABILIZATION = "setStab"
        
        // Server → Client (Status/Response)
        const val CAPABILITIES = "caps"
        const val PRESETS = "presets"
        const val STATE_UPDATE = "state"
        const val STREAM_STATUS = "streamStatus"
        const val ERROR = "error"
        const val ACK = "ack"
        
        // Bidirectional (Telemetry)
        const val TELEMETRY = "telem"
    }
    
    // --- MESSAGE BUILDERS ---
    
    /**
     * Build GET_CAPABILITIES request
     */
    fun buildGetCapabilities(): JSONObject {
        return JSONObject().put("t", MessageTypes.GET_CAPABILITIES)
    }
    
    /**
     * Build CAPABILITIES response
     */
    fun buildCapabilities(capabilities: JSONObject): JSONObject {
        return JSONObject()
            .put("t", MessageTypes.CAPABILITIES)
            .put("caps", capabilities)
    }
    
    /**
     * Build GET_PRESETS request
     */
    fun buildGetPresets(): JSONObject {
        return JSONObject().put("t", MessageTypes.GET_PRESETS)
    }
    
    /**
     * Build PRESETS response
     */
    fun buildPresets(presets: JSONArray): JSONObject {
        return JSONObject()
            .put("t", MessageTypes.PRESETS)
            .put("presets", presets)
    }
    
    /**
     * Build SET_PRESET request
     */
    fun buildSetPreset(presetId: String): JSONObject {
        return JSONObject()
            .put("t", MessageTypes.SET_PRESET)
            .put("preset", presetId)
    }
    
    /**
     * Build START_STREAM request
     */
    fun buildStartStream(): JSONObject {
        return JSONObject().put("t", MessageTypes.START_STREAM)
    }
    
    /**
     * Build STOP_STREAM request
     */
    fun buildStopStream(): JSONObject {
        return JSONObject().put("t", MessageTypes.STOP_STREAM)
    }
    
    /**
     * Build GET_STATE request
     */
    fun buildGetState(): JSONObject {
        return JSONObject().put("t", MessageTypes.GET_STATE)
    }
    
    /**
     * Build STATE_UPDATE response
     */
    fun buildStateUpdate(state: JSONObject): JSONObject {
        return JSONObject()
            .put("t", MessageTypes.STATE_UPDATE)
            .put("state", state)
    }
    
    /**
     * Build SET_ZOOM request
     */
    fun buildSetZoom(zoom: Float): JSONObject {
        return JSONObject()
            .put("t", MessageTypes.SET_ZOOM)
            .put("zoom", zoom.toDouble())
    }
    
    /**
     * Build SET_FOCUS request
     */
    fun buildSetFocus(mode: String, distance: Float? = null): JSONObject {
        val msg = JSONObject()
            .put("t", MessageTypes.SET_FOCUS)
            .put("mode", mode)
        
        if (distance != null) {
            msg.put("distance", distance.toDouble())
        }
        
        return msg
    }
    
    /**
     * Build SET_EXPOSURE request
     */
    fun buildSetExposure(mode: String, compensation: Float? = null): JSONObject {
        val msg = JSONObject()
            .put("t", MessageTypes.SET_EXPOSURE)
            .put("mode", mode)
            
        if (compensation != null) {
            msg.put("compensation", compensation.toDouble())
        }
        
        return msg
    }
    
    /**
     * Build SET_WHITE_BALANCE request
     */
    fun buildSetWhiteBalance(mode: String): JSONObject {
        return JSONObject()
            .put("t", MessageTypes.SET_WHITE_BALANCE)
            .put("mode", mode)
    }
    
    /**
     * Build SWITCH_CAMERA request
     */
    fun buildSwitchCamera(cameraId: Int): JSONObject {
        return JSONObject()
            .put("t", MessageTypes.SWITCH_CAMERA)
            .put("cameraId", cameraId)
    }
    
    /**
     * Build SET_STABILIZATION request
     */
    fun buildSetStabilization(ois: Boolean, eis: Boolean): JSONObject {
        return JSONObject()
            .put("t", MessageTypes.SET_STABILIZATION)  
            .put("ois", ois)
            .put("eis", eis)
    }
    
    /**
     * Build STREAM_STATUS response
     */
    fun buildStreamStatus(streaming: Boolean, endpoint: String? = null): JSONObject {
        val msg = JSONObject()
            .put("t", MessageTypes.STREAM_STATUS)
            .put("streaming", streaming)
            
        if (endpoint != null) {
            msg.put("endpoint", endpoint)
        }
        
        return msg
    }
    
    /**
     * Build ERROR response
     */
    fun buildError(message: String, code: Int? = null): JSONObject {
        val msg = JSONObject()
            .put("t", MessageTypes.ERROR)
            .put("message", message)
            
        if (code != null) {
            msg.put("code", code)
        }
        
        return msg
    }
    
    /**
     * Build ACK response
     */
    fun buildAck(originalType: String): JSONObject {
        return JSONObject()
            .put("t", MessageTypes.ACK)
            .put("for", originalType)
    }
    
    /**
     * Build TELEMETRY message
     */
    fun buildTelemetry(data: JSONObject): JSONObject {
        return JSONObject()
            .put("t", MessageTypes.TELEMETRY)
            .put("telem", data)
    }
    
    // --- MESSAGE PARSERS ---
    
    /**
     * Parse message type from JSON
     */
    fun getMessageType(json: JSONObject): String? {
        return json.optString("t", null)
    }
    
    /**
     * Parse SET_PRESET message
     */
    fun parseSetPreset(json: JSONObject): String? {
        return json.optString("preset", null)
    }
    
    /**
     * Parse SET_ZOOM message
     */
    fun parseSetZoom(json: JSONObject): Float? {
        return if (json.has("zoom")) {
            json.getDouble("zoom").toFloat()
        } else null
    }
    
    /**
     * Parse SET_FOCUS message
     */
    fun parseSetFocus(json: JSONObject): Pair<String?, Float?> {
        val mode = json.optString("mode", null)
        val distance = if (json.has("distance")) {
            json.getDouble("distance").toFloat()
        } else null
        
        return Pair(mode, distance)
    }
    
    /**
     * Parse SET_EXPOSURE message
     */
    fun parseSetExposure(json: JSONObject): Pair<String?, Float?> {
        val mode = json.optString("mode", null)
        val compensation = if (json.has("compensation")) {
            json.getDouble("compensation").toFloat()
        } else null
        
        return Pair(mode, compensation)
    }
    
    /**
     * Parse SET_WHITE_BALANCE message
     */
    fun parseSetWhiteBalance(json: JSONObject): String? {
        return json.optString("mode", null)
    }
    
    /**
     * Parse SWITCH_CAMERA message
     */
    fun parseSwitchCamera(json: JSONObject): Int? {
        return if (json.has("cameraId")) {
            json.getInt("cameraId")
        } else null
    }
    
    /**
     * Parse SET_STABILIZATION message
     */
    fun parseSetStabilization(json: JSONObject): Pair<Boolean?, Boolean?> {
        val ois = if (json.has("ois")) json.getBoolean("ois") else null
        val eis = if (json.has("eis")) json.getBoolean("eis") else null
        
        return Pair(ois, eis)
    }
    
    /**
     * Validate message structure
     */
    fun isValidMessage(json: JSONObject): Boolean {
        return json.has("t") && json.optString("t").isNotEmpty()
    }
}
