package com.example.camctrl.state

import android.util.Log
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicReference

/**
 * CameraState manages the state machine for camera operations.
 * 
 * States: IDLE → READY → STREAMING
 * - IDLE: Initial state, camera not initialized
 * - READY: Camera initialized and configured, preview available
 * - STREAMING: Actively streaming H.264 to endpoints
 * 
 * Thread-safe implementation using atomic operations.
 */
class CameraState {
    private val TAG = "CameraState"
    
    enum class State {
        IDLE,       // Camera not initialized
        READY,      // Camera ready, preview available  
        STREAMING,  // Actively streaming
        ERROR       // Error state
    }
    
    // Thread-safe state management
    private val currentState = AtomicReference(State.IDLE)
    private val currentPreset = AtomicReference<Preset?>(null)
    private val errorMessage = AtomicReference<String?>(null)
    
    // State change listeners
    private val listeners = mutableListOf<StateChangeListener>()
    
    interface StateChangeListener {
        fun onStateChanged(oldState: State, newState: State)
        fun onPresetChanged(preset: Preset?)
        fun onError(message: String)
    }
    
    /**
     * Get current state
     */
    fun getState(): State = currentState.get()
    
    /**
     * Get current preset
     */
    fun getPreset(): Preset? = currentPreset.get()
    
    /**
     * Get error message (if in ERROR state)
     */
    fun getError(): String? = errorMessage.get()
    
    /**
     * Transition to new state
     */
    fun setState(newState: State, error: String? = null) {
        val oldState = currentState.getAndSet(newState)
        
        if (oldState != newState) {
            Log.i(TAG, "State transition: $oldState → $newState")
            
            // Set error message if transitioning to ERROR
            if (newState == State.ERROR && error != null) {
                errorMessage.set(error)
                notifyError(error)
            } else if (newState != State.ERROR) {
                errorMessage.set(null)
            }
            
            // Notify listeners
            notifyStateChange(oldState, newState)
        }
    }
    
    /**
     * Set current preset
     */
    fun setPreset(preset: Preset?) {
        val oldPreset = currentPreset.getAndSet(preset)
        if (oldPreset != preset) {
            Log.i(TAG, "Preset changed: ${oldPreset?.id} → ${preset?.id}")
            notifyPresetChange(preset)
        }
    }
    
    /**
     * Check if state transition is valid
     */
    fun canTransitionTo(newState: State): Boolean {
        val current = getState()
        
        return when (current) {
            State.IDLE -> newState in listOf(State.READY, State.ERROR)
            State.READY -> newState in listOf(State.STREAMING, State.IDLE, State.ERROR)
            State.STREAMING -> newState in listOf(State.READY, State.IDLE, State.ERROR)
            State.ERROR -> newState in listOf(State.IDLE) // Can only reset from error
        }
    }
    
    /**
     * Attempt state transition with validation
     */
    fun transitionTo(newState: State, error: String? = null): Boolean {
        if (canTransitionTo(newState)) {
            setState(newState, error)
            return true
        } else {
            Log.w(TAG, "Invalid state transition: ${getState()} → $newState")
            return false
        }
    }
    
    /**
     * Reset to IDLE state (error recovery)
     */
    fun reset() {
        Log.i(TAG, "Resetting state to IDLE")
        setState(State.IDLE)
        setPreset(null)
    }
    
    /**
     * Get state as JSON for web interface
     */
    fun toJson(): JSONObject {
        val json = JSONObject()
        json.put("state", getState().name)
        
        val preset = getPreset()
        if (preset != null) {
            val presetJson = JSONObject()
            presetJson.put("id", preset.id)
            presetJson.put("name", preset.name)
            presetJson.put("width", preset.size.width)
            presetJson.put("height", preset.size.height)
            presetJson.put("fps", preset.fps)
            json.put("preset", presetJson)
        }
        
        val error = getError()
        if (error != null) {
            json.put("error", error)
        }
        
        return json
    }
    
    /**
     * Add state change listener
     */
    fun addListener(listener: StateChangeListener) {
        synchronized(listeners) {
            listeners.add(listener)
        }
    }
    
    /**
     * Remove state change listener  
     */
    fun removeListener(listener: StateChangeListener) {
        synchronized(listeners) {
            listeners.remove(listener)
        }
    }
    
    /**
     * Notify listeners of state change
     */
    private fun notifyStateChange(oldState: State, newState: State) {
        synchronized(listeners) {
            listeners.forEach { listener ->
                try {
                    listener.onStateChanged(oldState, newState)
                } catch (e: Exception) {
                    Log.e(TAG, "Error notifying state change listener: ${e.message}")
                }
            }
        }
    }
    
    /**
     * Notify listeners of preset change
     */
    private fun notifyPresetChange(preset: Preset?) {
        synchronized(listeners) {
            listeners.forEach { listener ->
                try {
                    listener.onPresetChanged(preset)
                } catch (e: Exception) {
                    Log.e(TAG, "Error notifying preset change listener: ${e.message}")
                }
            }
        }
    }
    
    /**
     * Notify listeners of error
     */
    private fun notifyError(message: String) {
        synchronized(listeners) {
            listeners.forEach { listener ->
                try {
                    listener.onError(message)
                } catch (e: Exception) {
                    Log.e(TAG, "Error notifying error listener: ${e.message}")
                }
            }
        }
    }
}
