#!/bin/sh
set -eu
mkdir -p /run/dbus /app/config /app/data /var/log/cups
touch /app/data/email2print.log
echo "Starting dbus-daemon..."
dbus-daemon --system > /var/log/cups/dbus 2>&1 &
sleep 2
echo "Starting avahi-daemon..."
avahi-daemon --no-drop-root --no-rlimits --debug > /var/log/cups/avahi 2>&1 &
if command -v cupsd >/dev/null 2>&1; then
  echo "Starting cupsd..."
  cupsd || true
fi
sleep 2
echo "Starting cups-browsed..."
cups-browsed --logfile &
exec java --enable-native-access=ALL-UNNAMED -jar /app/server.jar
