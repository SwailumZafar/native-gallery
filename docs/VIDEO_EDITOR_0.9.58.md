# Video editor 0.9.58

Implemented and checked on RMX3852 on December 2-3, 2026. Package
`com.swailumzafar.nativegallery`, version code 61.

## Editing capabilities

- Trim with filmstrip handles or exact start/end times; split, remove, reorder,
  and append clips using the system file picker.
- Crop freely or use aspect presets; rotate and flip horizontally/vertically.
- Brightness, contrast, saturation, warmth, seven filter choices and strength.
- Speed presets from 0.25x to 4x, with matching audio/video timing.
- Original audio volume/mute, imported music with looping and start time, and
  optional microphone voiceovers with separate volume and start time.
- Up to eight timed text overlays with size, colour and position controls.
- Up to four timed blur/pixelation regions with local template-based object
  tracking and reviewable results.
- Save the currently rendered preview frame as an image. This captures preview
  resolution; it is not a full-resolution source-frame extractor.
- Undo/redo, discard protection, H.264/AAC MP4 copy export, quality/resolution
  choices up to 2160p, visible progress and cancellation.

Preview and export share the Media3 composition. Interactive colour, text,
privacy and audio gain changes update the existing preview instead of restarting
playback. Source videos are opened read-only. New media is published only after
the encoded temporary file completes; cancelled exports remove temporary output.
Voiceover recording stops when the editor leaves the foreground. Microphone
access is optional and requested when recording starts.

## Design review and corrections

The first layout used large Material sliders, outlined buttons, a separate
scrubber, clip chips, and a second trim strip. The user rejected its density.
Current phone screenshots were reviewed during implementation and used to make
these corrections:

1. **Open editor:** tools initially collapse, leaving the preview most of the
   screen. A 48dp header, 38dp transport row, 62dp filmstrip and 58dp icon toolbar
   replace the previous stacked controls. Outcome: checked live.
2. **Choose a tool:** a focused panel opens with a short slide/fade and animated
   height. Adjust uses one thin slider at a time; audio and text split controls
   into focused choices. Outcome: checked live in portrait and landscape.
3. **Change a value:** sliders have thin tracks, an animated touch handle and
   value ticks. Preview pixels change before the finger releases. Geometry
   changes retain and crossfade the prior frame. Outcome: pixel check passed.
4. **Track, save or cancel:** dialogs share restrained typography, spacing,
   corners and entry/exit motion. Tracking/export show a thin progress line with
   no terminal dot, descriptive status and cancellation. The filmstrip playhead
   also has no decorative dot. Outcome: checked live.

The toolbar uses icon labels and semantic selection states. Small visual
controls retain Compose interaction semantics. Screenshot checks do not prove
complete TalkBack, large-font or accessibility compliance.

## Verification

The complete JVM suite passes: **320 tests**. Final benchmark lint passes with
**zero errors and 17 warnings**.

Eight export tests pass on the physical phone:

| Check | Result |
| --- | --- |
| Trim, mute, speed, crop, rotation, both flips, 720p and small quality | Passed; encoded metadata and decoded frame checked |
| Split/remove/reorder/join | Passed; both retained sections decode |
| Every filter and combined adjustments | Passed; decoded pixels differ, Mono removes colour |
| Timed text, pixelation and blur | Passed; decoded frames checked inside/outside timing |
| Original audio, looped music and timed voiceover | Passed; tracks and duration checked |
| 1080p/2160p high quality and cancellation | Passed; dimensions and temporary-file cleanup checked |
| Frame image and invalid media import | Passed |
| Moving object tracking | Passed on generated moving patterned object |

Ten editor interaction cases and the real Gallery entry/landscape/return case
also pass. They exercise every tool, precise trim, split/remove/export, system
music/video pickers, actual microphone recording, held-slider pixel updates,
tracking/frame capture, cancellation/discard, and intermediate transition frames.
They also cover continuous finger dragging across joined clip boundaries.
The Menu's Library details now expand and collapse with coordinated height,
spacing and opacity changes. A separate on-phone Compose check verifies
intermediate layout positions, mid-animation reversal, and settled open/closed
positions using a controlled animation clock (`tmp/library-motion-check.txt`).
The same card also passes opening/closing in the installed optimized APK;
the following heading moves from y=860 to 1403 and returns to 860.
Generated fixtures and exported media were removed by their owning test cases;
original fixture hashes are unchanged. Existing library media and browsing
preferences are preserved.

Independent PCM analysis of a generated mixed export confirmed the original
440Hz track throughout, looped 880Hz music after its two-second source ended,
and the expected threefold 880Hz amplitude while the added voiceover played.

### Motion measurement

Tool panels now move over a stable preview surface; preview fitting uses a
graphics-layer transform rather than resizing the video output on every
animation frame. In scripted debug-window measurements, frames above 32ms fell
from 50/410 (12.2%) to 25/372 (6.7%); p95 fell from 40.15ms to 35.09ms. This is
a comparative measurement during panel/slider interaction, not a guarantee of
60fps for every clip or device. Some slow frames remain under this workload.

A separate optimized-app Library expansion/collapse window recorded 108 frames,
median 7ms, p95 14ms and two deadline-missed frames (1.85%) in Android gfxinfo.
This is one scripted window on the same phone. See
[`library-motion-metrics.json`](verification/video-editor-0.9.58/library-motion-metrics.json).

### Inspected phone captures

- [Adjustment controls](verification/video-editor-0.9.58/video-ui-motion-verified.png)
- [Tracking dialog](verification/video-editor-0.9.58/video-ui-tracking-dialog.png)
- [Export dialog](verification/video-editor-0.9.58/video-ui-export-dialog.png)
- [Landscape layout](verification/video-editor-0.9.58/video-ui-landscape.png)
- [Music import](verification/video-editor-0.9.58/video-ui-music-import.png)
- [Clip import](verification/video-editor-0.9.58/video-ui-clip-import.png)

## Limits

Tests use generated clips on one physical device, not every codec, HDR profile,
duration, Android version or storage provider. Tracking uses image templates;
occlusion, scale changes or scene cuts can lose the object and must be reviewed.
Exports currently run while the editor remains open; background/process-death
resumption is not implemented. No cloud editing or transcription API is used.

## Optimized artifact

- APK: `app/build/outputs/apk/benchmark/app-benchmark.apk`
- SHA-256: `13D6506706652A030B24FE03FCB90B1A04204A2F2019331A092AD8C2AA059EC5`
- Built with shrinking, obfuscation and ARM64 device targeting.

The installed non-debuggable APK matches this hash. Its final end-to-end
crop/Mono/export check passed: the new video decodes at 320x320, lasts 6033ms,
and the original source hash is unchanged. The helper removes its generated
source/export and restores navigation preferences after the check.

Packaged verification uses the SDK-only Java instrumentation helper. Build its
test APK with `:app:assembleDebugAndroidTest -PvideoEditorReleaseSmoke=true`,
install that test APK alongside the benchmark APK, and run
`com.swailumzafar.nativegallery.test/com.example.nativegallery.ui.VideoEditorReleaseInstrumentation`.
It creates its own video, exports a square Mono copy, decodes the result,
checks the original hash, removes its generated media and restores navigation.
The phone must be unlocked. Standard test builds keep AndroidJUnitRunner.
