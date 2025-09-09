# Camera Controller — Development Guideline & Software Architecture (v1.0)

**Scope:** This document turns the attached capability dumps and runtime system chart into a concrete, build-ready plan. It specifies architecture, interfaces, states, data contracts, performance targets, and QA so software agents (and humans) can implement the Android Camera Controller app, the Web Viewer, and the Jetson Orin streaming/AI services with minimal ambiguity.

---

## 0. Product Goals (What we are building)

1) **A camera controller** running on Android (S23/S24) that exposes pro‑grade camera control (zoom, focus, exposure, WB, lens switch, stabilization) and streams video to a Mac Web Viewer and/or Jetson Orin.  
2) **A low‑latency control loop** from a Mac browser (operator) → Android (phone camera) with immediate visual feedback.  
3) **A server streaming path** Android → Orin (MediaMTX/LiveKit) for recording, fan‑out to other clients, and AI perception/assist (shot quality, auto move suggestions).

**Non‑goals (v1):** ML shot suggestion on device, multi‑phone sync, NDI/SDI gateways, HEVC 10‑bit HDR pipeline, on‑device VLM.

---

## 1. High‑Level Architecture

### 1.1 Components
- **Android Camera Controller App (Kotlin)**
  - Camera2 + MediaCodec + Surface pipeline
  - WebSocket control server + direct preview (WS H.264) + uplink to Orin (RTSP/SRT/WebRTC)
- **Web Viewer (HTML/JS)**
  - WS JSON control client + H.264 over WebSocket player (MSE) + operator UI
- **Jetson Orin Services**
  - Ingest: MediaMTX/LiveKit
  - AI workers (optional): Python/C++ with GStreamer/OpenCV/DeepStream
  - Re‑stream/record

### 1.2 Runtime Data Flows
- **Control:** Browser ⇄ Android via WebSocket JSON (bi‑directional)  
- **Direct Preview:** Android → Browser H.264 over WebSocket (low‑latency dev loop)  
- **Server Stream:** Android → Orin via RTSP/SRT or WebRTC; Orin can process + re‑publish

> See the sequence/flow defined in §7 for lifecycle and error handling.

---

## 2. Target Hardware Capabilities → Presets

We map phone capabilities to product presets.

### 2.1 Device Capability Summary
- **S24 Ultra (SM‑S9280)** highlights:  
  Back camera: LEVEL_3, OIS+EIS, 15/24/30/60 fps, RAW, 10‑bit HDR, logical multi‑camera. Typical sizes: 3840×2160, 2560×1440, 1920×1080, 1280×720; also square and ultrawide variants.
- **S23 Ultra (SM‑S9160)** highlights:  
  Back camera: LEVEL_3, OIS+EIS, 10/15/24/27/30 fps (no 60 fps listed in dump), RAW, logical multi‑camera. Similar size set including 4K and 1080p.

### 2.2 Shipping Presets (device‑gated)

| Preset ID  | Resolution  | FPS | Color | Stabilization | Device Gate |
|------------|-------------|----:|-------|---------------|-------------|
| P4K60      | 3840×2160   |  60 | 8‑bit | OIS+EIS       | S24 only    |
| P4K30      | 3840×2160   |  30 | 8‑bit | OIS+EIS       | S24/S23     |
| P1440p30   | 2560×1440   |  30 | 8‑bit | EIS           | S24/S23     |
| P1080p60   | 1920×1080   |  60 | 8‑bit | EIS           | S24 only    |
| P1080p30   | 1920×1080   |  30 | 8‑bit | EIS           | S24/S23     |
| P720p30    | 1280×720    |  30 | 8‑bit | EIS           | S24/S23     |
| Psquare1k  | 1088×1088   |  30 | 8‑bit | Off           | S24/S23     |

**WB modes:** off/auto/cloudy/daylight/fluorescent/incandescent.  
**AF modes:** auto/continuous picture/continuous video/macro (device‑dependent).  
**AE:** compensation step 1/10 EV with ±2.0 EV range (±20 steps).  
**RAW:** enable for photo capture only (v1); keep video H.264 8‑bit.

---

## 3. Interface Contracts (build to these)

### 3.1 WebSocket Control (Browser ⇄ Android)
**URL:** `ws://<phone-ip>:8080/control`

