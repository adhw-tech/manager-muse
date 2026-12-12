#!/usr/bin/env bash
# Keep the remote display alive independently from the Android emulator.
set -euo pipefail
private_dir="$1"
scrcpy_bin="$2"
child_pid=""
cleanup() {
    if [ -n "$child_pid" ]; then
        kill "$child_pid" 2>/dev/null || true
        wait "$child_pid" 2>/dev/null || true
    fi
    rm -f "$private_dir/scrcpy.pid"
}
trap cleanup EXIT
trap 'exit 0' TERM INT
while true; do
    # Avoid a restart loop if the Android process itself is unavailable.
    if [ "$(timeout 5 adb get-state 2>/dev/null || true)" != "device" ]; then
        sleep 3
        continue
    fi
    SDL_RENDER_DRIVER=software "$scrcpy_bin" --no-audio --stay-awake --max-fps=30 --max-size=1200 --window-title="Manager Muse Emulator" > "$private_dir/scrcpy.log" 2>&1 &
    child_pid=$!
    printf '%s\n' "$child_pid" > "$private_dir/scrcpy.pid"
    wait "$child_pid" 2>/dev/null || true
    child_pid=""
    rm -f "$private_dir/scrcpy.pid"
    sleep 2
done
