# Parity

Tools against dt-ios `Shell/ToolViewController.swift`. iOS lines are the Swift files in `Features/` that share the controller's name prefix; shared core code is not counted.

Status: `todo`, `wip`, `review` (ported, opens on device, awaiting Ruby), `done` (matches iOS).

## Audio & Video

| id | tool | iOS controller | iOS lines | status |
|---|---|---|---:|---|
| `audio-atlas` | Audio Atlas | `AudioAtlasViewController` | 667 | done |
| `audio-extractor` | Audio Extractor | `AudioExtractorViewController` | 156 | done |
| `audio-normaliser` | Audio Normaliser | `AudioNormaliserViewController` | 244 | done |
| `audio-trimmer` | Audio Trimmer | `AudioTrimmerViewController` | 362 | done |
| `auto-subtitle` | Auto Subtitle | `AutoSubtitleViewController` | 644 | done |
| `frame-extractor` | Frame Extractor | `FrameExtractorViewController` | 401 | done |
| `subtitle-converter` | Subtitle Converter | `SubtitleConverterViewController` | 191 | done |
| `subtitle-studio` | Subtitle Studio | `SubtitleStudioViewController` | 758 | done |
| `timecode-calc` | Timecode Calculator | `TimecodeCalcViewController` | 253 | done |
| `video-atlas` | Video Atlas | `VideoAtlasViewController` | 280 | done |
| `video-compressor` | Video Compressor | `VideoCompressorViewController` | 839 | review |
| `video-muter` | Video Muter | `VideoMuterViewController` | 210 | done |
| `video-to-gif` | Video to GIF | `VideoToGIFViewController` | 321 | done |
| `video-trimmer` | Video Trimmer | `VideoTrimmerViewController` | 257 | done |
| `voice-recorder` | Voice Recorder | `VoiceRecorderViewController` | 570 | done |
| `waveform-genny` | Waveform Generator | `WaveformGeneratorViewController` | 263 | done |

## Calculators

| id | tool | iOS controller | iOS lines | status |
|---|---|---|---:|---|
| `algebra-calc` | Algebra Calculator | `AlgebraCalcViewController` | 495 | done |
| `base-converter` | Base Converter | `BaseConverterViewController` | 644 | done |
| `crop-factor` | Crop Factor Calculator | `CropFactorViewController` | 1634 | review |
| `expression-builder` | Expression Builder | `ExpressionBuilderViewController` | 2185 | review |
| `graph-calc` | Graph Calculator | `GraphCalcViewController` | 2073 | done |
| `sci-calc` | Scientific Calculator | `ScientificCalculatorViewController` | 1548 | done |
| `time-calc` | Time Calculator | `TimeCalcViewController` | 1465 | done |
| `unit-converter` | Unit Converter | `UnitConverterViewController` | 1342 | done |

## Codes

| id | tool | iOS controller | iOS lines | status |
|---|---|---|---:|---|
| `code-genny` | Barcode Generator | `BarcodeGeneratorViewController` | 515 | done |
| `braille-converter` | Braille Converter | `BrailleConverterViewController` | 223 | done |
| `decoder` | Cipher Decoder | `CipherDecoderViewController` | 698 | done |
| `encoder` | Encoding Tools | `EncoderViewController` | 435 | done |
| `morse-code` | Morse Code | `MorseCodeViewController` | 278 | done |
| `nato-phonetic` | NATO Phonetic | `NATOPhoneticViewController` | 333 | done |
| `qr-genny` | QR Generator | `QRGeneratorViewController` | 996 | done |

## Colour

| id | tool | iOS controller | iOS lines | status |
|---|---|---|---:|---|
| `colour-atlas` | Colour Atlas | `ColourAtlasViewController` | 318 | done |
| `colorblind-sim` | Colour Blindness Simulator | `ColourBlindnessSimulatorViewController` | 334 | done |
| `colour-camera` | Colour Camera | `ColourCameraViewController` | 949 | done |
| `colour-converter` | Colour Converter | `ColourConverterViewController` | 734 | done |
| `contrast-checker` | Contrast Checker | `ContrastCheckerViewController` | 708 | done |
| `gradient-genny` | Gradient Generator | `GradientGeneratorViewController` | 1724 | done |
| `harmony-genny` | Harmony Generator | `HarmonyGeneratorViewController` | 351 | done |
| `palette-collection` | Palette Collection | `PaletteCollectionViewController` | 829 | done |
| `palette-extractor` | Palette Extractor | `PaletteExtractorViewController` | 1010 | done |
| `palette-genny` | Palette Generator | `PaletteGeneratorViewController` | 719 | done |
| `pixel-picker` | Pixel Picker | `PixelPickerViewController` | 709 | done |
| `tailwind-shades` | Tailwind Shade Generator | `TailwindShadesViewController` | 383 | done |

