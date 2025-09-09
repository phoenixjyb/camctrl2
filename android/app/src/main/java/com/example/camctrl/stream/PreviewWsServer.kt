package com.example.camctrl.stream

import android.util.Log
import org.java_websocket.WebSocket
import org.java_websocket.handshake.ClientHandshake
import org.java_websocket.server.WebSocketServer
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * PreviewWsServer handles the /preview WebSocket endpoint for binary H.264 streaming.
 * 
 * This server receives H.264 NAL units from the MediaCodec encoder and streams
 * them as binary WebSocket messages to connected clients (primarily the Mac web viewer).
 * 
 * Optimized for low-latency streaming with minimal protocol overhead.
 */
class PreviewWsServer(port: Int) : WebSocketServer(InetSocketAddress(port)) {
    
    private val TAG = "PreviewWsServer"
    
    // Connected clients for streaming
    private val clients = ConcurrentHashMap<WebSocket, ClientInfo>()
    
    // Streaming statistics
    private val bytesSent = AtomicLong(0)
    private val framesSent = AtomicLong(0)
    private var lastStatsTime = System.currentTimeMillis()
    
    // Latest SPS/PPS for new clients
    private var latestSps: ByteBuffer? = null
    private var latestPps: ByteBuffer? = null
    
    data class ClientInfo(
        val address: String,
        val connectTime: Long,
        var bytesSent: Long = 0,
        var framesSent: Long = 0
    )
    
    override fun onOpen(conn: WebSocket, handshake: ClientHandshake) {
        val clientInfo = ClientInfo(
            address = conn.remoteSocketAddress.toString(),
            connectTime = System.currentTimeMillis()
        )
        clients[conn] = clientInfo
        
        Log.i(TAG, "Preview client connected: ${clientInfo.address}")
        
        // Send latest codec config (SPS/PPS) to new client if available
        sendCodecConfigToClient(conn)
    }
    
    override fun onClose(conn: WebSocket, code: Int, reason: String, remote: Boolean) {
        val clientInfo = clients.remove(conn)
        if (clientInfo != null) {
            val duration = (System.currentTimeMillis() - clientInfo.connectTime) / 1000
            Log.i(TAG, "Preview client disconnected: ${clientInfo.address} " +
                      "(${clientInfo.framesSent} frames, ${clientInfo.bytesSent} bytes, ${duration}s)")
        }
    }
    
    override fun onMessage(conn: WebSocket, message: String) {
        // Preview endpoint only sends data, doesn't receive text messages
        Log.w(TAG, "Received unexpected text message from ${conn.remoteSocketAddress}")
    }
    
    override fun onMessage(conn: WebSocket, bytes: ByteBuffer) {
        // Preview endpoint doesn't expect binary messages from clients
        Log.w(TAG, "Received unexpected binary message from ${conn.remoteSocketAddress}")
    }
    
    override fun onError(conn: WebSocket?, ex: Exception) {
        val address = conn?.remoteSocketAddress?.toString() ?: "unknown"
        Log.e(TAG, "WebSocket error from $address: ${ex.message}", ex)
    }
    
    override fun onStart() {
        Log.i(TAG, "Preview WebSocket server started on port ${port}")
    }
    