**Outbound (Browser → Android) JSON messages**
```json
{ "t":"set_preset", "id":"P4K30" }
{ "t":"set_zoom", "value":2.0 }
{ "t":"set_focus_mode", "mode":"CONTINUOUS_VIDEO" }
{ "t":"set_focus_distance", "diopters":0.5 }
{ "t":"set_exposure_comp", "steps":-3 }
{ "t":"set_wb_mode", "mode":"DAYLIGHT" }
{ "t":"set_stab", "optical":true, "video":true }
{ "t":"set_lens", "cameraId":0 }
{ "t":"start_stream", "kind":"direct" }
{ "t":"start_stream", "kind":"server", "proto":"rtsp", "url":"rtsp://orin:8554/cam1" }
{ "t":"stop_stream" }
{ "t":"get_status" }
```

**Inbound (Android → Browser) JSON messages**
```json
{ "t":"status", "preset":"P4K30", "fps":30, "res":"3840x2160", "batteryPct":83, "net":"WIFI5", "uptimeSec":421 }
{ "t":"ack", "ref":"set_zoom" }
{ "t":"error", "code":"CAMERA_DISCONNECTED", "detail":"id=0" }
{ "t":"event", "kind":"AF_STATE", "value":"FOCUSED" }
```

### 3.2 Direct Preview Stream (Android → Browser)
- **URL:** `ws://<phone-ip>:8080/preview`  
- **Payload:** H.264 Annex‑B NAL units in a binary WebSocket; SPS/PPS sent at start and on keyframes.  
- **Mux:** No audio (v1). Browser uses MSE (transmux if needed) or a lightweight WebAssembly H.264 player.

### 3.3 Server Uplink (Android → Orin)
- **RTSP (v1 default):** `rtsp://orin:8554/<stream>`  
  - Codec: H.264, Baseline/Main (device default), keyint = 1–2 s, CBR target by preset.  
- **SRT (optional):** Caller mode to `orin:9000`, latency 80–120 ms.  
- **WebRTC (optional):** When LiveKit is available; use VP8/H.264.

---

## 4. Android Implementation Plan

### 4.1 Modules
- `camera`: Camera2 session, capture requests, AF/AE/AWB, logical multi‑camera routing  
- `encode`: MediaCodec H.264 encoder, surface sharing, bitrate/fps control  
- `stream`: WS preview server; RTSP/SRT/WebRTC publisher adapters  
- `control`: WebSocket JSON server; message router; command queue with idempotent ACKs  
- `state`: Device capability discovery, preset gating, runtime status, error domain  
- `ui`: Minimal on‑device HUD (fps, res, net, battery, errors)

### 4.2 Key Classes (sketch)
```kotlin
class CameraController { /* open(), switchCamera(id), setZoom(x), setAF(mode), ... */ }
class Encoder(val target: Surface) { /* start(), stop(), setBitrate(bps), ... */ }
class PreviewWsServer(port: Int) { /* onClientConnected -> send SPS/PPS + frames */ }
class RtspPublisher(url: String) { /* push from encoder surface */ }
class ControlWsServer(port: Int) { /* route JSON -> CameraController/Encoder */ }
class PresetManager(cap: DeviceCaps) { fun apply(id: String): Preset }
```

### 4.3 State Machine (Camera Session)
```
IDLE → (open camera) → READY → (start_stream) → STREAMING
STREAMING → (stop_stream|error) → READY
READY → (close) → IDLE
ERROR → (recover) → READY
```

### 4.4 Error Codes
- `CAMERA_DISCONNECTED`, `ENCODE_FAIL`, `NETWORK_DROPPED`, `BAD_COMMAND`, `UNSUPPORTED_PRESET`, `PUBLISH_FAIL`

### 4.5 Performance Targets
- Direct preview end‑to‑end glass‑to‑glass ≤ 120 ms @1080p30  
- Orin uplink steady bitrate: 1080p30 ≈ 4–6 Mbps; 4K30 ≈ 12–18 Mbps  
- No frame drops > 1% average over 60 s

---

## 5. Web Viewer (Operator UI)

### 5.1 Layout
- **Live video panel** (auto fit), **Control dock** (zoom slider, preset dropdown, WB/AE/AF toggles), **Telemetry bar** (fps/bitrate/battery/network)

### 5.2 Control Semantics
- Slider → throttled `set_zoom` at 20 Hz max  
- Dropdown preset change does a safe restart: pause encoder → re‑configure → resume  
- Status poll every 2 s (or subscribe to status pushes)

### 5.3 Player
- For dev: MSE transmux from Annex‑B → MP4 boxes; or WASM H.264 player  
- Show last error + reconnect button; exponential backoff retry (1/2/4/8 s)

---

## 6. Jetson Orin Services

### 6.1 Ingest
- **MediaMTX** RTSP listener at `:8554`, record to MP4 with 1‑minute segments; expose HLS for other viewers.

