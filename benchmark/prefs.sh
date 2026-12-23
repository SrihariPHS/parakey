#!/bin/sh
# Turn swipe typing on in an installed copy, the way its own switch does. Rooted emulator only.
P=$1; U=$(adb shell stat -c %U /data/data/$P | tr -d '\r'); F=/data/data/$P/shared_prefs/parakey_settings.xml
adb shell "mkdir -p /data/data/$P/shared_prefs; echo '<?xml version=\"1.0\" encoding=\"utf-8\" standalone=\"yes\" ?><map><boolean name=\"glide\" value=\"true\" /><boolean name=\"auto_update_check\" value=\"false\" /></map>' > $F; chown -R $U:$U /data/data/$P/shared_prefs; chmod 660 $F; restorecon -R /data/data/$P/shared_prefs; kill \$(pidof $P) 2>/dev/null"
