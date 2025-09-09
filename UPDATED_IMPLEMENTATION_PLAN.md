# Updated Implementation Plan - Based on Camera Controller Guideline v1.0

## Critical Changes Needed Based on Guideline Review

### 🚨 Major Architecture Updates Required

Our current scaffolding needs significant upgrades to match the guideline specifications:

## 1. JSON Message Format Standardization
**Current:** `{"cmd":"setZoomRatio","value":1.6}`  
**Required:** `{"t":"set_zoom","value":2.0}`

**Action:** Update all JSON contracts to use `"t"` field for message type

## 2. Preset-Based System (CRITICAL MISSING)
**Current:** Direct parameter control  
**Required:** Preset system with device capability gating

**New Presets to Implement:**
- P4K60 (3840×2160@60fps) - S24 only
- P4K30 (3840×2160@30fps) - S24/S23
- P1080p60 (1920×1080@60fps) - S24 only  
- P1080p30 (1920×1080@30fps) - S24/S23
- P720p30 (1280×720@30fps) - S24/S23

## 3. Module Architecture Restructure
**Current:** 4 modules (camera, encode, transport, ui)  
**Required:** 6 modules per guideline

**New modules to add:**
- `state`: Device capability discovery, preset gating, runtime status
- `stream`: Separate from transport - handle RTSP/SRT/WebRTC publishing

## 4. Dual WebSocket Endpoints (CRITICAL)
**Current:** Single WebSocket server  
**Required:** Two separate endpoints
- `/control` - JSON command/status messages
- `/preview` - Binary H.264 stream

## 5. RTSP Publishing (MISSING CRITICAL FEATURE)
**Current:** Only WebSocket streaming  
**Required:** RTSP publishing to Jetson as primary server streaming method

**Need to add:** RTSP server capability for `rtsp://orin:8554/cam1`

## 6. State Machine Implementation (MISSING)
**Required States:**  
- IDLE → READY → STREAMING  
- Error handling and recovery paths

## 7. Enhanced Telemetry & Performance Targets
**Current:** Basic camera metadata  
**Required:** Structured performance monitoring
- Glass-to-glass latency ≤ 120ms @1080p30
- Steady bitrates: 1080p30 ≈ 4-6 Mbps, 4K30 ≈ 12-18 Mbps
- <1% frame drops over 60s

---

## Updated Implementation Phases

### Phase 1: Core Architecture Alignment (Updated Tasks 1-4)

#### ✅ Task 1: Android Project Structure - COMPLETED

#### 🔄 Task 2: Implement Core Module Restructure
**NEW PRIORITY**: Before camera implementation
1. Create `state` module with `DeviceCapabilities` and `PresetManager`
2. Implement device capability discovery
3. Add state machine foundation
4. Update JSON message contracts

#### 📋 Task 3: Implement Preset-Based Camera Control  
**Dependencies:** Task 2
1. Integrate preset system with Camera2Controller
2. Implement preset switching with encoder reconfiguration
3. Add device capability gating

#### 📋 Task 4: Dual WebSocket Server Implementation
**Dependencies:** Task 2
1. Split into ControlWsServer and PreviewWsServer
2. Implement standardized JSON protocol
3. Add proper error handling with defined error codes

### Phase 2: Streaming Implementation (Updated Tasks 5-7)

#### 📋 Task 5: RTSP Publishing Implementation (NEW CRITICAL TASK)
**Dependencies:** Task 3, 4
1. Add RTSP server functionality
2. Stream H.264 to `rtsp://orin:8554/cam1`
3. Test Android → Jetson RTSP flow

#### 📋 Task 6: Web Interface Protocol Update
**Dependencies:** Task 4, 5
1. Update web interface to new JSON protocol
2. Add preset selection UI
3. Connect to both `/control` and `/preview` endpoints

#### 📋 Task 7: Performance Optimization & Monitoring
**Dependencies:** All previous
1. Implement telemetry according to performance targets
2. Glass-to-glass latency optimization
3. Frame drop monitoring

### Phase 3: Integration & Testing (Task 8)

#### 📋 Task 8: End-to-End Jetson Integration
**Dependencies:** All core tasks
1. MediaMTX configuration optimization  
2. Complete Android → Jetson → Mac streaming
3. AI worker hooks (optional)

---

## Immediate Actions Required

### 1. Create Missing Modules
- `android/app/src/main/java/com/example/camctrl/state/`
- `android/app/src/main/java/com/example/camctrl/stream/`

### 2. Update Dependencies
- Add RTSP library (e.g., `libstreaming` or equivalent)
- Update WebSocket handling for dual endpoints

### 3. Rewrite Core Classes
- Update `ControlServer` to follow guideline JSON format
- Split streaming logic into separate module
- Add `PresetManager` and `DeviceCapabilities` classes

---

## Decision Point

**Should we:**
A) **Continue with current simple approach** for initial testing, then upgrade later
B) **Restructure now** to match guideline specifications before proceeding

**Recommendation:** **Option B - Restructure now** because:
1. The preset system is fundamental to the architecture
2. Dual WebSocket endpoints affect all subsequent development  
3. RTSP publishing is a core requirement, not optional
4. Better to align with specifications early than refactor later

**What do you think? Should we restructure our scaffolding now to match the comprehensive guideline, or proceed with current approach and upgrade later?**
