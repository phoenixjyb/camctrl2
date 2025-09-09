package com.example.camctrl.ui

import android.content.Context
import android.util.AttributeSet
import android.view.SurfaceHolder
import android.view.SurfaceView

/**
 * CameraPreviewView extends SurfaceView to provide a custom preview surface
 * for the Camera2 API with additional utility methods.
 */
class CameraPreviewView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : SurfaceView(context, attrs, defStyleAttr), SurfaceHolder.Callback {
    
    private var surfaceCallback: SurfaceCallback? = null
    
    init {
        // Register as a callback to get surface lifecycle events
        holder.addCallback(this)
    }
    
    /**
     * Interface for receiving surface-related events
     */
    interface SurfaceCallback {
        fun onSurfaceAvailable(surface: SurfaceHolder)
        fun onSurfaceChanged(surface: SurfaceHolder, format: Int, width: Int, height: Int)
        fun onSurfaceDestroyed(surface: SurfaceHolder)
    }
    
    /**
     * Set a custom callback for surface events
     */
    fun setSurfaceCallback(callback: SurfaceCallback) {
        surfaceCallback = callback
    }
    
    override fun surfaceCreated(holder: SurfaceHolder) {
        surfaceCallback?.onSurfaceAvailable(holder)
    }
    
    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        surfaceCallback?.onSurfaceChanged(holder, format, width, height)
    }
    
    override fun surfaceDestroyed(holder: SurfaceHolder) {
        surfaceCallback?.onSurfaceDestroyed(holder)
    }
}
