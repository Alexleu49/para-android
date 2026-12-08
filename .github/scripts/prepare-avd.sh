#!/usr/bin/env bash
set -euo pipefail

mkdir -p ci-diagnostics
AVD_BASE="${ANDROID_AVD_HOME:-$HOME/.android/avd}"
AVD_DIR="${AVD_BASE}/test.avd"
CONFIG_INI="${AVD_DIR}/config.ini"

if [ ! -f "$CONFIG_INI" ]; then
  echo "ERROR: Expected AVD config not found at $CONFIG_INI" >&2
  exit 1
fi

# Enforce 3072M userdata partition without duplicate keys inherited from device profile
sed -i '/^disk\.dataPartition\.size[[:space:]]*=/d' "$CONFIG_INI"
echo "disk.dataPartition.size=3072M" >> "$CONFIG_INI"

# Clear any pre-created userdata images so emulator creates a fresh 3072M partition
rm -f "${AVD_DIR}"/userdata-qemu.img* "${AVD_DIR}"/*.lock || true

{
  echo "=== Runner disk space immediately before emulator launch ==="
  df -h / "$AVD_BASE"
  echo "=== AVD config.ini ==="
  cat "$CONFIG_INI"
} | tee ci-diagnostics/avd_prelaunch.txt

AVAIL_MB=$(df -BM --output=avail "$AVD_BASE" | tail -n1 | tr -dc '0-9')
if [ "${AVAIL_MB:-0}" -lt 8192 ]; then
  echo "FATAL: Less than 8192 MB free at $AVD_BASE (${AVAIL_MB} MB available). Aborting before emulator launch." >&2
  exit 1
fi