    /**
     * Stream H.264 NAL unit to all connected clients
     */
    fun streamNalUnit(nalData: ByteBuffer, isKeyFrame: Boolean = false) {
        if (clients.isEmpty()) {
            return // No clients connected, skip streaming
        }
        
        val data = ByteArray(nalData.remaining())
        nalData.get(data)
        nalData.rewind() // Reset for potential reuse
        
        // Check if this is SPS or PPS (codec config)
        if (data.isNotEmpty()) {
            val nalType = data[0].toInt() and 0x1F
            when (nalType) {
                7 -> { // SPS
                    latestSps = ByteBuffer.wrap(data.clone())
                    Log.d(TAG, "Updated SPS (${data.size} bytes)")
                }
                8 -> { // PPS  
                    latestPps = ByteBuffer.wrap(data.clone())
                    Log.d(TAG, "Updated PPS (${data.size} bytes)")
                }
            }
        }
        
        // Stream to all connected clients
        val disconnected = mutableListOf<WebSocket>()
        
        clients.forEach { (conn, clientInfo) ->
            try {
                if (conn.isOpen) {
                    conn.send(data)
                    
                    // Update client statistics
                    clientInfo.bytesSent += data.size
                    clientInfo.framesSent++
                    
                } else {
                    disconnected.add(conn)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Error sending to client ${clientInfo.address}: ${e.message}")
                disconnected.add(conn)
            }
        }
        
        // Clean up disconnected clients
        disconnected.forEach { clients.remove(it) }
        
        // Update global statistics
        bytesSent.addAndGet(data.size.toLong())
        framesSent.incrementAndGet()
        
        // Log statistics periodically
        if (isKeyFrame) {
            logStatistics()
        }
    }
    
    /**
     * Send latest codec configuration (SPS/PPS) to a specific client
     */
    private fun sendCodecConfigToClient(conn: WebSocket) {
        try {
            // Send SPS first
            latestSps?.let { sps ->
                val spsData = ByteArray(sps.remaining())
                sps.get(spsData)
                sps.rewind()
                conn.send(spsData)
                Log.d(TAG, "Sent SPS to new client (${spsData.size} bytes)")
            }
            
            // Then send PPS
            latestPps?.let { pps ->
                val ppsData = ByteArray(pps.remaining())
                pps.get(ppsData)
                pps.rewind()
                conn.send(ppsData)
                Log.d(TAG, "Sent PPS to new client (${ppsData.size} bytes)")
            }
            
        } catch (e: Exception) {
            Log.e(TAG, "Error sending codec config to client: ${e.message}")
        }
    }
    
    /**
     * Send codec configuration to all connected clients
     */
    fun sendCodecConfigToAll() {
        clients.keys.forEach { conn ->
            sendCodecConfigToClient(conn)
        }
    }
    
    /**
     * Get streaming statistics
     */
    fun getStatistics(): Map<String, Any> {
        val currentTime = System.currentTimeMillis()
        val duration = (currentTime - lastStatsTime) / 1000.0
        
        return mapOf(
            "connectedClients" to clients.size,
            "totalBytesSent" to bytesSent.get(),
            "totalFramesSent" to framesSent.get(),
            "avgBytesPerSecond" to if (duration > 0) bytesSent.get() / duration else 0.0,
            "avgFramesPerSecond" to if (duration > 0) framesSent.get() / duration else 0.0,
            "clients" to clients.values.map { clientInfo ->
                mapOf(
                    "address" to clientInfo.address,
                    "connectTime" to clientInfo.connectTime,
                    "bytesSent" to clientInfo.bytesSent,
                    "framesSent" to clientInfo.framesSent
                )
            }
        )
    }
    
    /**
     * Reset statistics counters
     */
    fun resetStatistics() {
        bytesSent.set(0)
        framesSent.set(0)
        lastStatsTime = System.currentTimeMillis()
        
        clients.values.forEach { clientInfo ->
            clientInfo.bytesSent = 0
            clientInfo.framesSent = 0
        }
    }
    
    /**
     * Log periodic statistics
     */
    private fun logStatistics() {
        val currentTime = System.currentTimeMillis()
        val duration = currentTime - lastStatsTime
        
        // Log every 30 seconds
        if (duration > 30000) {
            val stats = getStatistics()
            Log.i(TAG, "Streaming stats: " +
                      "${stats["connectedClients"]} clients, " +
                      "${stats["totalFramesSent"]} frames, " +
                      "${stats["totalBytesSent"]} bytes, " +
                      "%.1f fps, %.1f KB/s".format(
                          stats["avgFramesPerSecond"], 
                          (stats["avgBytesPerSecond"] as Double) / 1024
                      ))
            lastStatsTime = currentTime
        }
    }
    
    /**
     * Check if any clients are connected
     */
    fun hasConnectedClients(): Boolean = clients.isNotEmpty()
    
    /**
     * Get number of connected clients
     */
    fun getClientCount(): Int = clients.size
    
    /**
     * Disconnect all clients (for shutdown)
     */
    fun disconnectAllClients() {
        clients.keys.forEach { conn ->
            try {
                conn.close()
            } catch (e: Exception) {
                Log.w(TAG, "Error disconnecting client: ${e.message}")
            }
        }
        clients.clear()
    }
}