## Dev Tools

| id | tool | iOS controller | iOS lines | status |
|---|---|---|---:|---|
| `cron-builder` | Cron Builder | `CronBuilderViewController` | 862 | done |
| `http-status` | HTTP Status | `HTTPStatusViewController` | 520 | done |
| `json-formatter` | JSON Formatter | `JSONFormatterViewController` | 1000 | done |
| `meta-tag-genny` | Meta Tag Generator | `MetaTagGeneratorViewController` | 706 | done |
| `regex-tester` | Regex Tester | `RegexTesterViewController` | 517 | done |
| `request-builder` | Request Builder | `RequestBuilderViewController` | 626 | done |
| `tailwind-cheatsheet` | Tailwind Cheat Sheet | `TailwindCheatsheetViewController` | 723 | done |
| `uuid-genny` | UUID Generator | `UUIDGeneratorViewController` | 475 | done |

## Experiments

| id | tool | iOS controller | iOS lines | status |
|---|---|---|---:|---|
| `stupid-units` | Stupid Units | `StupidUnitsViewController` | 382 | review |
| `rhyme-finder` | Rhyme Finder | `RhymeFinderViewController` | 473 | review |
| `iban-checker` | IBAN Checker | `IBANCheckerViewController` | 1030 | review |

## Images

| id | tool | iOS controller | iOS lines | status |
|---|---|---|---:|---|
| `artwork-enhancer` | Artwork Enhancer | `ArtworkEnhancerViewController` | 381 | done |
| `background-remover` | Background Remover | `BackgroundRemoverViewController` | 348 | done |
| `base64-image-encoder` | Base64 Image Encoder | `Base` | 991 | done |
| `document-scanner` | Document Scanner | `DocumentScannerViewController` | 654 | done |
| `favicon-genny` | Favicon Generator | `FaviconGeneratorViewController` | 665 | done |
| `image-atlas` | Image Atlas | `ImageAtlasViewController` | 769 | done |
| `image-clipper` | Image Clipper | `ImageClipperViewController` | 412 | done |
| `image-compressor` | Image Compressor | `ImageCompressorViewController` | 199 | done |
| `image-converter` | Image Converter | `ImageConverterViewController` | 754 | done |
| `image-deskewer` | Image De-skewer | `ImageDeskewerViewController` | 778 | done |
| `image-diff` | Image Diff | `ImageDiffViewController` | 916 | review |
| `image-ditherer` | Image Ditherer | `ImageDithererViewController` | 1017 | review |
| `image-masker` | Image Masker | `ImageMaskerViewController` | 843 | done |
| `image-splitter` | Image Splitter | `ImageSplitterViewController` | 380 | done |
| `image-stitcher` | Image Stitcher | `ImageStitcherViewController` | 1385 | done |
| `image-tracer` | Image Tracer | `ImageTracerViewController` | 500 | done |
| `metadata-stripper` | Metadata Stripper | `MetadataStripperViewController` | 486 | done |
| `paste-image` | Paste Image | `PasteImageViewController` | 325 | done |
| `placeholder-genny` | Placeholder Generator | `PlaceholderGeneratorViewController` | 382 | done |
| `svg-optimiser` | SVG Optimiser | `SVGOptimiserViewController` | 147 | done |

## PDF & Print

| id | tool | iOS controller | iOS lines | status |
|---|---|---|---:|---|
| `image-to-pdf` | Images to PDF | `ImageToPDFViewController` | 468 | done |
| `paper-sizes` | Paper Sizes | `PaperSizesViewController` | 354 | done |
| `pdf-compressor` | PDF Compressor | `PDFCompressorViewController` | 180 | done |
| `pdf-organiser` | PDF Organiser | `PDFOrganiserViewController` | 391 | done |
| `pdf-page-numberer` | PDF Page Numbers | `PDFPageNumbererViewController` | 620 | done |
| `pdf-preflight` | PDF Preflight | `PDFPreflightViewController` | 402 | done |
| `pdf-rotate-crop` | PDF Rotate & Crop | `PDFRotateCropViewController` | 487 | done |
| `pdf-to-images` | PDF to Images | `ImageToPDFViewController` | 701 | review |
| `imposer` | Print Imposer | `ImposerViewController` | 567 | done |
| `riso-separator` | Riso Separator | `RisoSeparatorViewController` | 1470 | review |
| `zine-imposer` | Zine Imposer | `ZineImposerViewController` | 938 | done |

