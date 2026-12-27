# Photo Lane review

**Recommendation** — Keep the album cover expansion, direct swipe controls and three main tabs. Spend the next round of work on predictable first frames, honest completion messages and recovery from interrupted tasks.

The review covers the 0.9.73 phone build and the 0.9.74 video changes. The figures below are baseline measurements. The new performance checks need the physical device. No personal thumbnails, filenames or screen recordings are included.

## What made some videos feel slower

The library contained 3,962 video rows. Android supplied neither duration nor width for 66 of them, including 27 of 137 in Nightcore. The affected rows included MKV, AVI, FLV and one MP4. That is a useful signal for selecting a decoder. It does not mean the clips are damaged.

The opt-in library check sampled 15 clips from six albums. Each request used an empty app poster cache. Android's own caches might already have been warm. The check measured a poster becoming available and a player's first rendered frame separately. It did not measure the whole tap-to-motion delay.

| Baseline sample | Clips | Fresh poster | Player first frame |
|---|---:|---:|---:|
| MP4 with metadata | 3 | 51–56 ms | 202–387 ms |
| MKV with metadata | 3 | 31–71 ms | 145–217 ms |
| MKV missing metadata | 3 | 578–948 ms | 116–166 ms |
| AVI missing metadata | 3 | 801–823 ms | 383–443 ms |
| FLV missing metadata | 3 | 588–933 ms | 295–585 ms |

The cleanest comparison is MKV. The two groups had very different poster times, yet the player could render the first frame of the slow-poster group just as quickly. A faster decoder alone would leave much of the wait in place.

In the old code, a failed Android thumbnail request could lead to metadata retriever attempts, a codec fallback and finally Media3. A grid size upgrade at 180 ms could restart an unfinished request. A recovered poster saved at a different size could also be missed during the opening animation. On tap, the viewer could wait for dimensions, the opening spring and player setup in sequence. It then waited another 180 ms after the first frame was ready.

The 0.9.74 changes send missing-metadata clips to Media3 first while retaining the old fallback. They reuse recovered posters during album entry and prepare up to 96 eligible clips one at a time while the main gallery is idle. The pass stops during scrolling, navigation and backgrounding. It only uses visible MediaStore items. The viewer starts preparing silently during the opening animation and keeps the poster in place until the video surface can take over. The new pass trades some idle decoding and cache space for quicker subsequent opens. New files, cache eviction and videos without usable seek indexes can still have a slower first open.

## Review by task

The health column distinguishes measurements from source findings and design recommendations. These are separate from the video work implemented in 0.9.74.

| Step | Health | Finding and recommended change |
|---|---|---|
| 1. Launch and give access | High priority, code risk | The permission effect sets its own key to handled before a 180 ms delay. Recomposition can cancel the pending launch after the preference has been written. Mark it handled after launching, and offer **Open settings** if Android stops showing the prompt. Test a clean install, denial and selected-only access. |
| 2. Browse Photos and refresh | High priority, source finding | The manual refresh queries 72 newest items and merges the older list back in. A missed deletion may survive even while the indicator says **Updated**. Check the provider revision and reconcile changed rows before reporting success. Keep the quick first page visible. |
| 3. Search | Improvement | The index is discarded on a blank query. Retain it for the current library revision while search is open. Keep the previous results visible until the current query finishes, with a subtle progress cue. Clear stale results immediately when permissions or hidden items change. |
| 4. Open Albums and return | Measured on the phone | One optimized Nightcore entry recorded 6 janky frames out of 85, a 10 ms median and 19 ms at the 95th percentile. This is one run. Keep the source-anchored expansion. Test reversing it halfway on a bottom-row cover and changing layouts mid-scroll. Lint also flags two scroll-state reads in the outgoing layout. |
| 5. View photos and videos | Video changes implemented, phone retest pending | Keep the exact tapped crop until the viewer has a frame. Test portrait clips, black intros, rapid reopen, the first swipe to an adjacent video, audio focus, mute, seek and autoplay off. The looping progress indicator no longer needs a frame tick when controls are hidden or playback is paused. |
| 6. Swipe Review | Reproducible from code | Search the album picker for a video-only album. The name matches, then its empty photo row is omitted. The empty message also stays hidden. Filter eligible albums before checking the result count and show **No matching photo albums**. Use **Mark for trash** on the card to reflect the later confirmation. |
| 7. Edit photos, video and collages | High priority, inconsistent exit | Photo and video editors confirm discarding edits. Collage Studio closes from the editing stage with no equivalent check. Add **Keep editing** and **Discard collage** for changed layouts, and protect an active export. Keep the original-preserving save workflow. |
| 8. Magic Eraser and private sharing | Good safeguards, polish | The repair download already explains the size and local processing. Keep the brush usable if download fails. Show a thumbnail of the failed item and the remaining count on multi-photo export errors. The private-share flow already requires review of each selection and cleans up partial exports. |
| 9. Moments, Places and People | Design recommendation | Give each discovery screen a short explanation of coverage. Distinguish unscanned items from no matches, and missing GPS from denied location access. Preserve the existing manual tagging and opt-in People controls. |
| 10. Documents and screenshots | Design recommendation | Screenshots already distinguish no results from an empty collection. Use the same distinction in Documents. A failed query should say **No documents match** and offer **Clear filters**. Keep local search usable while indexing continues. |
| 11. Hidden albums, Locked media and sharing | Clarity and accessibility | Say **Hidden albums still appear in other apps** beside the hide action. Keep the vault visually distinct. The alternate credential gesture uses a small lock with an empty single-tap action. Provide a reliably operable, discreet alternate action and test it with TalkBack. |
| 12. Cleanup and trash | Copy and safety | The menu says only photos are removed. Trash handles photos and videos. Use the same destination name in Swipe Review and the main menu. On duplicate review, show the retained item and the storage estimate before confirmation. |
| 13. Menu and settings | Simplify | Swipe Review and Useful Screenshots share the same image icon. Use distinct icons. The settings sheet contains up to 11 groups. Show a short list of destinations with current values and open details on demand. Group launch, refresh, album and viewer motion together with one live preview. |
| 14. Accessibility and motion | Needs device verification | Keep the seek slider's adjustable semantics and the intro's support for disabled animations. Test large text, TalkBack focus after returning to a grid, landscape controls, and system animations off. The refresh indicator keeps a fixed 980 ms minimum plus 700 ms result dwell. Shorten that for quick responses and reduced motion. |
| 15. Release readiness | Documentation drift | The launcher says Photo Lane, the privacy and data safety documents say Luma Nook, and the README lists 0.9.59. Align all three and describe the optional 28 MB repair model download. The prior debug lint pass had 0 errors, 116 warnings and 3 hints. Of those warnings, 93 were Kotlin style suggestions. Review the battery exemption and job scheduling warnings separately. |

