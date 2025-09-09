# Camera Control System - Deployment Guide
**Version:** 2.0  
**Date:** September 9, 2025  
**Status:** Production Ready

## 🚀 Quick Deployment Checklist

### Phase 1: Android App Deployment (5 minutes)
- [ ] Build APK: `./gradlew assembleDebug` ✅ COMPLETED
- [ ] Install on Samsung Galaxy S23/S24
- [ ] Grant camera permissions
- [ ] Test basic camera access
- [ ] Verify WebSocket servers start (ports 8080, 8081)

### Phase 2: Mac Web Interface (3 minutes)
- [ ] Start web server locally
- [ ] Connect to Android device IP
- [ ] Test dual WebSocket connections
- [ ] Verify video streaming works

### Phase 3: Jetson Integration (5 minutes)
- [ ] Start MediaMTX server on Jetson
- [ ] Configure RTSP endpoint
- [ ] Test Android → Jetson RTSP stream
- [ ] Validate complete pipeline

---

## 📱 Android App Deployment

### Step 1: Install APK on Device
```bash
# Build the APK (already completed ✅)
cd android && ./gradlew assembleDebug

# Install on connected device
adb install app/build/outputs/apk/debug/app-debug.apk

# Or transfer APK file and install manually
```

### Step 2: Device Configuration
1. **Enable Developer Mode** on Samsung Galaxy S23/S24
2. **Grant Camera Permission** when prompted
3. **Connect to WiFi** (same network as Mac/Jetson)
4. **Note device IP address** (Settings → About → Status)

### Step 3: Launch App Verification
Expected app behavior on launch:
```
📱 App Startup Sequence:
├── Initialize Camera2 capabilities ✅
├── Start ControlWsServer on port 8080 ✅  
├── Start PreviewWsServer on port 8081 ✅
├── Initialize RtspStreamer ✅
├── Load device-specific presets ✅
└── Ready for connections ✅
```

**Success Indicators:**
- App launches without crashes
- Camera preview appears in app
- No permission denied errors in logs
- WebSocket servers listening on expected ports

---

## 💻 Mac Web Interface Deployment

### Step 1: Start Local Web Server
```bash
# From project root
cd web
python3 -m http.server 8000

# Or use Node.js
npx http-server -p 8000
```

### Step 2: Connect to Android Device
1. Open browser: `http://localhost:8000`
2. Enter Android device IP (e.g., `192.168.1.100`)
3. Click "Connect"

### Step 3: Expected Connection Flow
```
🌐 Connection Sequence:
├── WebSocket /control connects ✅
├── WebSocket /preview connects ✅  
├── Device capabilities received ✅
├── Presets populated in UI ✅
└── Ready for streaming ✅
```

**Test Checklist:**
- [ ] Device capabilities display correctly
- [ ] Preset buttons show (P4K30, P1080p30, etc.)
- [ ] Control buttons are enabled
- [ ] Telemetry panel shows "Connecting..."

---

## 🤖 Jetson Orin Integration

### Step 1: Start MediaMTX Server
```bash
# On Jetson Orin
cd jetson
docker-compose up -d

# Or manual start
./mediamtx &
```

### Step 2: Verify RTSP Endpoint
```bash
# Test RTSP endpoint is available
ffprobe rtsp://localhost:8554/cam1
# Should show "Connection refused" initially (expected before Android publishes)
```

### Step 3: End-to-End Stream Test
1. **Mac:** Start streaming from web interface
2. **Android:** Should start publishing to `rtsp://jetson_ip:8554/cam1`
3. **Jetson:** Should receive RTSP stream
4. **Validation:** `ffprobe rtsp://localhost:8554/cam1` shows video stream

---

## 🧪 Testing Procedures

### Basic Functionality Test (5 minutes)
```bash
# 1. Android App Health Check
adb logcat | grep -i "camctrl\|websocket\|camera2"

# 2. Network Connectivity Test  
# From Mac terminal:
nc -zv <android_ip> 8080  # Control WebSocket
nc -zv <android_ip> 8081  # Preview WebSocket

# 3. RTSP Stream Test
# From Jetson:
ffplay rtsp://localhost:8554/cam1
```

### Performance Validation Test (10 minutes)
1. **Latency Test:**
   - Start streaming P1080p30 preset
   - Use external timer to measure glass-to-glass latency
   - Target: ≤ 120ms

2. **Throughput Test:**
   - Monitor bitrate stability over 60 seconds
   - P1080p30: Should maintain 4-6 Mbps
   - P4K30: Should maintain 12-18 Mbps

