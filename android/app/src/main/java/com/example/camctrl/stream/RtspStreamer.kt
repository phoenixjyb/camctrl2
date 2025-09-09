package com.example.camctrl.stream

import android.util.Log
import java.io.IOException
import java.net.Socket
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.*

/**
 * RtspStreamer handles RTSP streaming to the Jetson server.
 * 
 * This class implements a basic RTSP client that streams H.264 NAL units
 * to an RTSP server (like MediaMTX running on Jetson Orin). It handles
 * RTSP session setup and RTP packet transmission.
 * 
 * Note: This is a simplified RTSP implementation focused on H.264 streaming.
 */
class RtspStreamer(
    private val serverHost: String,
    private val serverPort: Int = 554,
    private val streamPath: String = "stream"
) {
    private val TAG = "RtspStreamer"
    
    private var socket: Socket? = null
    private var isConnected = AtomicBoolean(false)
    private var isStreaming = AtomicBoolean(false)
    
    // RTSP session parameters
    private var sessionId: String? = null
    private var cseq = 1
    
    // RTP parameters
    private var rtpSocket: Socket? = null
    private var rtpPort = 0
    private var sequenceNumber = 0
    private var timestamp = 0L
    private val ssrc = 0x12345678 // Synchronization source identifier
    
    // Statistics
    private val packetsSent = AtomicLong(0)
    private val bytesSent = AtomicLong(0)
    
    // Coroutine scope for async operations
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    
    /**
     * Connect to RTSP server and establish session
     */
    suspend fun connect(): Boolean = withContext(Dispatchers.IO) {
        try {
            Log.i(TAG, "Connecting to RTSP server: $serverHost:$serverPort")
            
            socket = Socket(serverHost, serverPort)
            isConnected.set(true)
            
            // Send RTSP DESCRIBE request
            if (!sendDescribe()) {
                disconnect()
                return@withContext false
            }
            
            // Send RTSP SETUP request
            if (!sendSetup()) {
                disconnect()
                return@withContext false
            }
            
            // Send RTSP PLAY request
            if (!sendPlay()) {
                disconnect()
                return@withContext false
            }
            
            isStreaming.set(true)
            Log.i(TAG, "RTSP session established successfully")
            return@withContext true
            
        } catch (e: Exception) {
            Log.e(TAG, "Failed to connect to RTSP server: ${e.message}")
            disconnect()
            return@withContext false
        }
    }
    
    /**
     * Disconnect from RTSP server
     */
    fun disconnect() {
        try {
            if (isStreaming.get()) {
                // Send TEARDOWN request
                scope.launch {
                    sendTeardown()
                }
            }
            
            isStreaming.set(false)
            isConnected.set(false)
            
            rtpSocket?.close()
            rtpSocket = null
            
            socket?.close()
            socket = null
            
            Log.i(TAG, "Disconnected from RTSP server")
            
        } catch (e: Exception) {
            Log.e(TAG, "Error during disconnect: ${e.message}")
        }
    }
    
    /**
     * Stream H.264 NAL unit via RTP
     */
    fun streamNalUnit(nalData: ByteBuffer, isKeyFrame: Boolean = false) {
        if (!isStreaming.get() || rtpSocket == null) {
            return
        }
        
        try {
            val data = ByteArray(nalData.remaining())
            nalData.get(data)
            nalData.rewind()
            
            // Create RTP packet for H.264
            val rtpPacket = createRtpPacket(data, isKeyFrame)
            
            // Send RTP packet
            rtpSocket!!.outputStream.write(rtpPacket)
            rtpSocket!!.outputStream.flush()
            
            // Update statistics
            packetsSent.incrementAndGet()
            bytesSent.addAndGet(rtpPacket.size.toLong())
            
            // Update sequence number and timestamp
            sequenceNumber++
            timestamp += 3600 // 90kHz clock, ~40ms at 25fps
            
        } catch (e: Exception) {
            Log.e(TAG, "Error streaming NAL unit: ${e.message}")
            // Connection might be broken, attempt reconnect
            scope.launch {
                if (isConnected.get()) {
                    Log.w(TAG, "Connection lost, attempting reconnect...")
                    disconnect()
                    delay(1000)
                    connect()
                }
            }
        }
    }
    
    /**
     * Send RTSP DESCRIBE request
     */
    private suspend fun sendDescribe(): Boolean = withContext(Dispatchers.IO) {
        try {
            val request = "DESCRIBE rtsp://$serverHost:$serverPort/$streamPath RTSP/1.0\r\n" +
                         "CSeq: ${cseq++}\r\n" +
                         "User-Agent: CamCtrl2-Android\r\n" +
                         "Accept: application/sdp\r\n\r\n"
            
            socket!!.outputStream.write(request.toByteArray())
            socket!!.outputStream.flush()
            
            val response = readRtspResponse()
            return@withContext response.contains("200 OK")
            
        } catch (e: Exception) {
            Log.e(TAG, "DESCRIBE request failed: ${e.message}")
            return@withContext false
        }
    }
    
    /**
     * Send RTSP SETUP request
     */
    private suspend fun sendSetup(): Boolean = withContext(Dispatchers.IO) {
        try {
            // Use UDP transport for RTP
            rtpPort = 50000 + (Math.random() * 10000).toInt()
            
            val request = "SETUP rtsp://$serverHost:$serverPort/$streamPath RTSP/1.0\r\n" +
                         "CSeq: ${cseq++}\r\n" +
                         "User-Agent: CamCtrl2-Android\r\n" +
                         "Transport: RTP/AVP;unicast;client_port=$rtpPort-${rtpPort + 1}\r\n\r\n"
            
            socket!!.outputStream.write(request.toByteArray())
            socket!!.outputStream.flush()
            
            val response = readRtspResponse()
            
            if (response.contains("200 OK")) {
                // Extract session ID
                val sessionMatch = Regex("Session: ([^;\\r\\n]+)").find(response)
                sessionId = sessionMatch?.groupValues?.get(1)
                
                // Create RTP socket
                rtpSocket = Socket(serverHost, rtpPort)
                
                Log.d(TAG, "RTSP SETUP successful, session: $sessionId, RTP port: $rtpPort")
                return@withContext true
            }
            
            return@withContext false
            
        } catch (e: Exception) {
            Log.e(TAG, "SETUP request failed: ${e.message}")
            return@withContext false
        }
    }
    
    /**
     * Send RTSP PLAY request
     */
    private suspend fun sendPlay(): Boolean = withContext(Dispatchers.IO) {
        try {
            val request = "PLAY rtsp://$serverHost:$serverPort/$streamPath RTSP/1.0\r\n" +
                         "CSeq: ${cseq++}\r\n" +
                         "User-Agent: CamCtrl2-Android\r\n" +
                         "Session: $sessionId\r\n\r\n"
            
            socket!!.outputStream.write(request.toByteArray())
            socket!!.outputStream.flush()
            
            val response = readRtspResponse()
            val success = response.contains("200 OK")
            
            if (success) {
                Log.d(TAG, "RTSP PLAY successful, streaming started")
            }
            
            return@withContext success
            
        } catch (e: Exception) {
            Log.e(TAG, "PLAY request failed: ${e.message}")
            return@withContext false
        }
    }
    
    /**
     * Send RTSP TEARDOWN request
     */
    private suspend fun sendTeardown(): Boolean = withContext(Dispatchers.IO) {
        try {
            val request = "TEARDOWN rtsp://$serverHost:$serverPort/$streamPath RTSP/1.0\r\n" +
                         "CSeq: ${cseq++}\r\n" +
                         "User-Agent: CamCtrl2-Android\r\n" +
                         "Session: $sessionId\r\n\r\n"
            
            socket!!.outputStream.write(request.toByteArray())
            socket!!.outputStream.flush()
            
            val response = readRtspResponse()
            return@withContext response.contains("200 OK")
            
        } catch (e: Exception) {
            Log.e(TAG, "TEARDOWN request failed: ${e.message}")
            return@withContext false
        }
    }
    
    /**
     * Read RTSP response from server
     */
    private fun readRtspResponse(): String {
        val buffer = ByteArray(4096)
        val bytesRead = socket!!.inputStream.read(buffer)
        return String(buffer, 0, bytesRead)
    }
    
    /**
     * Create RTP packet for H.264 NAL unit
     */
    private fun createRtpPacket(nalData: ByteArray, isKeyFrame: Boolean): ByteArray {
        // RTP header (12 bytes) + NAL data
        val packetSize = 12 + nalData.size
        val packet = ByteArray(packetSize)
        
        // RTP header
        packet[0] = 0x80.toByte() // Version (2), Padding (0), Extension (0), CC (0)
        packet[1] = (0x60 or if (isKeyFrame) 0x80 else 0x00).toByte() // Marker bit for key frames, PT=96 (H.264)
        
        // Sequence number (big endian)
        packet[2] = (sequenceNumber shr 8).toByte()
        packet[3] = sequenceNumber.toByte()
        
        // Timestamp (big endian)
        packet[4] = (timestamp shr 24).toByte()
        packet[5] = (timestamp shr 16).toByte()
        packet[6] = (timestamp shr 8).toByte()
        packet[7] = timestamp.toByte()
        
        // SSRC (big endian)
        packet[8] = (ssrc shr 24).toByte()
        packet[9] = (ssrc shr 16).toByte()
        packet[10] = (ssrc shr 8).toByte()
        packet[11] = ssrc.toByte()
        
        // NAL data
        System.arraycopy(nalData, 0, packet, 12, nalData.size)
        
        return packet
    }
    
    /**
     * Get streaming statistics
     */
    fun getStatistics(): Map<String, Any> {
        return mapOf(
            "connected" to isConnected.get(),
            "streaming" to isStreaming.get(),
            "server" to "$serverHost:$serverPort",
            "streamPath" to streamPath,
            "sessionId" to (sessionId ?: "none"),
            "rtpPort" to rtpPort,
            "packetsSent" to packetsSent.get(),
            "bytesSent" to bytesSent.get()
        )
    }
    
    /**
     * Check if connected and streaming
     */
    fun isActive(): Boolean = isConnected.get() && isStreaming.get()
}
