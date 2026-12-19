# Gallery 0.9.72

This is an arm64 phone build. The test helper, generated screenshots and test logs are kept for repeat checks.

The final runs passed 352 unit tests, 20 Review checks and 38 PhotoTools checks on the Realme RMX3852. The 7 refresh checks also ran separately and overlap with PhotoTools. The optimized launch and warm return check passed. Both debug and optimized UI walkthroughs exercised the gallery menu, Swipe Review, album covers, Basic layout return, gestures and cancelling the trash confirmation. Personal media was unchanged. Earlier failed runs are preserved in Testing/logs. The AI test used a checksum-verified model staged over USB. A separate [live download check](in-app-download.md) verified the optimized app’s own download, repair and model reuse.

## Photo editing

Open Edit photo and scroll the tool row to Magic Eraser. Brush over a distraction or use Tap object to estimate the outline. Pinch with two fingers to zoom and pan. The purple highlight is the pending selection. Undo and Redo change individual marks before Erase, then change the whole repair after it is applied. Use Hold original or Compare to inspect the result. Save copy uses the editor’s existing 4096-pixel maximum long edge and leaves the original alone.

The standard repair uses OpenCV Telea inpainting. AI repair is opt-in and downloads [MI-GAN pipeline v2](https://huggingface.co/andraniksargsyan/migan/blob/main/migan_pipeline_v2.onnx) once. Inference stays on the device. Both methods work best with some unselected background around the object. Tap selection estimates foreground boundaries and may need a brush correction. The app bundles the runtime and license notices. The model file is separate.

## Running checks

Use the project root. The default ADB port is 5037. Choose the correct port if using another server. The PhotoTools suite uses a separate model fixture when present. It does not turn on the optional download in the gallery.

```powershell
.\Testing\Build-Local.ps1 -Mode Debug
.\Testing\Run-Checks.ps1 -Check Review -Version 0.9.72
.\Testing\Run-Checks.ps1 -Check Refresh -Version 0.9.72
curl.exe -fL 'https://huggingface.co/andraniksargsyan/migan/resolve/406830d0fa60666da0071c342ad2fbc8f30c5c64/migan_pipeline_v2.onnx' -o tmp/migan_pipeline_v2.onnx
.\Testing\Run-Checks.ps1 -Check PhotoTools -Version 0.9.72
.\Testing\Build-Local.ps1 -Mode Optimized
.\Testing\Run-Checks.ps1 -Check Launch -Version 0.9.72 -NoCapture
```

The model fixture and app download both verify SHA-256 `6f1f3530a1a2324b19752018ce756088b07973cda8d7d890034ace5c8a48c40b`. The refresh directory contains animation frames from synthetic test screens. The review checks cover navigation stretch and release, album cover alignment, preview entry and return, and decision changes before trash confirmation.
