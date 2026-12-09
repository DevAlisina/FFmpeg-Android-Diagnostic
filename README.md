# FFmpeg Android Diagnostic

Native Android Java/JNI diagnostic app for the FFmpeg Android SDK. No Gradle or third-party application libraries. ARM64, Android API 24+, target 35.

## Build and installation

CI consumes the successful SDK run 48242037236 by default. The SDK artifact must remain available; if cross-repository GitHub authentication fails, the public nightly.link artifact download is tried. A future durable SDK release with a verified checksum is preferable to expiring artifacts. The APKs use the repository's ANDROID_DEBUG_KEYSTORE_B64 secret with standard Android debug keystore credentials. No keystore is generated or committed.

- universal.apk: standalone installable fallback.
- base.apk + engine.apk: install together using adb install-multiple base.apk engine.apk.
- For later base-only edits with the same engine, package, signing key and versionCode, use adb install-multiple -r -p org.kudopixel.ffmpegdiagnostic base.apk. This is a partial install; ordinary file-manager APK installation is not equivalent. Test split installation on the actual device before relying on it. If versionCode or engine changes, install both splits together. VersionCode stays 1 during this development series.
- In-app base updater: install both splits initially, then select the new base APK using Install base APK update. Android requires installation permission and user confirmation. The updater checks package, versionCode, signature and SHA-256 engine identity before submitting an inherit-existing session. Standalone APK installations cannot use this feature. Actual MIUI behavior still needs testing.
- Optional outer .xz or .7z downloads must be extracted before installing; CI retains the smaller alternative only if it beats the original. Signed bytes are verified after extraction. Already-compressed APKs may see negligible savings.

## Diagnostics

Inventory of the loaded FFmpeg libraries, versions, build flags, codecs, formats, filters, input protocols, MediaCodec capabilities, direct OpenCL platform/device properties and Vulkan physical-device properties/extensions. Full run tests a real OpenCL compute kernel with result checking, FFmpeg device initialization, synthetic CPU/OpenCL/Vulkan/libplacebo video filter graphs and H.264 software/MediaCodec encoding. Results include status, timings, frame counts, luma sums and encoded bytes. JSON export uses Android's document picker; no internet or storage permission required.

Filter timing includes transfers and frame generation, not a pure GPU kernel benchmark. Luma sums are diagnostic only, not a rigorous pixel-equivalence test. Device tests may fail due to missing hardware capabilities. Decode round trips, sustained stability, comprehensive filter coverage, memory profiling and actual on-device split installation are not yet validated. This is a development diagnostic, not production certification.

FFmpeg SDK is GPL v3 or later. The upstream license notices are included in the engine and standalone packages; corresponding SDK source/build scripts: https://github.com/DevAlisina/FFmpeg-Android-SDK/tree/52f729825c37c5e8572d398d15b2ff5e875b7356 . Diagnostic source is distributed under GPL-3.0-or-later.

## Media converter

The Base contains a direct libavformat/libavcodec/libswscale/libswresample pipeline, not the FFmpeg CLI. Supports H.264/H.265 software and MediaCodec, VP9/AV1, AAC/MP3/Opus/Vorbis/FLAC/PCM, stream-copy remux, video-only output, audio extraction, maximum width, frame-rate limit, quality and bitrate. Only the primary video/audio streams are selected; subtitles, chapters, rotation metadata, precise A/V timestamp preservation and advanced filter graphs are not yet supported. SAF input and output are staged in private seekable cache files for container compatibility; enough free storage is needed for both. Source is never overwritten directly. Save errors may leave a partial destination document. No external app dependencies or engine changes. Same engine identity and versionCode allow base-only updates.

## Update and document I/O

The installer closes its APK stream exactly once before committing the session, and reports the failing stage. SAF exports use an owned ParcelFileDescriptor stream and retry supported write modes. If an older installed updater fails, bootstrap this Base using `adb install-multiple -r -p org.kudopixel.ffmpegdiagnostic base.apk` while retaining the engine split. The new updater cannot repair itself before installation. Device validation is required.

