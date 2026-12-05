#!/bin/bash
# Regenerate launcher icon, TV banner and in-app brand mark from icon.svg / banner.html.
# Needs Google Chrome (headless) and macOS sips.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
res="$here/../../app/src/main/res"
chrome="/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
shot() { "$chrome" --headless --disable-gpu --hide-scrollbars --force-device-scale-factor=1 \
  --default-background-color=00000000 --window-size="$2" --screenshot="$3" "$1" >/dev/null 2>&1; }
cat > "$tmp/icon.html" <<HTML
<html><body style="margin:0;background:transparent"><img src="file://$here/icon.svg" width="1024" height="1024" style="display:block"></body></html>
HTML
shot "file://$tmp/icon.html" 1024,1024 "$tmp/icon.png"
shot "file://$here/banner.html" 640,360 "$tmp/banner.png"
for pair in mdpi:80:160 hdpi:120:240 xhdpi:160:320 xxhdpi:240:480 xxxhdpi:320:640; do
  IFS=: read -r density icon banner <<<"$pair"
  sips -z "$icon" "$icon" "$tmp/icon.png" --out "$res/mipmap-$density/ic_launcher.png" >/dev/null
  sips -z $((banner * 9 / 16)) "$banner" "$tmp/banner.png" --out "$res/mipmap-$density/tv_banner.png" >/dev/null
done
sips -z 160 160 "$tmp/icon.png" --out "$res/drawable-nodpi/app_icon.png" >/dev/null
sips -z 224 224 "$tmp/icon.png" --out "$res/drawable-nodpi/brand_mark.png" >/dev/null
echo "rendered into $res"
