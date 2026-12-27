#!/usr/bin/env bash
# The built-in Turnip (Mesa's Vulkan driver for Adreno, MIT): the one built from Mesa's source for the GALVAN port, as a driver package.
#   fetch_turnip.sh <folder for the .zip>
set -euo pipefail
OUT="$(cd "$1" && pwd)"
T="$(mktemp -d)"
cd "$T"
curl -fsSL --retry 3 -o libvulkan_turnip.so https://github.com/xav12k/galvan-port-3/releases/download/turnip-80b500ce96-2/libvulkan_turnip.so
echo "1163a05eac2e37f592d5719b847a36daa295cced226b0245a90e3bc0cdc5d7f7  libvulkan_turnip.so" | sha256sum -c -
cat > meta.json <<'END'
{
  "schemaVersion": 1,
  "name": "Turnip built in",
  "description": "Mesa's Vulkan driver for Adreno 6xx and 7xx, built from source (revision 80b500ce96)",
  "author": "Mesa (MIT)",
  "packageVersion": "1",
  "vendor": "Mesa",
  "driverVersion": "80b500ce96",
  "minApi": 28,
  "libraryName": "libvulkan_turnip.so"
}
END
python3 -c "import zipfile; z = zipfile.ZipFile('$OUT/Turnip_built_in.zip', 'w', zipfile.ZIP_DEFLATED); [z.write(n) for n in ('meta.json', 'libvulkan_turnip.so')]"
ls -l "$OUT/Turnip_built_in.zip"