## Advanced conversion

Custom container and encoder selectors enumerate the installed FFmpeg registry. Encoder/muxer private AVOptions are discovered at runtime; options are applied via dictionaries and unconsumed options fail explicitly. Single-input CPU filter chains, stream indices, approximate frame-level trimming, audio sample rate/channels, pixel format, GOP, threads and metadata copying are configurable. Hardware-specific encoder options are exposed when registered, but device support is not guaranteed. This is not full CLI parity: multi-input graphs, GPU frame negotiation, precise sample-level trimming, subtitle mapping and arbitrary protocols are not implemented. Filter browser includes registered filters, some of which require unsupported graph topology or hardware contexts.

## Media toolbox

Launcher opens the toolbox; diagnostics remain available. Player uses Android MediaPlayer (not a custom FFmpeg playback pipeline): local SAF and HTTPS playback, seek, speed, audio tracks, embedded timed-text where supported, external UTF-8 SRT/WebVTT, subtitle offset, volume and loop. Inspector uses FFmpeg for stream/container metadata, PNG frame extraction, JPEG/WebP conversion, text subtitle conversion and approximate quality metrics (up to 120 ordinally paired frames, scaled grayscale, global SSIM rather than standard windowed SSIM). Capture delegates to installed system capture apps. Batch conversion queues selected SAF documents and asks for each output destination. Editing/audio tools reuse the converter and filter presets. Network streaming is preview only; no publishing. Multi-input compositing, full visual node editor, direct capture pipeline, advanced GPU filters, precise A/V sync and full CLI parity remain unimplemented. All additions are Base-only; device and CI verification required.

## Immersive player

Video aspect controls automatic portrait/landscape orientation. Overlay controls fade after 3.5 seconds during playback and toggle on tap; horizontal gestures and timeline scrubbing request seek previews, vertical gestures adjust window brightness (left) and media volume (right). Technical overlay reports available MediaExtractor track metadata, dimensions, bitrate, playback time and speed. External UTF-8/UTF-16 SRT/WebVTT are parsed directly; other supported text formats (including ASS/SSA) are converted through FFmpeg to SRT. Styling, animated ASS effects and bitmap subtitles are not preserved; this is text fallback, not libass rendering. Exact frame-by-frame seeking depends on Android MediaPlayer and codec support. No engine changes.

## Styled ASS / SSA playback

ASS and SSA files are passed intact to FFmpeg's libass-backed subtitles filter on a transparent RGBA canvas, synchronized to the player clock and independent of control overlays. External UTF-8/UTF-16 scripts, optional imported fonts, and embedded ASS/SSA streams are supported by the implementation. FFmpeg loads compatible embedded font attachments itself. The embedded track selector stages the complete local media in private cache, so available storage matters. The renderer caps its canvas at 1920x1080 and targets 25 updates/s, with asynchronous rendering and no unbounded render queue. Actual font-provider availability, alpha blending, subtitle timing, performance and seek behavior require on-device testing. Bitmap subtitles and exact rendering of every script are not claimed. Engine unchanged.

## Online updates

The toolbox update dialog supports local APK selection and public GitHub Release discovery (including prereleases), choosing the newest listed non-draft release with both uploaded APK assets. Download requires confirmation, uses HTTPS, validates size and SHA-256 when GitHub supplies a digest, stages in private cache, and uses the existing split installation session. APK package/signature are checked where Android can parse a standalone archive, and Android PackageInstaller enforces signing/package consistency at install. Base or Engine alone requires its installed counterpart's matching engine ID; incompatible pairs require joint installation outside this UI. Pending files are retained after session commit and cleaned on next toolbox launch after session completion. Optional token is encrypted with Android Keystore AES-GCM and sent only to api.github.com, never to asset download hosts. No external dependency added.
