<div align="center">

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/images/logo-dark.svg">
  <img src="docs/images/logo-light.svg" width="400" alt="LightTable">
</picture>

An Android gallery app that neatly lays out the photos you take with your camera

![Android 13 or later](https://img.shields.io/badge/Android-13%2B-5F5F5B?style=for-the-badge&logo=android&logoColor=white) [![Apache License 2.0](https://img.shields.io/badge/License-Apache_2.0-5F5F5B?style=for-the-badge&labelColor=5F5F5B)](LICENSE)

<a href="README.md">日本語</a> ・ <b>English</b>

<a href="https://github.com/zwkout/LightTable/releases/latest"><img src="docs/images/en/download.svg" height="60" alt="Download APK"></a>

<br>

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/images/en/hero-dark.webp">
  <img src="docs/images/en/hero-light.webp" width="100%" alt="A sheet of photos next to LightTable&#39;s library and gallery screens">
</picture>

</div>

## <img src="docs/images/mark.svg" width="18" alt=""> Browse your photos

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/images/en/feature-grid-dark.webp">
  <img src="docs/images/en/feature-grid-light.webp" width="44%" align="right" alt="Photo grid grouped by date">
</picture>

**Folders as albums**<br>
Add any folder under `DCIM/` or `Pictures/` as an album.

**Grid and gallery**<br>
Switch between a grid grouped by date and a gallery laid out like a photo book.

**Albums, Tags, Cameras, Map**<br>
Find photos from four tabs. Cameras groups them by camera model, and Map shows photos with location data on a map.

**RAW and JPG as one photo**<br>
Shots recorded as RAW+JPG appear as a single photo.

<br clear="all">

## <img src="docs/images/mark.svg" width="18" alt=""> Import from an SD card

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/images/en/feature-import-dark.webp">
  <img src="docs/images/en/feature-import-light.webp" width="44%" align="right" alt="Import screen for choosing photos on an SD card">
</picture>

1. Connect an SD card with a USB card reader. The card appears at the top of the library.
2. Tap **Import** and choose photos. Photos you have already imported are marked with a green check.
3. Choose a destination album and tap **Import**.

LightTable remembers the destination for each camera model, so the next time you import photos from the same camera, the last album is already selected.

RAW+JPG shots are imported with both files. You can change this to JPG only or RAW only in Settings.

Turn on **Notify when connected** to get a notification the next time you connect that card. You can open the import screen from it.

<br clear="all">

## <img src="docs/images/mark.svg" width="18" alt=""> More features

<table>
<tr><td nowrap><b>Tags</b></td><td>Sort photos by trip or theme. Tags exist only inside the app, so the folders on your device are not affected.</td></tr>
<tr><td nowrap><b>Add location</b></td><td>Write location data to photos from cameras without GPS. LightTable works out where each photo was taken from its capture time and an exported Google Maps Timeline file.</td></tr>
<tr><td nowrap><b>Editing</b></td><td>Basic edits: crop, straighten, and rotate by 90°.</td></tr>
<tr><td nowrap><b>Widget</b></td><td>Shuffle photos from the albums, tags, or cameras you choose on your home screen. Tap to switch to the next photo.</td></tr>
</table>

## <img src="docs/images/mark.svg" width="18" alt=""> Install

Download the APK from [Releases](https://github.com/zwkout/LightTable/releases/latest) and install it. To import from an SD card, you need a card reader that connects to your device's USB port.

<details>
<summary><b>Supported files</b></summary>
<br>

- Images: JPEG, HEIF, and RAW (DNG, NEF, CR2, ARW, ORF, RW2, RAF, and others). CR3 is not supported.
- Videos: MP4, MOV, and others. You can view them in lists and import them. Playback uses your device's video player.

</details>

<details>
<summary><b>Build from source</b></summary>
<br>

Open the project in Android Studio, or build it with this command:

```sh
./gradlew assembleDebug
```

To show the map, put a Google Maps SDK for Android API key in `local.properties`. The app builds without a key, but only the markers for your photos appear, without the map itself.

```properties
MAPS_API_KEY=your API key
```

</details>

## <img src="docs/images/mark.svg" width="18" alt=""> License

[Apache License 2.0](LICENSE)

The bundled fonts (Noto Sans JP, Shippori Mincho, and JetBrains Mono) are licensed under the SIL Open Font License 1.1.