3. **Connection Stability:**
   - Stream for 10 minutes continuously
   - Test WiFi reconnection
   - Verify error recovery

### Device Compatibility Test
**Samsung Galaxy S23:**
- [ ] P1080p30 ✅ (Expected: Works)
- [ ] P4K30 ✅ (Expected: Works)  
- [ ] P1080p60 ❌ (Expected: Not supported)
- [ ] P4K60 ❌ (Expected: Not supported)

**Samsung Galaxy S24:**
- [ ] P1080p30 ✅ (Expected: Works)
- [ ] P4K30 ✅ (Expected: Works)
- [ ] P1080p60 ✅ (Expected: Works)
- [ ] P4K60 ✅ (Expected: Works)

---

## 🔧 Troubleshooting Guide

### Common Issues

#### 1. Android App Won't Start
```bash
# Check permissions
adb shell dumpsys package com.example.camctrl | grep permission

# Check camera access
adb shell am start -n com.example.camctrl/.MainActivity

# View detailed logs
adb logcat | grep -E "(CamCtrl|Camera2|WebSocket)"
```

#### 2. WebSocket Connection Failed
```bash
# Check if Android WebSocket servers are running
adb shell netstat -tlnp | grep -E "(8080|8081)"

# Test connectivity from Mac
telnet <android_ip> 8080
telnet <android_ip> 8081

# Check firewall (Android might block connections)
adb shell iptables -L INPUT
```

#### 3. No Video Stream
```bash
# Check encoder status
adb logcat | grep -i "mediacodec\|encoder"

# Verify camera capture
adb logcat | grep -i "camera2\|capture"

# Check WebSocket binary data flow
# In browser dev tools, WebSocket tab should show binary frames
```

#### 4. RTSP Publishing Failed
```bash
# Check RTSP streamer logs
adb logcat | grep -i "rtsp"

# Test network connectivity to Jetson
adb shell ping <jetson_ip>

# Verify MediaMTX is running
# On Jetson: curl http://localhost:9997/v3/paths/list
```

### Performance Issues

#### High Latency (>120ms)
1. **Check Network:** Use `ping` to measure base network latency
2. **Reduce Resolution:** Try P1080p30 instead of P4K30
3. **Check CPU Usage:** `adb shell top | grep camctrl`
4. **Verify Hardware Encoding:** Should use hardware MediaCodec

#### Frame Drops
1. **Monitor Bitrate:** Should be stable within ±10%
2. **Check Memory:** `adb shell dumpsys meminfo com.example.camctrl`
3. **Thermal Throttling:** Check device temperature
4. **Network Congestion:** Use WiFi analyzer

---

## 📊 Success Metrics

### Deployment Success Criteria
- [ ] **Android App**: Launches and initializes all modules
- [ ] **WebSocket Servers**: Both endpoints accepting connections  
- [ ] **Camera Control**: All presets work on target device
- [ ] **Video Streaming**: Stable H.264 delivery to Mac browser
- [ ] **RTSP Publishing**: Successful stream to Jetson MediaMTX
- [ ] **Performance**: Glass-to-glass latency ≤ 120ms @1080p30
- [ ] **Stability**: 10+ minute continuous streaming session

### Production Readiness Checklist
- [ ] **Error Recovery**: Connection drop and reconnect works
- [ ] **Multiple Clients**: Mac + Jetson can connect simultaneously  
- [ ] **Device Compatibility**: Works on both S23 and S24
- [ ] **Network Resilience**: Handles WiFi fluctuations
- [ ] **Resource Management**: Reasonable CPU/battery consumption

---

## 🚀 Quick Start Commands

### Deploy Everything (One-Shot)
```bash
# Terminal 1: Build and install Android
cd android && ./gradlew assembleDebug
adb install app/build/outputs/apk/debug/app-debug.apk

# Terminal 2: Start web server
cd web && python3 -m http.server 8000

# Terminal 3: Start Jetson MediaMTX  
ssh jetson "cd /path/to/camctrl2/jetson && docker-compose up -d"

# Browser: http://localhost:8000
# Enter Android device IP and connect
```

### Monitor System Health
```bash
# Android logs
adb logcat | grep -i "camctrl\|error\|exception"

# Network connections
netstat -an | grep -E "(8000|8080|8081|8554)"

# Jetson RTSP status
curl http://jetson_ip:9997/v3/paths/list
```

---

**🎯 Ready to deploy! Follow the checklist above to validate your complete camera control system.**