### 6.2 AI Workers (optional v1 hooks)
- GStreamer tee → appsink → Python OpenCV → compute frame quality (blur/brightness/face area)  
- Emit shot hints over WebSocket back‑channel: `event: SHOT_HINT {"rule":"too_dark"}`

### 6.3 Re‑stream
- MediaMTX HLS (LAN) + optional SRT output for remote clients

---

## 7. Lifecycles & Sequences

### 7.1 Start Direct Preview (happy path)
1) Browser connects `/control` → `get_status`  
2) Browser `set_preset:P1080p30` → ack  
3) Browser `start_stream:direct`  
4) Android creates Camera2 session → Encoder → `/preview` begins  
5) Browser shows first keyframe; UI unlocked

### 7.2 Switch Preset During Stream
1) `set_preset:P4K30` → Android pauses encoder  
2) Re‑configure capture + encoder, push new SPS/PPS, resume  
3) Notify `status` with new res/fps

### 7.3 Failover to Orin
1) Browser sends `start_stream:server(rtsp)`  
2) Android dials `rtsp://orin:8554/cam1`, begin publishing  
3) Browser can optionally stop direct preview to save CPU

---

## 8. Configuration & Discovery

- On boot, Android probes device caps (sizes, fps, WB/AF/AE modes, stabilization, RAW) and publishes a `capabilities` JSON for the UI to gate presets.  
- Persist last preset and reconnect to same Orin URL if set.

**Capabilities JSON (example):**
```json
{
  "device":"SM-S9280",
  "cameras":[{"id":0,"level":"LEVEL_3","fps":[15,24,30,60],"sizes":["3840x2160","1920x1080"]}],
  "wb":["AUTO","DAYLIGHT","CLOUDY","FLUORESCENT","INCANDESCENT"],
  "af":["AUTO","CONTINUOUS_PICTURE","CONTINUOUS_VIDEO","MACRO"],
  "aeComp":{"step":0.1,"min":-2.0,"max":2.0}
}
```

---

## 9. Security & Privacy (v1)
- LAN‑only by default; advertise mDNS service `_camera-controller._tcp` on port 8080  
- Optional basic auth token for `/control` & `/preview` (query param or header)  
- No recording on Android by default; recording centralized on Orin

---

## 10. Telemetry & Logging
- Per‑second stats: fps, avg encode time, queue depth, dropped frames, bitrate, battery, Wi‑Fi RSSI  
- Structured logs (JSON) with event codes; ring buffer (2,000 entries) downloadable via `/logs` endpoint

---

## 11. QA Plan
- **Unit tests:** preset gating, command routing, JSON schema validation  
- **Instrumentation tests:** Camera open/switch/close cycles (x200), preset flips (x100)  
- **Soak:** 60‑minute 1080p30 stream, <1% drops  
- **Network:** 2.4G vs 5G Wi‑Fi, induced 1%/3% packet loss

---

## 12. CI/CD
- Android: Gradle build, lint, unit tests on PR; signed debug APK artifacts  
- Web Viewer: static bundle, GitHub Pages for quick LAN testing  
- Orin: Docker Compose (MediaMTX + worker); push image on tag

---

## 13. Milestones (2‑week sprints)
1) **M1 Core Control + Preview:** Camera session, WS control, WS preview @1080p30  
2) **M2 Presets + Telemetry:** Capability discovery, preset gating, UI telemetry  
3) **M3 Orin RTSP Uplink:** Stable push to MediaMTX + LAN HLS playback  
4) **M4 Reliability:** Error recovery, reconnects, soak tests  
5) **M5 Optional AI Hints:** Basic quality metrics loop Android↔Orin

---

## 14. Open Questions (defer)
- Choose SRT vs WebRTC as the long‑term remote protocol; keep RTSP as local default  
- Evaluate 10‑bit HDR (requires pipeline rework and player support)  
- Gimbal/bot integration interface (future): add `set_gimbal(yaw,pitch,roll)`

---

## 15. Appendix — JSON Schemas

### 15.1 Control Envelope
```json
{ "$schema":"https://json-schema.org/draft/2020-12/schema",
  "title":"ControlMessage",
  "type":"object",
  "required":["t"],
  "properties":{ "t":{"type":"string"}, "id":{"type":"string"}, "value":{}, "mode":{"type":"string"} }
}
```

### 15.2 Status Payload
```json
{ "t":"status", "preset":"string", "fps":"number", "res":"string",
  "batteryPct":"number", "net":"string", "uptimeSec":"number" }
```