# Mediva

Free, offline, ad-free Android app for media and file tools.

## Features
- **Video:** any format to MP3, convert to MP4, trim (typed time + zoomable timeline), mute, compress to a target MB
- **Audio:** any format to MP3, trim, mute a part, split, compress to a target MB
- **Image:** compress to a target KB, resize, convert JPG/PNG/WebP, remove background, images to PDF
- **Document:** DOCX to PDF (basic: text, headings, tables, images)
- Background work with a notification: go Home or use other apps while a task runs
- Settings: language (Bangla/English), theme, default MP3 quality, custom save folders
- Needs Android 10 or newer

## Build (GitHub Actions)
Create every file at its real path, then run the **Build APK** workflow. The APK appears under the run's **Artifacts**.

## Credits & licenses
- App code: MIT (see `LICENSE`)
- MP3 encoding: LAME (LGPL), built from source during the build
- Video processing: AndroidX Media3 (Apache 2.0)
- Background removal: Google ML Kit Subject Segmentation (needs Google Play services; model downloads on first use)

## Developer
Md. Mehedi Hasan — mehedisub59@gmail.com — facebook.com/mehedi.am — github.com/mehedi059
