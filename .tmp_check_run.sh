#!/bin/bash
LOG="/tmp/run_logs/build/10_Build debug APK (no cache, no daemon, force recompile).txt"
grep -E "FAILURE|ERROR|error:|What went wrong|Execution failed|> Task" "$LOG" | head -40
echo "=== TAIL ==="
tail -40 "$LOG"