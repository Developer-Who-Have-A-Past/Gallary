# Gallery
<img src="icon-512.png" width="128">

Offline photo and video gallery for Android 11+. Plain Java, no third-party libraries. Internet is used only to check GitHub for updates.

## Features
- Pictures by date, Albums, Collections (screenshots, selfies, panoramas, GIFs, "On this day")
- Viewer with zoom, swipe, slideshow, favourites, details, share
- Multi-select: share, favourite, move to album, slideshow, private, delete
- Photo editor: crop ratios, rotate, flip, straighten, filters, adjust, draw, stickers, text, undo/redo, save as copy
- Video trim and mute
- Recycle bin (Android's own, about 30 days)
- Private album: PIN or fingerprint, AES-GCM encrypted, no screenshots, auto-locks
- Hidden folders (long-press an album)

## Important
- Restore all private items before uninstalling or clearing data, or they are lost.
- Hidden folders are hidden only inside this app; other apps still see them.
- The signing key is kept in the `KEYSTORE_BASE64` repository secret, not in the code. Keep a backup;
  without the same key, updating needs an uninstall.

## Build
Push to the `main` branch. GitHub Actions builds `Gallery.apk` and attaches it to Releases.
Test with copies of photos first.
