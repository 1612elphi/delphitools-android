![delphitools wordmark](https://raw.githubusercontent.com/1612elphi/delphitools/main/public/heroes/delphi.webp)

<h1 align="center">delphitools for Android</h1>
<p align="center">the open source toolkit for digital creatives</p>

# Overview

delphitools for Android is a collection of over 90 simple, local-only tools that run on your Android phone or tablet and all solve a problem that I, delphi, have personally had. It is the native port of [delphitools](https://github.com/1612elphi/delphitools), implemented in Kotlin and Jetpack Compose.

All tools are completely open source and transparent. They are componentised and modular, and more tools are added on a regular basis.

delphitools is developed under the Zero-Clause BSD license and as such, is freely available for modification and distribution. If you are missing anything, please feel free to submit an issue or pull request.

If you're on a different platform, try the [web version](https://delphi.tools), the [delphitools CLI](https://github.com/1612elphi/delphitools-cli), or the iOS version.

# Rationale

delphitools exists as an answer to online tools that all do one thing, and not particularly well at that. It requires no logins, no paywalls, has no hidden features, no premium service, no social features, runs entirely on your device and doesn't even require an internet connection to function.

# Installation

For local installation, please clone the repository to a destination of your choosing and run the following command to build and install a debug build on a connected device or emulator running Android 11 or later.

```bash
./gradlew installDebug
```

# Included Tools

## Audio & Video (16)

- Audio Atlas
- Audio Extractor
- Audio Normaliser
- Audio Trimmer
- Auto Subtitle
- Frame Extractor
- Subtitle Converter
- Subtitle Studio
- Timecode Calculator
- Video Atlas
- Video Compressor
- Video Muter
- Video to GIF
- Video Trimmer
- Voice Recorder
- Waveform Generator

## Calculators (8)

- Algebra Calculator
- Base Converter
- Crop Factor Calculator
- Expression Builder
- Graph Calculator
- Scientific Calculator
- Time Calculator
- Unit Converter

## Codes (7)

- Barcode Generator
- Braille Converter
- Cipher Decoder
- Encoding Tools
- Morse Code
- NATO Phonetic
- QR Generator

## Colour (12)

- Colour Atlas
- Colour Blindness Simulator
- Colour Camera
- Colour Converter
- Contrast Checker
- Gradient Generator
- Harmony Generator
- Palette Collection
- Palette Extractor
- Palette Generator
- Pixel Picker
- Tailwind Shade Generator

## Dev Tools (8)

- Cron Builder
- HTTP Status
- JSON Formatter
- Meta Tag Generator
- Regex Tester
- Request Builder
- Tailwind Cheat Sheet
- UUID Generator

## Experiments (3)

- IBAN Checker
- Rhyme Finder
- Stupid Units

## Images (20)

- Artwork Enhancer
- Background Remover
- Base64 Image Encoder
- Document Scanner
- Favicon Generator
- Image Atlas
- Image Clipper
- Image Compressor
- Image Converter
- Image De-skewer
- Image Diff
- Image Ditherer
- Image Masker
- Image Splitter
- Image Stitcher
- Image Tracer
- Metadata Stripper
- Paste Image
- Placeholder Generator
- SVG Optimiser

## PDF & Print (11)

- Images to PDF
- Paper Sizes
- PDF Compressor
- PDF Organiser
- PDF Page Numbers
- PDF Preflight
- PDF Rotate & Crop
- PDF to Images
- Print Imposer
- Riso Separator
- Zine Imposer

## Security (4)

- Certificate Decoder
- File Encrypter
- JWT Decoder
- Password Generator

## Social Media (4)

- Matte Generator
- Seamless Scroll Generator
- Social Media Cropper
- Watermarker

## Turbo-nerd Shit (4)

- IPA Transcription
- NFC Reader/Writer
- Recipe Table
- Shavian Transliterator

## Typography (13)

- Document Converter
- Font File Explorer
- Font Subsetter
- Glyph Browser
- Large Type
- Line Height Calculator
- PX to REM
- Text Diff
- Text Editor
- Text Scratchpad
- Typography Calculator
- Unicode Inspector
- Word Counter
