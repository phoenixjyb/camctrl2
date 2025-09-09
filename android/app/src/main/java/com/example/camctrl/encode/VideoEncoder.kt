package com.example.camctrl.encode

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.util.Log
import android.view.Surface
import java.nio.ByteBuffer
import com.example.camctrl.stream.PreviewWsServer
import com.example.camctrl.stream.RtspStreamer

/**
 * VideoEncoder handles H.264 encoding using MediaCodec with dual streaming output.
 * 
 * This class configures the hardware encoder for optimal streaming performance
 * and distributes encoded NAL units to both WebSocket (Mac) and RTSP (Jetson) endpoints.
 */
class VideoEncoder(
    private val width: Int,
    private val height: Int,
    private val fps: Int,
    private val bitrate: Int = 2_000_000 // 2 Mbps default
) {
    private val TAG = "VideoEncoder"
    
    private var encoder: MediaCodec? = null
    private var inputSurface: Surface? = null
    private var isRunning = false
    
    // Streaming endpoints
    private var previewServer: PreviewWsServer? = null
    private var rtspStreamer: RtspStreamer? = null
    
    // Codec configuration tracking
    private var hasSentSps = false
    private var hasSentPps = false
    
    /**
     * Set streaming endpoints
     */
    fun setStreamingEndpoints(previewServer: PreviewWsServer?, rtspStreamer: RtspStreamer?) {
        this.previewServer = previewServer
        this.rtspStreamer = rtspStreamer
        Log.d(TAG, "Streaming endpoints set - Preview: ${previewServer != null}, RTSP: ${rtspStreamer != null}")
    }
    
    /**
     * Initialize and start the encoder
     */
    fun start(): Surface? {
        try {
            Log.i(TAG, "Starting encoder: ${width}x${height} @ ${fps}fps, ${bitrate}bps")
            
            // Create MediaFormat for H.264 encoding
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2) // 2 second keyframe interval
                
                // Use Main profile for better compression
                setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.AVCProfileMain)
                setInteger(MediaFormat.KEY_LEVEL, MediaCodecInfo.CodecProfileLevel.AVCLevel4)
                
                // Encoder optimizations
                setInteger(MediaFormat.KEY_COMPLEXITY, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR)
                setInteger("prepend-sps-pps-to-idr-frames", 1) // Ensure SPS/PPS are sent with IDR frames
            }
            
            // Create and configure encoder
            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            encoder!!.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            
            // Get input surface for camera preview
            inputSurface = encoder!!.createInputSurface()
            
            // Set up encoding callback
            encoder!!.setCallback(encoderCallback)
            
            // Start encoder
            encoder!!.start()
            isRunning = true
            
            // Reset codec config tracking
            hasSentSps = false
            hasSentPps = false
            
            Log.i(TAG, "Encoder started successfully")
            return inputSurface
            
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start encoder: ${e.message}")
            stop()
            return null
        }
    }
    
    /**
     * Stop the encoder and release resources
     */
    fun stop() {
        try {
            isRunning = false
            
            encoder?.let { enc ->
                try {
                    enc.stop()
                } catch (e: Exception) {
                    Log.w(TAG, "Error stopping encoder: ${e.message}")
                }
                enc.release()
                encoder = null
            }
            
            inputSurface?.release()
            inputSurface = null
            
            Log.i(TAG, "Encoder stopped")
            
        } catch (e: Exception) {
            Log.e(TAG, "Error stopping encoder: ${e.message}")
        }
    }
    
    /**
     * MediaCodec callback for handling encoded frames
     */
    private val encoderCallback = object : MediaCodec.Callback() {
        override fun onInputBufferAvailable(codec: MediaCodec, index: Int) {
            // Input is handled via Surface, no action needed
        }
        
        override fun onOutputBufferAvailable(codec: MediaCodec, index: Int, info: MediaCodec.BufferInfo) {
            if (index >= 0 && info.size > 0) {
                val outputBuffer = codec.getOutputBuffer(index)
                if (outputBuffer != null) {
                    // Process and distribute the encoded NAL unit
                    processEncodedFrame(outputBuffer, info)
                }
                
                // Release output buffer
                codec.releaseOutputBuffer(index, false)
            }
        }
        
        override fun onError(codec: MediaCodec, e: MediaCodec.CodecException) {
            Log.e(TAG, "Encoder error: ${e.message}")
        }
        
        override fun onOutputFormatChanged(codec: MediaCodec, format: MediaFormat) {
            Log.i(TAG, "Encoder output format changed: $format")
        }
    }
    
    /**
     * Process encoded frame and distribute to streaming endpoints
     */
    private fun processEncodedFrame(buffer: ByteBuffer, info: MediaCodec.BufferInfo) {
        // Extract NAL unit data
        buffer.position(info.offset)
        buffer.limit(info.offset + info.size)
        
        val nalData = ByteArray(info.size)
        buffer.get(nalData)
        buffer.rewind()
        
        // Analyze NAL unit type
        val nalInfo = analyzeNalUnit(nalData)
        
        // Log significant frames
        if (nalInfo.isKeyFrame || nalInfo.isCodecConfig) {
            Log.d(TAG, "NAL unit: type=${nalInfo.type}, size=${nalData.size}, " +
                      "keyFrame=${nalInfo.isKeyFrame}, codecConfig=${nalInfo.isCodecConfig}")
        }
        
        // Track codec configuration
        if (nalInfo.type == 7) hasSentSps = true // SPS
        if (nalInfo.type == 8) hasSentPps = true // PPS
        
        // Distribute to WebSocket clients (Mac viewer)
        previewServer?.let { server ->
            if (server.hasConnectedClients()) {
                val wsBuffer = ByteBuffer.wrap(nalData)
                server.streamNalUnit(wsBuffer, nalInfo.isKeyFrame)
            }
        }
        
        // Distribute to RTSP client (Jetson server)
        rtspStreamer?.let { streamer ->
            if (streamer.isActive()) {
                val rtspBuffer = ByteBuffer.wrap(nalData)
                streamer.streamNalUnit(rtspBuffer, nalInfo.isKeyFrame)
            }
        }
        
        // Send codec config to new WebSocket clients if we have complete config
        if (nalInfo.isKeyFrame && hasSentSps && hasSentPps) {
            previewServer?.sendCodecConfigToAll()
        }
    }
    
    /**
     * Analyze NAL unit to determine type and characteristics
     */
    private fun analyzeNalUnit(data: ByteArray): NalUnitInfo {
        if (data.isEmpty()) {
            return NalUnitInfo(0, false, false)
        }
        
        // Find NAL unit start (skip start code if present)
        var nalStart = 0
        if (data.size >= 4 && data[0] == 0.toByte() && data[1] == 0.toByte() && 
            data[2] == 0.toByte() && data[3] == 1.toByte()) {
            nalStart = 4 // Skip 4-byte start code
        } else if (data.size >= 3 && data[0] == 0.toByte() && data[1] == 0.toByte() && 
                   data[2] == 1.toByte()) {
            nalStart = 3 // Skip 3-byte start code
        }
        
        if (nalStart >= data.size) {
            return NalUnitInfo(0, false, false)
        }
        
        // Extract NAL unit type (5 bits)
        val nalType = data[nalStart].toInt() and 0x1F
        
        // Determine characteristics
        val isKeyFrame = nalType == 5 // IDR frame
        val isCodecConfig = nalType == 7 || nalType == 8 // SPS or PPS
        
        return NalUnitInfo(nalType, isKeyFrame, isCodecConfig)
    }
    
    /**
     * Data class for NAL unit information
     */
    private data class NalUnitInfo(
        val type: Int,
        val isKeyFrame: Boolean,
        val isCodecConfig: Boolean
    )
    
    /**
     * Get encoder statistics
     */
    fun getStatistics(): Map<String, Any> {
        return mapOf(
            "isRunning" to isRunning,
            "resolution" to "${width}x${height}",
            "fps" to fps,
            "bitrate" to bitrate,
            "hasSentSps" to hasSentSps,
            "hasSentPps" to hasSentPps,
            "previewClientsConnected" to (previewServer?.getClientCount() ?: 0),
            "rtspActive" to (rtspStreamer?.isActive() ?: false)
        )
    }
    
    /**
     * Check if encoder is running
     */
    fun isRunning(): Boolean = isRunning
}
