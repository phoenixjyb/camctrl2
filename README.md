# Camera Control App - Project Overview

This project implements a remotely controllable camera app on Android using the Camera2 API that can preview, encode, and stream to a Jetson Orin server, with bidirectional control/telemetry from a Mac.

## Project Structure

```
camCtrl2/
├── android/                     # Android App (Camera2, encoder, WebSocket)
│   └── app/src/main/
│       ├── java/com/example/camctrl/
│       │   ├── camera/          # Camera2 API implementation
│       │   ├── encode/          # MediaCodec encoder implementation
│       │   ├── transport/       # WebSocket server for control/video
│       │   └── ui/              # SurfaceView and UI components
│       └── res/layout/          # Android UI layout files
│
├── web/                         # Web Control Interface
│   └── index.html               # HTML/JS/CSS for camera control
│
├── jetson/                      # Jetson Orin Server Configuration
│   ├── docker-compose.yml       # Docker setup for streaming servers
│   ├── config/                  # Configuration files for servers
│   │   ├── mediamtx.yml         # MediaMTX configuration
│   │   └── livekit.yaml         # LiveKit configuration
│   └── start_server.sh          # Helper script to start servers
│
└── scripts/                     # Helper scripts
    └── log.sh                   # Log filtering script for debugging
```

## Getting Started

### Android App Development
1. Open the `android` directory in Android Studio
2. Connect your Android device via USB
3. Enable Developer options and USB debugging on the device
4. Build and run the app on your device

### Web Interface Development
1. Open the `web/index.html` file in a text editor
2. Edit the `deviceAddress` variable to match your Android device's IP address
3. Open the HTML file in a web browser to test

### Jetson Orin Server Setup
1. SSH into your Jetson Orin
2. Copy the `jetson` directory to the Orin
3. Install Docker if not already installed
4. Run `./start_server.sh` to start the MediaMTX server

## Core Features

- **Camera Control**: Full manual control via Camera2 API (zoom, exposure, focus)
- **Video Encoding**: H.264/HEVC encoding via MediaCodec
- **Streaming Options**: WebSocket (direct), RTSP/SRT (via MediaMTX), or WebRTC (via LiveKit)
- **Control Interface**: Web-based UI for camera control
- **Telemetry**: Real-time camera telemetry (exposure, ISO, AF/AE state)

## Next Steps

1. Complete the Android app implementation
2. Test the WebSocket streaming from Android to Mac
3. Set up the Jetson Orin server with MediaMTX or LiveKit
4. Implement the full control and telemetry flow

## Notes

- The Android Camera2 API requires API level 21+
- For high-speed video (60fps+), use constrained high-speed sessions
- The default stream resolution is 1920x1080 at 30fps
