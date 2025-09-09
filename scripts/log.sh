#!/bin/bash
# Log helper script for filtering Camera2 app logs

# Default options
TAG_FILTER=true
PID_FILTER=false
OUTFILE=""
REVERSE_PORT=false

# Process arguments
while [[ $# -gt 0 ]]; do
  case $1 in
    --pid)
      TAG_FILTER=false
      PID_FILTER=true
      shift
      ;;
    --both)
      TAG_FILTER=true
      PID_FILTER=true
      shift
      ;;
    --reverse)
      REVERSE_PORT=true
      shift
      ;;
    --outfile)
      OUTFILE="$2"
      shift
      shift
      ;;
    *)
      echo "Unknown option: $1"
      echo "Usage: $0 [--pid] [--both] [--reverse] [--outfile FILENAME]"
      exit 1
      ;;
  esac
done

# Function to set up adb reverse port forwarding
setup_reverse() {
  echo "Setting up adb reverse port forwarding (8080)"
  adb reverse tcp:8080 tcp:8080
}

# Function to get PID of the camera app
get_camera_pid() {
  PID=$(adb shell pidof -s com.example.camctrl)
  if [[ -z "$PID" ]]; then
    echo "Error: Camera app is not running"
    exit 1
  else
    echo "Camera app PID: $PID"
    return 0
  fi
}

# Set up reverse port forwarding if requested
if [[ "$REVERSE_PORT" = true ]]; then
  setup_reverse
fi

# Build log command based on filters
LOG_CMD="adb logcat -v time"

if [[ "$TAG_FILTER" = true ]]; then
  LOG_CMD="$LOG_CMD -s MainActivity:V Camera2Controller:V VideoEncoder:V ControlServer:V VideoRecorder:V"
fi

if [[ "$PID_FILTER" = true ]]; then
  get_camera_pid
  LOG_CMD="$LOG_CMD --pid=$PID"
fi

# Add output file if specified
if [[ ! -z "$OUTFILE" ]]; then
  # Create directory if it doesn't exist
  OUTDIR=$(dirname "$OUTFILE")
  mkdir -p "$OUTDIR"
  LOG_CMD="$LOG_CMD > \"$OUTFILE\""
fi

# Run the log command
echo "Running: $LOG_CMD"
eval "$LOG_CMD"
