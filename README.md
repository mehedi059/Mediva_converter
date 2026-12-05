# Mediva

Free, offline, ad-free Android app: video to MP3, trim, mute, split and compress to a target size (video & audio). PDF ⇄ DOCX is planned for the next version.

## Features
- Video → MP3, trim video, mute video, compress video to a target MB
- Trim audio, mute a part of audio, split audio into equal parts, compress audio to a target MB
- Bangla / English interface, saves to `Music/Mediva` and `Movies/Mediva`
- Needs Android 10 or newer

## Build (GitHub Actions)
Upload all files flat (no folders) to the repo root, add `.github/workflows/build.yml` (copy of `build.yml`), then run the **Build APK** workflow. File names use `__` for folders; `arrange.sh` rebuilds the folders automatically. The APK appears under the run's **Artifacts**.

## Credits & licenses
- App code: MIT (see `LICENSE`)
- MP3 encoding: [LAME](https://lame.sourceforge.io/) (LGPL), built from source during the build
- Video processing: AndroidX Media3 (Apache 2.0)

## Developer
Md. Mehedi Hasan — mehedisub59@gmail.com — facebook.com/mehedi.am — github.com/mehedi059
