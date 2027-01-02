# Photo Lane 0.9.91 phone checks

2 January 2027 · realme RMX3852 · USB · signed optimized ARM64

0.9.90 was pushed to GitHub at `8227997b62220fdafe9c27cb31a8ab0c14e4f284`. The isolated Photo Lane test app was uninstalled at the owner's request. The regular app was updated in place, precompiled in speed mode, and left open after the tests.

## Changes

- Default rectangular media tiles render without a per-tile clipping layer. Custom shapes continue to morph, and settled shapes use simpler outlines.
- On cached startup, trash queries and MediaStore observer work wait for the intro to finish. A library that needs its first query can still load during the intro.
- A visible 384 px video preview can reuse a larger saved poster before requesting another decode.

## Matched Photo Lane measurements

Both builds ran 20 NightCore opens and edge-swipe returns. The default 400 ms opening and 280 ms closing clocks were preserved. Timing windows begin at the first recorded app frame for each gesture. Perfetto counts late display delivery separately from Android's app-side jank counter.

| Measurement | 0.9.90 | 0.9.91 |
|---|---:|---:|
| Late opening presentations | 23 / 1,248 | 25 / 1,258 |
| Late closing presentations | 1 / 760 | 10 / 760 |
| Frames classified as dropped | 0 | 0 |
| App-side opening jank | 23 / 1,253 | 23 / 1,262 |
| App-side closing jank | 31 / 760 | 23 / 760 |
| Median intro worst gap across 20 cold starts | 19.02 ms | 18.91 ms |
| Largest intro gap | 30.19 ms | 24.10 ms |
| Median intro p95 gap | 11.16 ms | 12.18 ms |

Opening showed no clear gain. Closing registered fewer app-side misses and more late presentations. All ten late closes in 0.9.91 occurred around 289–290 ms, as the album reached its cover. The intro's largest sampled gap improved and the typical per-launch p95 increased. The measurements cover Photo Lane only.

## Verification

- 382 JVM tests passed. The new focused Android tests compiled. USB interrupted the temporary debug transfer before those tests could run.
- Optimized 0.9.91 was installed and hash-verified. The 20 opens and returns and 20 cold-launch checks completed on that installed build.
- The original USB stay-awake setting and the regular app's test runner were restored.
- APK SHA-256 `93EAF92ED804B899F1D9D9AC8A461828B8B77D1D4C696BAFA9F05045DEECC2DB`.

[Optimized APK](Gallery-0.9.91-optimized.apk) · [0.9.90 task-by-task report](../0.9.90/phone-checks.md)
