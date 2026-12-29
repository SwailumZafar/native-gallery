# Run via adb shell after install, before the app process starts.
set -e
pkg=com.swailumzafar.nativegallery
before=$(pidof "$pkg" || true)
if [ "$(getprop ro.build.version.sdk)" -ge 34 ]; then
    result=$(cmd package compile -m speed --primary-dex "$pkg")
else
    result=$(cmd package compile -m speed "$pkg")
fi
echo "$result"
case "$result" in
    *Success*) ;;
    *) echo 'Photo Lane installed, but Android declined precompilation.' >&2; exit 1 ;;
esac

# Package dumps vary by Android version. If a primary status is exposed,
# verify that Android actually honored the requested compiler filter.
status=$(dumpsys package "$pkg" | grep -E '^[[:space:]]*[a-z0-9_]+: \[status=' | head -n 1)
case "$status" in
    '') echo 'Android reports success. No compilation status available.' ;;
    *'status=speed]'*) echo "Photo Lane compiled: $status" ;;
    *) echo "Photo Lane installed, unexpected compilation mode: $status" >&2; exit 1 ;;
esac

# Package-replaced broadcasts may have started a process before compilation.
# Some phones retain it even after am kill. Only stop that same, empty cached
# process. Leave active screens, media services and new processes alone.
if [ -n "$before" ] && [ "$before" = "$(pidof "$pkg" || true)" ]; then
    uid=$(cmd package list packages --user current -U "$pkg" | awk -v p="package:$pkg" '$1 == p {sub(/^uid:/,"",$2);print $2}')
    if [ -n "$uid" ] && cmd activity get-uid-state "$uid" 2>/dev/null | grep -q '(CACHED_EMPTY)'; then
        am force-stop --user current "$pkg"
    fi
fi
