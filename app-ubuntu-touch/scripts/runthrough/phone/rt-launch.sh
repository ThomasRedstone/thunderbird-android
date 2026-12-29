#!/bin/sh
# Runs ON THE PHONE. Starts a run-through instance of the installed click with its own data and cache dirs.
# Usage: rt-launch.sh <click-version>
# Everything the instance writes lives under /home/phablet/rt-mail; Tom's own app instance is never touched.
set -eu
VER=$1
R=/home/phablet/rt-mail
CLICK=/opt/click.ubuntu.com/mail-demo.thomasredstone/current
[ "$(basename "$(readlink -f $CLICK)")" = "$VER" ] || { echo "installed click is $(basename "$(readlink -f $CLICK)"), not $VER" >&2; exit 5; }
mkdir -p $R/data $R/cache
chmod 700 $R
export XDG_RUNTIME_DIR=/run/user/32011 DBUS_SESSION_BUS_ADDRESS=unix:path=/run/user/32011/bus
export APP_ID=mail-demo.thomasredstone_mail-demo-rt_$VER XDG_DATA_HOME=$R/data XDG_CACHE_HOME=$R/cache DISPLAY=:0
[ -f $R/test-mode.env ] && { set -a; . $R/test-mode.env; set +a; }
export GLIBC_TUNABLES=glibc.rtld.optional_static_tls=4096
export JAVA_TOOL_OPTIONS="-Djavax.net.ssl.trustStore=$R/rt-trust.p12 -Djavax.net.ssl.trustStorePassword=rtpass1 -Djavax.net.ssl.trustStoreType=PKCS12"
cd $CLICK
nohup ./launch.sh > $R/app.log 2>&1 &
echo $! > $R/pid
