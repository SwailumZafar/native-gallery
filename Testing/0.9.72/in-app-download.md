# Magic Eraser in-app download

Passed on the Realme RMX3852 with Gallery 0.9.72 optimized, 2026-12-19.

1. Opened a photo in the editor and chose Magic Eraser. The editor offered **Get AI · 28 MB**.
2. Confirmed **Download** in the MI-GAN prompt. The progress indicator appeared and the button changed to **AI repair** with the option checked. This requires the app to verify the pinned SHA-256 and move the completed download into private storage.
3. Brushed a small area. The editor showed **Check the highlight** and enabled **Erase**.
4. Applied the repair. The highlight cleared, Erase became disabled, Undo remained available and no error appeared.
5. Used Undo and confirmed that Undo became disabled. Closed the editor without saving.
6. Reopened the same editor and chose Magic Eraser again. **AI repair** was still available without downloading again. The toggle starts off in a new editing session.
7. Returned to Albums. No copy was saved. No personal photo or editor screen capture is included in this check.

The separate automated [inference check](repair-model.txt) verifies pixels on a generated image. Its model fixture is stored outside the app's private model directory.