## Security

| id | tool | iOS controller | iOS lines | status |
|---|---|---|---:|---|
| `cert-decoder` | Certificate Decoder | `CertDecoderViewController` | 1281 | review |
| `file-encrypter` | File Encrypter | `FileEncrypterViewController` | 924 | review |
| `jwt-decoder` | JWT Decoder | `JWTDecoderViewController` | 402 | done |
| `password-genny` | Password Generator | `PasswordGeneratorViewController` | 652 | done |

## Social Media

| id | tool | iOS controller | iOS lines | status |
|---|---|---|---:|---|
| `matte-generator` | Matte Generator | `MatteGeneratorViewController` | 600 | done |
| `scroll-generator` | Seamless Scroll Generator | `ScrollGeneratorViewController` | 579 | done |
| `social-cropper` | Social Media Cropper | `SocialCropperViewController` | 589 | done |
| `watermarker` | Watermarker | `WatermarkerViewController` | 528 | done |

## Turbo-nerd Shit

| id | tool | iOS controller | iOS lines | status |
|---|---|---|---:|---|
| `ipa-transcriber` | IPA Transcription | `IPATranscriberViewController` | 249 | done |
| `nfc-reader-writer` | NFC Reader/Writer | `NFCReaderWriterViewController` | 595 | done |
| `recipe-table` | Recipe Table | `RecipeTableViewController` | 2154 | review |
| `shavian-transliterator` | Shavian Transliterator | `ShavianTransliteratorViewController` | 545 | done |

## Typography

| id | tool | iOS controller | iOS lines | status |
|---|---|---|---:|---|
| `doc-converter` | Document Converter | `DocConverterViewController` | 1136 | done |
| `font-explorer` | Font File Explorer | `FontExplorerViewController` | 364 | done |
| `font-subsetter` | Font Subsetter | `FontSubsetterViewController` | 4283 | review |
| `glyph-browser` | Glyph Browser | `GlyphBrowserViewController` | 389 | done |
| `large-type` | Large Type | `LargeTypeViewController` | 921 | done |
| `line-height-calc` | Line Height Calculator | `LineHeightCalcViewController` | 447 | done |
| `px-to-rem` | PX to REM | `PxToRemViewController` | 318 | done |
| `text-diff` | Text Diff | `TextDiffViewController` | 607 | done |
| `text-editor` | Text Editor | `TextEditorViewController` | 604 | done |
| `markdown-writer` | Text Scratchpad | `TextScratchpadViewController` | 549 | done |
| `typo-calc` | Typography Calculator | `TypoCalcViewController` | 527 | done |
| `unicode-inspector` | Unicode Inspector | `UnicodeInspectorViewController` | 1251 | review |
| `word-counter` | Word Counter | `WordCounterViewController` | 398 | done |

## Extensions

| iOS | Android | status |
|---|---|---|
| Shortcuts intents | none, out of scope | - |
| App shortcuts, QS tiles | none, out of scope | - |
| Share extension | share target (`ACTION_SEND` intent filter) | review |
| Widgets | shaped bitmap widgets: Quick Launch, Tool Grid, Colour of the Day, Palette, plus Pinned Code, Scratchpad and four dual world clocks (Two Dials, Boarding Pass, Split-flap Board, Overlap Ruler) | review |
| Workflows | tool chains, port of `Features/Workflows` (1,152 iOS lines) | review |
| Settings | the tabbed property sheet over `settings/AppSettings.kt`; exports and QR codes move between web, iOS and Android | review |
| Experiments page | `shell/ExperimentsPage.kt` | review |
| Changelog | `assets/changelog.json`, copied from iOS | review |
| Background jobs | foreground service with a progress notification | review |

## Not ported

| tool | where it exists | reason |
|---|---|---|
| Font Installer | iOS | Android apps cannot install system fonts |
| Substrata, Errata, Schemata, Screen Recorder | web | not in the iOS app |
| MOV output of the video tools | iOS | `MediaMuxer` writes MP4 only |
| Generic CMYK press in Colour Converter | iOS | Apple's profile, not redistributable |
| Live page edges in Document Scanner | iOS | the corners are found after capture |
| Encoding WOFF2 in Font Subsetter | web | no Brotli encoder, as on iOS |