## What I would ship next

1. **Close the data gaps.** Test a fresh launch and an external deletion outside the latest 72 items. Keep the success message tied to actual reconciliation.
2. **Protect work in progress.** Add collage exit protection. Fix the video-only result in Swipe Review and make deletion wording match the confirmation step.
3. **Simplify motion settings.** Give the user a preview of one album opening and one video starting. Keep separate controls for those who want them. A quick response to touch matters more than shortening every spring.
4. **Make the phone check repeatable.** Measure the same mixed sample and Nightcore separately. Record first decode, disk-cache read after memory eviction, tap to first moving frame, dropped frames and return to the original tile. Compare at least three runs for each state. Avoid clearing app data or personal media. A useful target is a saved poster within 70 ms and no blank frame between the cover and playback.

## Evidence and limits

The earlier phone run used Android 16 and the signed local 0.9.73 build for the album frame counters. The mixed-clip test used its debug counterpart. No physical-device screen recording was exported. The remaining findings come from code inspection and local verification, with no claim of visual, accessibility or device-wide certification.

The 0.9.74 debug build passed **356 unit tests** with no skips. These include the new mixed-format routing and rotation checks. The Android test APK compiled with checks for silent player preparation, cache reuse after memory eviction and limits on idle work. Those device checks remain unrun because the phone was disconnected during the follow-up.

| Area | Source |
|---|---|
| Poster path and idle work | [GalleryComponents](../app/src/main/java/com/example/nativegallery/ui/components/GalleryComponents.kt), [VideoPosterWarmup](../app/src/main/java/com/example/nativegallery/ui/components/VideoPosterWarmup.kt), [VideoThumbnailDecoder](../app/src/main/java/com/example/nativegallery/ui/components/VideoThumbnailDecoder.kt) |
| Player and transition | [GalleryVideoPlayerStore](../app/src/main/java/com/example/nativegallery/player/GalleryVideoPlayerStore.kt), [PhotoViewerOverlay](../app/src/main/java/com/example/nativegallery/ui/PhotoViewerOverlay.kt), [GalleryApp](../app/src/main/java/com/example/nativegallery/ui/GalleryApp.kt) |
| Refresh and loading | [GalleryMediaViewModel](../app/src/main/java/com/example/nativegallery/ui/GalleryMediaViewModel.kt), [MediaStoreGalleryRepository](../app/src/main/java/com/example/nativegallery/data/MediaStoreGalleryRepository.kt), [GalleryRefresh](../app/src/main/java/com/example/nativegallery/ui/components/GalleryRefresh.kt) |
| Review and editing | [PhotoReviewScreen](../app/src/main/java/com/example/nativegallery/ui/PhotoReviewScreen.kt), [CollageMakerScreen](../app/src/main/java/com/example/nativegallery/ui/CollageMakerScreen.kt), [PrivateSharingViewModel](../app/src/main/java/com/example/nativegallery/ui/PrivateSharingViewModel.kt) |
| Physical-library timing test | [LibraryVideoLoadingTest](../app/src/androidTest/java/com/example/nativegallery/ui/LibraryVideoLoadingTest.kt) |
