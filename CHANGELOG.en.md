# Komiho Changelog

## v2.0.0 (2026-12-28)

- **Reworked MediaTek NPU image enhancement — thanks to GitHub@AngusHong for testing feedback; update to the [MTK model package](https://github.com/ruzhe85/Komiho/releases/download/qnn-model/komiho-model-mediatek.apk)**
- **New Paged panel-by-panel reading: automatic panel detection for the classic Buka comic-style panel-by-panel experience**
- **New Webtoon panel-by-panel reading: automatically turns webtoons into paged panels, greatly improving the reading experience**
- New Jump between multiple folders inside an archive
- Improved Reader status bar can now show image enhancement status and panel progress
- Improved 115 source now supports loose images, EPUB/PDF/MOBI, auto-continuing to the next volume and list covers, consistent with other sources
- Improved NPU enhancement now supports Snapdragon 8EE6/8E6 ([V85 model package](https://github.com/ruzhe85/Komiho/releases/download/qnn-model/komiho-model-v85.apk))
- **Windows real-time upscaling comic reader [NeeView+](https://github.com/ruzhe85/NeeView-Plus/releases) has been released — no more eye strain on 4K screens**

### MediaTek chip support

| Chip | Tested devices | Support |
| --- | --- | --- |
| Dimensity 7 series (7300 / 7500, etc.) | OnePlus Turbo7, Honor X90 Pro Max | Works |
| Dimensity 8 series (8300, etc.) | Honor Power2, OPPO Reno16 | Works |
| Dimensity 9 series (9000 / 9200 / 9300 / 9400) | Samsung Galaxy Tab S10 Ultra (9300+) | Works |
| Dimensity 9 series new NPU (9500) | OPPO Find X9s Pro | Works |
| Dimensity 9 series new NPU (9600 / 9600 Pro) | OPPO Find X10 Pro Max (9600 Pro) | Not supported yet |

> Special notes:
> 1. Dimensity 9500 switched to a new NPU architecture; some models work, depending on vendor firmware — try at your own risk
> 2. Dimensity 9600 / 9600 Pro lack complete official support and are disabled by default
> 3. The MTK model is compiled on first use; different devices may or may not succeed, please try
> 4. The phone system must ship with the corresponding NPU driver
> 5. On some devices, firmware issues may cause a fallback to GPU mode

## v1.9.0 (2026-12-01)

- New 115 cloud drive source (direct OpenAPI access), with browsing, search and sorting; chapters and reading progress are synced
- New Reader status bar: choose to show page number / battery / time, with adjustable order and position
- Improved Opening large remote files now asks for cache confirmation
- Improved E-Ink mode: reader menus, progress bar and settings dialog use opaque solid colors
- Improved Paged reading → Zoom mode → Fit screen: "Automatically zoom into wide images" is now "Automatically zoom into two-page spreads", off by default and can be enabled when needed
- Fixed the CPU image-enhancement tier being wrongly treated as skipped

## v1.8.0 (2026-11-22)

- New Reader filters: image brightness, image contrast and gamma
- Improved Local ZIP/CBZ/EPUB now open via the central directory index for faster loading
- Improved Reworked the progress bar thumbnail loading pipeline
- Improved Local file browser no longer jumps back to the first row after deleting, renaming or moving files
- Fixed Out-of-memory error when turning pages of very large SMB/archive images

## v1.7.0 (2026-11-07)

- New Local file browser now supports long-press file management
- New File browser (local / SMB / WebDAV) now shows reading progress
- New File browser (local / SMB / WebDAV) adds a compact grid display mode
- New Image enhancement — NPU power mode: Performance is faster but runs hotter, Balanced runs cooler at moderate speed — pick whichever suits you
- New Settings → Komga: choose whether to show the file name or the title
- New Settings → Storage: cache size limit
- **Improved The PDF reading module was rewritten, fixing slow opening, stuttery reading and blurry output**
- Fixed Opening EPUB files could crash back to the file browser on certain Android versions

## v1.6.0 (2026-10-28)

- New Paged-mode page animation: choose between Slide / Cover / Page-curl
- New Paged-mode double-tap zoom toggle; turning it off removes the double-tap delay so taps respond immediately, zoom with a two-finger pinch instead
- New (experimental) Image enhancement — MediaTek NPU upscaling ([MTK model package](https://github.com/ruzhe85/Komiho/releases/download/qnn-model/komiho-model-mediatek.apk))
- Improved E-Ink skin is now a solid-color design
- Improved Double-page split logic
- Fixed Komga reading progress occasionally resetting when a book was opened from the chapter list
- Fixed AVIF covers not showing on some OEM ROMs missing the underlying codec
- Fixed image enhancement being dropped when turning pages quickly in paged mode
- Fixed SMB browsing starting directory being duplicated when opened from history

### MediaTek NPU upscaling — notes
- The developer has no MediaTek device; this feature is experimental
- The model is compiled on first use; after that it is reused and there is no further wait
- The official support list is too vague: in theory any SoC from MT6878 onward works, but whether compilation actually succeeds depends on the NeuroPilot and NPU driver shipped in the vendor firmware
- On failure it falls back to Vulkan; the badge shows GPU

## v1.5.0 (2026-10-14)

- New E-Ink mode (Settings → Appearance): the reader switches to a dedicated E-Ink grayscale mode. Tested on a limited set of devices — feedback and suggestions are welcome
- New MOBI/AZW3/AZW support
- New Reading background "Parchment / Kraft"
- New Deep crop: crops by the connected-component content bounding box, cutting through black frames, watermarks and page numbers
- New Settings → About → Feedback & suggestions (GitHub issue / Tencent Survey)
- Improved WebDAV covers now also work for folders (WebDAV → show covers)
- Improved Super-resolution scheduling: a page preempted by rapid taps in paged mode is re-run after the paging pause
- Fixed Double-page pairing got out of sync after rotating the screen
- Fixed Bottom navigation icons were squeezed by the system navigation bar
- Fixed Missing simplified/traditional Chinese translations in the reader menu and some settings

## v1.4.1 (2026-10-04)

- Fixed Reading history could not record the page number
- New WebDAV sync
- New Image enhancement — moiré reduction
- New Settings → Advanced → progress bar thumbnails
- New Settings → Advanced → export diagnostic log
- New Settings → Advanced → show WebDAV covers
- New NPU models Real-CUGAN Pro/SE (requires updating the model package)
- Improved AI enhancement scheduling, Vulkan inference, and progress bar dragging performance
- Improved Auto webtoon mode detection
- Fixed PDF cover / page count display
- Fixed DRM-protected EPUBs now clearly report that they can't be read
- Fixed Permission-only encrypted PDFs no longer ask for a password
- Fixed Certificate-based DRM PDFs now show a clear message instead of looping on "wrong password"

## v1.3.1 (2026-09-26)

- New Image enhancement — "Force AI on large images" toggle: images with enough resolution but poor scan quality also get AI detail restoration
- New Remote cache progress animation
- Improved Enhancement badge now shows the output resolution
- Improved "Opening" hint shown while decoding to avoid a black screen with no feedback
- Fixed WebToon mode could intermittently get stuck on the loading spinner
- Fixed Image-type EPUB falls back to the file browser after opening
- Fixed Settings → Storage "remote cache" stats missed the PDF cache

## v1.3.0 (2026-09-25)

- New Local / WebDAV / SMB PDF reading
- New File browser search
- New Image enhancement — denoise
- Improved File browser now sorts by number / letter / pinyin initial
- Fixed Nubia / Red Magic failing to load NPU models

## v1.2.0 (2026-09-19)

- New AI image upscaling (GPU / NPU): base code ported from [mihon_img_upscale](https://github.com/HaoweiLi97/mihon_img_upscale)
- New Source management gains a "Startup" section to pick the default cold-start behavior
- New Same-path folder auto-load; loose-image folder continues to the next volume after finishing one
- Improved Reader performance improved, several bugs fixed
- Improved Reader paged and WebToon mode cache values are now adjustable
- Improved Image enhancement applies in real time
- Improved Komga UI reworked — downloads now work
- Improved Enhancement badge shows engine and timing accurately per page
- Fixed Full i18n (zh / zh-TW / en); all screens display correctly after switching language
- Fixed Cold start always landed on the welcome page
- Fixed SMB / CIFS browsing could intermittently fail when the OS reclaimed the idle connection
- Fixed Komga recents cover used the series cover instead of the book cover

## v1.1.0 (Komiho) (2026-09-12)

- New Local file browsing
- New WebDAV share browsing
- New SMB/CIFS share browsing
- New Local bookmarks and history
- New Source management — one place to manage every source
- New Recents, now the default start page
- Improved Komga UI redone — much nicer to use now
- Improved Manga reader performance improvements

## v1.0.6 (Komiho)

The first publicly released Komiho version, with the following capabilities:

### Server Connections
- Connect to a self-hosted Komga server via URL + API-Key (`X-API-Key`), validated before saving.
- **Multiple Komga servers**: add several servers and switch the active one in settings; each can be edited / deleted (with confirmation).
- An old single-connection config is auto-migrated to a single entry on first launch.
- Fix: the "reconfigure connection" button wrongly jumped back to the home screen; "clear connection" now clears only connection data instead of wiping display / theme / language preferences.

### Library Browsing
- Library / Series / Book three-tier model, aligned with Komga (Series = book, Book = chapter).
- Library list, series grid (covers from Komga thumbnails), series detail (books in order).
- Home aggregation of Keep Reading / On Deck, semantically aligned with the Komga Web Dashboard.
- Top-bar library selector (DropdownMenu) to switch the current library quickly.

### Reader
- Reuses the full MihonSY reader: paged (LTR / RTL / vertical), webtoon, double-tap pinch zoom, double-page, reading settings, progress memory.
- Progress write-back: marks `completed` at the last page; book-level + series-level (`/api/v2/series/{id}/read-progress/tachiyomi`) progress is throttled back.
- Fix: the reader / detail page no longer wrongly shows "Open in WebView" / "Open in browser" / "Share" (Komga uses an internal scheme with no real web page, hidden for Komga); the reader bottom-button settings also hide these three.

### Image Enhancement
- Lanczos3 (1.5x / 2x / 2.5x / 3x), lightweight with no heavy models.

### Search & Filter
- Global keyword search.
- Filter by tag / author: on the home search the scope is all libraries, inside a library it is the current library; switching tabs reloads automatically.
- Search results reuse the library display mode (no longer a fixed flat 1×3 layout).

### Settings & About
- Appearance, Reader, Server connections (multi-server manager).
- **About** page: show version, check for updates, and a GitHub source link (update checker targets `ruzhe85/Komiho`).
