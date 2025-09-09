package com.example.camctrl.transport

import android.content.Context
import android.media.MediaCodec
import android.media.MediaFormat
import android.util.Log
import com.example.camctrl.camera.Camera2Controller
import org.java_websocket.WebSocket
import org.java_websocket.handshake.ClientHandshake
import org.java_websocket.server.WebSocketServer
import org.json.JSONObject
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.util.*

/**
 * ControlServer implements a WebSocket server for:
 * - Receiving control commands from clients
 * - Sending telemetry data to clients
 * - Streaming encoded video to clients
 */
class ControlServer(
    port: Int,
    private val context: Context,
    private val camera2Controller: Camera2Controller
) : WebSocketServer(InetSocketAddress(port)) {
    private val TAG = "ControlServer"
    
    // Keep track of connected clients
    private val controlClients = Collections.synchronizedSet(HashSet<WebSocket>())
    private val videoClients = Collections.synchronizedSet(HashSet<WebSocket>())
    
    // Telemetry timer
    private val telemetryTimer = Timer()
    private val TELEMETRY_INTERVAL_MS = 100L // 10Hz
    
    init {
        // Configure WebSocket server
        connectionLostTimeout = 10 // seconds
    }
    
    override fun onStart() {
        Log.d(TAG, "WebSocket server started on port ${address.port}")
        
        // Start telemetry broadcast timer
        telemetryTimer.scheduleAtFixedRate(object : TimerTask() {
            override fun run() {
                broadcastTelemetry()
            }
        }, 0, TELEMETRY_INTERVAL_MS)
    }
    
    override fun onOpen(conn: WebSocket, handshake: ClientHandshake) {
        Log.d(TAG, "New connection from ${conn.remoteSocketAddress}")
        
        // The path determines what type of connection this is
        when (handshake.resourceDescriptor) {
            "/control" -> {
                controlClients.add(conn)
                Log.d(TAG, "Added control client: ${conn.remoteSocketAddress}")
            }
            "/video" -> {
                videoClients.add(conn)
                Log.d(TAG, "Added video client: ${conn.remoteSocketAddress}")
            }
            else -> {
                Log.d(TAG, "Unknown connection type: ${handshake.resourceDescriptor}")
                conn.close()
            }
        }
    }
    
    override fun onClose(conn: WebSocket, code: Int, reason: String, remote: Boolean) {
        Log.d(TAG, "Connection closed: ${conn.remoteSocketAddress}, code: $code, reason: $reason")
        controlClients.remove(conn)
        videoClients.remove(conn)
    }
    
    override fun onMessage(conn: WebSocket, message: String) {
        try {
            Log.d(TAG, "Received message: $message")
            
            // Parse the JSON message
            val json = JSONObject(message)
            val cmd = json.optString("cmd")
            
            // Process commands
            when (cmd) {
                "setZoomRatio" -> {
                    val value = json.optDouble("value", 1.0).toFloat()
                    camera2Controller.setZoomRatio(value)
                }
                "setAeLock" -> {
                    val value = json.optBoolean("value", false)
                    camera2Controller.setAeLock(value)
                }
                "setAwbLock" -> {
                    val value = json.optBoolean("value", false)
                    camera2Controller.setAwbLock(value)
                }
                "setVideoProfile" -> {
                    val width = json.optInt("width", 1920)
                    val height = json.optInt("height", 1080)
                    val fps = json.optInt("fps", 30)
                    val highSpeed = json.optBoolean("highSpeed", false)
                    camera2Controller.setVideoProfile(width, height, fps, highSpeed)
                }
                "switchCamera" -> {
                    val facing = when (json.optString("facing", "back")) {
                        "front" -> 1 // CameraCharacteristics.LENS_FACING_FRONT
                        else -> 0 // CameraCharacteristics.LENS_FACING_BACK
                    }
                    camera2Controller.switchCamera(facing)
                }
                else -> {
                    Log.w(TAG, "Unknown command: $cmd")
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error processing message: ${e.message}")
        }
    }
    
    override fun onMessage(conn: WebSocket, message: ByteBuffer) {
        // Binary messages are not expected
        Log.w(TAG, "Received unexpected binary message from ${conn.remoteSocketAddress}")
    }
    
    override fun onError(conn: WebSocket?, ex: Exception) {
        Log.e(TAG, "WebSocket error: ${ex.message}")
    }
    
    /**
     * Broadcast telemetry data to all control clients
     */
    private fun broadcastTelemetry() {
        if (controlClients.isEmpty()) return
        
        try {
            // Get current telemetry data
            val telemetryData = camera2Controller.getTelemetryData()
            
            // Create JSON message
            val json = JSONObject()
            json.put("telemetry", JSONObject(telemetryData))
            
            // Send to all control clients
            val message = json.toString()
            synchronized(controlClients) {
                for (client in controlClients) {
                    client.send(message)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error broadcasting telemetry: ${e.message}")
        }
    }
    
    /**
     * Send encoded video frame to all video clients
     */
    fun sendVideoFrame(buffer: ByteBuffer, info: MediaCodec.BufferInfo) {
        if (videoClients.isEmpty()) return
        
        // Only send if we have clients
        synchronized(videoClients) {
            for (client in videoClients) {
                // Make a copy since we'll send to multiple clients
                val copy = ByteBuffer.allocate(buffer.remaining())
                copy.put(buffer.duplicate())
                copy.flip()
                
                client.send(copy)
            }
        }
    }
    
    /**
     * Handle codec format change (e.g., send SPS/PPS for H.264)
     */
    fun sendCodecConfig(mediaFormat: MediaFormat) {
        // For a real implementation, extract codec-specific data and send to clients
        // This is important for H.264/HEVC initialization
        Log.d(TAG, "Codec config changed: $mediaFormat")
    }
}
