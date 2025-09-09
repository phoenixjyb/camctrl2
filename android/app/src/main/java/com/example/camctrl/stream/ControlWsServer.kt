package com.example.camctrl.stream

import android.util.Log
import org.java_websocket.WebSocket
import org.java_websocket.handshake.ClientHandshake
import org.java_websocket.server.WebSocketServer
import org.json.JSONObject
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap
import com.example.camctrl.state.*

/**
 * ControlWsServer handles the /control WebSocket endpoint for JSON command/control messages.
 * 
 * This server processes camera control commands from the web interface and sends
 * status updates back to connected clients. It uses the standardized JSON protocol
 * with message type routing via the "t" field.
 */
class ControlWsServer(
    port: Int,
    private val deviceCapabilities: DeviceCapabilities,
    private val presetManager: PresetManager,
    private val cameraState: CameraState
) : WebSocketServer(InetSocketAddress(port)) {
    
    private val TAG = "ControlWsServer"
    
    // Connected clients for broadcast messaging
    private val clients = ConcurrentHashMap<WebSocket, String>()
    
    // Message handler for camera operations (injected dependency)
    var messageHandler: ControlMessageHandler? = null
    
    interface ControlMessageHandler {
        fun handleSetPreset(presetId: String): Boolean
        fun handleStartStream(): Boolean
        fun handleStopStream(): Boolean
        fun handleSetZoom(zoom: Float): Boolean
        fun handleSetFocus(mode: String, distance: Float?): Boolean
        fun handleSetExposure(mode: String, compensation: Float?): Boolean
        fun handleSetWhiteBalance(mode: String): Boolean
        fun handleSwitchCamera(cameraId: Int): Boolean
        fun handleSetStabilization(ois: Boolean, eis: Boolean): Boolean
    }
    
    override fun onOpen(conn: WebSocket, handshake: ClientHandshake) {
        val clientInfo = "${conn.remoteSocketAddress} [${handshake.resourceDescriptor}]"
        clients[conn] = clientInfo
        Log.i(TAG, "Control client connected: $clientInfo")
        
        // Send initial state and capabilities to new client
        sendInitialData(conn)
    }
    
    override fun onClose(conn: WebSocket, code: Int, reason: String, remote: Boolean) {
        val clientInfo = clients.remove(conn)
        Log.i(TAG, "Control client disconnected: $clientInfo (code: $code, reason: $reason)")
    }
    
    override fun onMessage(conn: WebSocket, message: String) {
        try {
            val json = JSONObject(message)
            
            if (!JsonProtocol.isValidMessage(json)) {
                sendError(conn, "Invalid message format - missing 't' field")
                return
            }
            
            val messageType = JsonProtocol.getMessageType(json)
            Log.d(TAG, "Received message: $messageType")
            
            handleMessage(conn, messageType!!, json)
            
        } catch (e: Exception) {
            Log.e(TAG, "Error processing message: ${e.message}")
            sendError(conn, "Message processing error: ${e.message}")
        }
    }
    
    override fun onError(conn: WebSocket?, ex: Exception) {
        Log.e(TAG, "WebSocket error: ${ex.message}", ex)
    }
    
    override fun onStart() {
        Log.i(TAG, "Control WebSocket server started on port ${port}")
    }
    
    /**
     * Handle incoming JSON message based on type
     */
    private fun handleMessage(conn: WebSocket, messageType: String, json: JSONObject) {
        when (messageType) {
            JsonProtocol.MessageTypes.GET_CAPABILITIES -> {
                val caps = deviceCapabilities.getCapabilities()
                val response = JsonProtocol.buildCapabilities(caps)
                sendMessage(conn, response)
            }
            
            JsonProtocol.MessageTypes.GET_PRESETS -> {
                val presets = presetManager.getPresetsJson()
                val response = JsonProtocol.buildPresets(presets)
                sendMessage(conn, response)
            }
            
            JsonProtocol.MessageTypes.GET_STATE -> {
                val state = cameraState.toJson()
                val response = JsonProtocol.buildStateUpdate(state)
                sendMessage(conn, response)
            }
            
            JsonProtocol.MessageTypes.SET_PRESET -> {
                val presetId = JsonProtocol.parseSetPreset(json)
                if (presetId != null) {
                    val success = messageHandler?.handleSetPreset(presetId) ?: false
                    if (success) {
                        sendAck(conn, messageType)
                        broadcastStateUpdate()
                    } else {
                        sendError(conn, "Failed to set preset: $presetId")
                    }
                } else {
                    sendError(conn, "Invalid preset ID")
                }
            }
            
            JsonProtocol.MessageTypes.START_STREAM -> {
                val success = messageHandler?.handleStartStream() ?: false
                if (success) {
                    sendAck(conn, messageType)
                    broadcastStateUpdate()
                } else {
                    sendError(conn, "Failed to start stream")
                }
            }
            
            JsonProtocol.MessageTypes.STOP_STREAM -> {
                val success = messageHandler?.handleStopStream() ?: false
                if (success) {
                    sendAck(conn, messageType)
                    broadcastStateUpdate()
                } else {
                    sendError(conn, "Failed to stop stream")
                }
            }
            
            JsonProtocol.MessageTypes.SET_ZOOM -> {
                val zoom = JsonProtocol.parseSetZoom(json)
                if (zoom != null) {
                    val success = messageHandler?.handleSetZoom(zoom) ?: false
                    if (success) {
                        sendAck(conn, messageType)
                    } else {
                        sendError(conn, "Failed to set zoom: $zoom")
                    }
                } else {
                    sendError(conn, "Invalid zoom value")
                }
            }
            
            JsonProtocol.MessageTypes.SET_FOCUS -> {
                val (mode, distance) = JsonProtocol.parseSetFocus(json)
                if (mode != null) {
                    val success = messageHandler?.handleSetFocus(mode, distance) ?: false
                    if (success) {
                        sendAck(conn, messageType)
                    } else {
                        sendError(conn, "Failed to set focus: $mode")
                    }
                } else {
                    sendError(conn, "Invalid focus mode")
                }
            }
            
            JsonProtocol.MessageTypes.SET_EXPOSURE -> {
                val (mode, compensation) = JsonProtocol.parseSetExposure(json)
                if (mode != null) {
                    val success = messageHandler?.handleSetExposure(mode, compensation) ?: false
                    if (success) {
                        sendAck(conn, messageType)
                    } else {
                        sendError(conn, "Failed to set exposure: $mode")
                    }
                } else {
                    sendError(conn, "Invalid exposure mode")
                }
            }
            
            JsonProtocol.MessageTypes.SET_WHITE_BALANCE -> {
                val mode = JsonProtocol.parseSetWhiteBalance(json)
                if (mode != null) {
                    val success = messageHandler?.handleSetWhiteBalance(mode) ?: false
                    if (success) {
                        sendAck(conn, messageType)
                    } else {
                        sendError(conn, "Failed to set white balance: $mode")
                    }
                } else {
                    sendError(conn, "Invalid white balance mode")
                }
            }
            
            JsonProtocol.MessageTypes.SWITCH_CAMERA -> {
                val cameraId = JsonProtocol.parseSwitchCamera(json)
                if (cameraId != null) {
                    val success = messageHandler?.handleSwitchCamera(cameraId) ?: false
                    if (success) {
                        sendAck(conn, messageType)
                        broadcastStateUpdate()
                    } else {
                        sendError(conn, "Failed to switch camera: $cameraId")
                    }
                } else {
                    sendError(conn, "Invalid camera ID")
                }
            }
            
            JsonProtocol.MessageTypes.SET_STABILIZATION -> {
                val (ois, eis) = JsonProtocol.parseSetStabilization(json)
                if (ois != null || eis != null) {
                    val success = messageHandler?.handleSetStabilization(ois ?: false, eis ?: false) ?: false
                    if (success) {
                        sendAck(conn, messageType)
                    } else {
                        sendError(conn, "Failed to set stabilization")
                    }
                } else {
                    sendError(conn, "Invalid stabilization settings")
                }
            }
            
            else -> {
                Log.w(TAG, "Unknown message type: $messageType")
                sendError(conn, "Unknown message type: $messageType")
            }
        }
    }
    
    /**
     * Send initial data to newly connected client
     */
    private fun sendInitialData(conn: WebSocket) {
        try {
            // Send capabilities
            val caps = deviceCapabilities.getCapabilities()
            sendMessage(conn, JsonProtocol.buildCapabilities(caps))
            
            // Send available presets
            val presets = presetManager.getPresetsJson()
            sendMessage(conn, JsonProtocol.buildPresets(presets))
            
            // Send current state
            val state = cameraState.toJson()
            sendMessage(conn, JsonProtocol.buildStateUpdate(state))
            
        } catch (e: Exception) {
            Log.e(TAG, "Error sending initial data: ${e.message}")
        }
    }
    
    /**
     * Send JSON message to specific client
     */
    private fun sendMessage(conn: WebSocket, json: JSONObject) {
        try {
            conn.send(json.toString())
        } catch (e: Exception) {
            Log.e(TAG, "Error sending message to client: ${e.message}")
        }
    }
    
    /**
     * Send error message to client
     */
    private fun sendError(conn: WebSocket, message: String) {
        val error = JsonProtocol.buildError(message)
        sendMessage(conn, error)
    }
    
    /**
     * Send acknowledgment to client
     */
    private fun sendAck(conn: WebSocket, originalType: String) {
        val ack = JsonProtocol.buildAck(originalType)
        sendMessage(conn, ack)
    }
    
    /**
     * Broadcast state update to all connected clients
     */
    fun broadcastStateUpdate() {
        try {
            val state = cameraState.toJson()
            val message = JsonProtocol.buildStateUpdate(state)
            broadcastMessage(message)
        } catch (e: Exception) {
            Log.e(TAG, "Error broadcasting state update: ${e.message}")
        }
    }
    
    /**
     * Broadcast stream status to all connected clients
     */
    fun broadcastStreamStatus(streaming: Boolean, endpoint: String? = null) {
        try {
            val message = JsonProtocol.buildStreamStatus(streaming, endpoint)
            broadcastMessage(message)
        } catch (e: Exception) {
            Log.e(TAG, "Error broadcasting stream status: ${e.message}")
        }
    }
    
    /**
     * Broadcast telemetry data to all connected clients
     */
    fun broadcastTelemetry(data: JSONObject) {
        try {
            val message = JsonProtocol.buildTelemetry(data)
            broadcastMessage(message)
        } catch (e: Exception) {
            Log.e(TAG, "Error broadcasting telemetry: ${e.message}")
        }
    }
    
    /**
     * Broadcast JSON message to all connected clients
     */
    private fun broadcastMessage(json: JSONObject) {
        val message = json.toString()
        val disconnected = mutableListOf<WebSocket>()
        
        clients.keys.forEach { conn ->
            try {
                if (conn.isOpen) {
                    conn.send(message)
                } else {
                    disconnected.add(conn)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Error sending to client, removing: ${e.message}")
                disconnected.add(conn)
            }
        }
        
        // Clean up disconnected clients
        disconnected.forEach { clients.remove(it) }
    }
    
    /**
     * Get number of connected clients
     */
    fun getClientCount(): Int = clients.size
}
