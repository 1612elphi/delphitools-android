package com.delphi.delphitools.shell

import androidx.annotation.DrawableRes
import com.delphi.delphitools.R

// dt-ios Core/Models/Tool.swift ToolCategory, in CategoryOrderStore.defaultOrder; icons for its SF Symbols
enum class ToolCategory(val id: String, val title: String, @DrawableRes val icon: Int) {
    SocialMedia("social-media", "Social Media", R.drawable.pencil_share),
    Colour("colour", "Colour", R.drawable.pencil_palette),
    Images("images", "Images", R.drawable.pencil_image),
    AudioVideo("audio-video", "Audio & Video", R.drawable.pencil_clapperboard),
    Typography("typography", "Typography", R.drawable.pencil_type),
    Pdf("pdf", "PDF & Print", R.drawable.pencil_file),
    DevTools("dev-tools", "Dev Tools", R.drawable.pencil_wrench),
    Codes("codes", "Codes", R.drawable.pencil_qr_code),
    Security("security", "Security", R.drawable.pencil_lock),
    Calculators("calculators", "Calculators", R.drawable.pencil_variable),
    TurboNerd("turbo-nerd", "Turbo-nerd Shit", R.drawable.pencil_brain),

    /** On its own page; never in the saved order. */
    Experiments("experiments", "Experiments", R.drawable.pencil_flask_conical);

    companion object {
        val ordered = entries - Experiments

        /** dt-ios CategoryOrderStore.menuOrder: alphabetical until the order is changed, then the experiments. */
        fun menuOrder(order: List<ToolCategory>, experiments: Boolean): List<ToolCategory> =
            (if (order == ordered) order.sortedBy { it.title.lowercase() } else order) + listOfNotNull(Experiments.takeIf { experiments })
    }
}

/** One registry entry; `icon` is the iOS drawn icon. */
class Tool(
    val id: String,
    val name: String,
    val description: String,
    @DrawableRes val icon: Int,
    val category: ToolCategory,
)

// dt-ios Core/ToolRegistry.swift; descriptions are the existing iOS strings
val allTools: List<Tool> = listOf(
    Tool("audio-atlas", "Audio Atlas", "Everything about one audio file, on one page", R.drawable.pencil_audio_lines, ToolCategory.AudioVideo),
    Tool("audio-extractor", "Audio Extractor", "Extract the audio out of a video file", R.drawable.pencil_file_audio, ToolCategory.AudioVideo),
    Tool("audio-normaliser", "Audio Normaliser", "Normalise audio loudness", R.drawable.pencil_gauge, ToolCategory.AudioVideo),
    Tool("audio-trimmer", "Audio Trimmer", "Cut and fade audio, export as WAV", R.drawable.pencil_scissors, ToolCategory.AudioVideo),
    Tool("auto-subtitle", "Auto Subtitle", "Transcribe audio and video to subtitles", R.drawable.pencil_captions, ToolCategory.AudioVideo),
    Tool("frame-extractor", "Frame Extractor", "Grab stills and contact sheets from video", R.drawable.pencil_film, ToolCategory.AudioVideo),
    Tool("subtitle-converter", "Subtitle Converter", "Convert, shift and rescale SRT and VTT subtitles", R.drawable.pencil_captions, ToolCategory.AudioVideo),
    Tool("subtitle-studio", "Subtitle Studio", "Burn subtitles to video", R.drawable.pencil_subtitles, ToolCategory.AudioVideo),
    Tool("timecode-calc", "Timecode Calculator", "Add and subtract timecodes, drop-frame aware", R.drawable.pencil_clock, ToolCategory.AudioVideo),
    Tool("video-atlas", "Video Atlas", "Everything about one video file", R.drawable.pencil_clapperboard, ToolCategory.AudioVideo),
    Tool("video-compressor", "Video Compressor", "Shrink a video to fit within a size limit", R.drawable.pencil_shrink, ToolCategory.AudioVideo),
    Tool("video-muter", "Video Muter", "Strip the audio from a video", R.drawable.pencil_volume_x, ToolCategory.AudioVideo),
    Tool("video-to-gif", "Video to GIF", "Turn video clips into looping GIFs", R.drawable.pencil_clapperboard, ToolCategory.AudioVideo),
    Tool("video-trimmer", "Video Trimmer", "Cut a video in/out style", R.drawable.pencil_scissors, ToolCategory.AudioVideo),
    Tool("voice-recorder", "Voice Recorder", "Record voice memos", R.drawable.pencil_mic, ToolCategory.AudioVideo),
    Tool("waveform-genny", "Waveform Generator", "Render audio waveforms as PNG or SVG", R.drawable.pencil_audio_waveform, ToolCategory.AudioVideo),

    Tool("algebra-calc", "Algebra Calculator", "Symbolic algebra: simplify, factor, solve, derivatives", R.drawable.pencil_variable, ToolCategory.Calculators),
    Tool("base-converter", "Base Converter", "Convert between decimal, hex, binary, and octal", R.drawable.pencil_binary, ToolCategory.Calculators),
    Tool("crop-factor", "Crop Factor Calculator", "Convert focal length and aperture between sensors", R.drawable.pencil_aperture, ToolCategory.Calculators),
    Tool("expression-builder", "Expression Builder", "Build expressions on a keypad and copy it as LaTeX", R.drawable.pencil_sigma, ToolCategory.Calculators),
    Tool("graph-calc", "Graph Calculator", "Plot and visualise mathematical functions", R.drawable.pencil_line_chart, ToolCategory.Calculators),
    Tool("sci-calc", "Scientific Calculator", "Full-featured scientific calculator with history", R.drawable.pencil_calculator, ToolCategory.Calculators),
    Tool("time-calc", "Time Calculator", "Unix timestamps, date arithmetic, timezone conversion", R.drawable.pencil_clock, ToolCategory.Calculators),
    Tool("unit-converter", "Unit Converter", "Convert between units of length, weight, data, and more", R.drawable.pencil_scale, ToolCategory.Calculators),

    Tool("code-genny", "Barcode Generator", "Generate Data Matrix, Aztec, PDF417, Code 128, EAN-13, and more", R.drawable.pencil_barcode, ToolCategory.Codes),
    Tool("braille-converter", "Braille Converter", "Turn text into Braille cells", R.drawable.pencil_grip_vertical, ToolCategory.Codes),
    Tool("decoder", "Cipher Decoder", "Decode classical ciphers manually or auto-detect the cipher", R.drawable.pencil_key_round, ToolCategory.Codes),
    Tool("encoder", "Encoding Tools", "Base64, URL encoding, and hash generation", R.drawable.pencil_file_code, ToolCategory.Codes),
    Tool("morse-code", "Morse Code", "Encode, decode and play Morse code", R.drawable.pencil_radio, ToolCategory.Codes),
    Tool("nato-phonetic", "NATO Phonetic", "Translate text to NATO or DIN-5009 calls", R.drawable.pencil_radio_tower, ToolCategory.Codes),
    Tool("qr-genny", "QR Generator", "Generate styled QR codes with custom colours, shapes, and logos", R.drawable.pencil_qr_code, ToolCategory.Codes),

    Tool("colour-atlas", "Colour Atlas", "Everything about one colour, on one page", R.drawable.pencil_swatch_book, ToolCategory.Colour),
    Tool("colorblind-sim", "Colour Blindness Simulator", "Simulate how colours appear to colour blind users", R.drawable.pencil_eye, ToolCategory.Colour),
    Tool("colour-camera", "Colour Camera", "Pick colours and extract palettes from the camera", R.drawable.pencil_aperture, ToolCategory.Colour),
    Tool("colour-converter", "Colour Converter", "Convert between colour formats", R.drawable.pencil_pipette, ToolCategory.Colour),
    Tool("contrast-checker", "Contrast Checker", "Check WCAG colour contrast compliance", R.drawable.pencil_contrast, ToolCategory.Colour),
    Tool("gradient-genny", "Gradient Generator", "Create linear, corner, and mesh gradients", R.drawable.pencil_blend, ToolCategory.Colour),
    Tool("harmony-genny", "Harmony Generator", "Generate colour harmonies", R.drawable.pencil_rainbow, ToolCategory.Colour),
    Tool("palette-collection", "Palette Collection", "Browse curated colour palettes", R.drawable.pencil_library, ToolCategory.Colour),
    Tool("palette-extractor", "Palette Extractor", "Extract colour palettes from images", R.drawable.pencil_palette, ToolCategory.Colour),
    Tool("palette-genny", "Palette Generator", "Generate beautiful colour palettes", R.drawable.pencil_pen_line, ToolCategory.Colour),
    Tool("pixel-picker", "Pixel Picker", "Sample colours from any image with a zoom loupe", R.drawable.pencil_crosshair, ToolCategory.Colour),
    Tool("tailwind-shades", "Tailwind Shade Generator", "Generate Tailwind colour scales", R.drawable.pencil_wind, ToolCategory.Colour),

    Tool("cron-builder", "Cron Builder", "Build a cron expression field by field or decode one", R.drawable.pencil_calendar_clock, ToolCategory.DevTools),
    Tool("http-status", "HTTP Status", "Search HTTP status codes with phrases and spec references", R.drawable.pencil_server, ToolCategory.DevTools),
    Tool("json-formatter", "JSON Formatter", "Format or minify JSON or look at it", R.drawable.pencil_braces, ToolCategory.DevTools),
    Tool("meta-tag-genny", "Meta Tag Generator", "Generate HTML meta tags", R.drawable.pencil_tag, ToolCategory.DevTools),
    Tool("regex-tester", "Regex Tester", "Test regular expressions", R.drawable.pencil_regex, ToolCategory.DevTools),
    Tool("request-builder", "Request Builder", "Compose a cURL or HTTP request", R.drawable.pencil_terminal, ToolCategory.DevTools),
    Tool("tailwind-cheatsheet", "Tailwind Cheat Sheet", "Quick reference for Tailwind classes", R.drawable.pencil_book_open, ToolCategory.DevTools),
    Tool("uuid-genny", "UUID Generator", "Generate bulk UUID v4 or v7 and Nano IDs", R.drawable.pencil_fingerprint, ToolCategory.DevTools),

    Tool("artwork-enhancer", "Artwork Enhancer", "Add colour noise overlay to artwork", R.drawable.pencil_sparkles, ToolCategory.Images),
    Tool("background-remover", "Background Remover", "Remove backgrounds from images automatically", R.drawable.pencil_eraser, ToolCategory.Images),
    Tool("base64-image-encoder", "Base64 Image Encoder", "Convert images to Base64 strings for CSS/HTML embedding", R.drawable.pencil_file_code, ToolCategory.Images),
    Tool("document-scanner", "Document Scanner", "Scan documents with edge detection and OCR", R.drawable.pencil_scan_line, ToolCategory.Images),
    Tool("favicon-genny", "Favicon Generator", "Generate favicons from any image", R.drawable.pencil_image, ToolCategory.Images),
    Tool("image-atlas", "Image Atlas", "Everything about one image, on one page", R.drawable.pencil_image, ToolCategory.Images),
    Tool("image-clipper", "Image Clipper", "Trim transparent edges from PNGs", R.drawable.pencil_crop, ToolCategory.Images),
    Tool("image-compressor", "Image Compressor", "Shrink JPEG, WebP, PNG and AVIF files", R.drawable.pencil_shrink, ToolCategory.Images),
    Tool("image-converter", "Image Converter", "Convert between PNG, JPEG, HEIC, GIF, BMP, and TIFF", R.drawable.pencil_refresh_cw, ToolCategory.Images),
    Tool("image-deskewer", "Image De-skewer", "Straighten an image by the corners", R.drawable.pencil_vector_square, ToolCategory.Images),
    Tool("image-diff", "Image Diff", "Compare two images", R.drawable.pencil_diff, ToolCategory.Images),
    Tool("image-ditherer", "Image Ditherer", "Dither images to few colours to save space", R.drawable.pencil_grip, ToolCategory.Images),
    Tool("image-masker", "Image Masker", "Cut images into shapes", R.drawable.pencil_shapes, ToolCategory.Images),
    Tool("image-splitter", "Image Splitter", "Split images into tiles", R.drawable.pencil_scissors, ToolCategory.Images),
    Tool("image-stitcher", "Image Stitcher", "Stitch multiple images into a mosaic or grid", R.drawable.pencil_combine, ToolCategory.Images),
    Tool("image-tracer", "Image Tracer", "Trace raster images to SVG vectors", R.drawable.pencil_scan_line, ToolCategory.Images),
    Tool("metadata-stripper", "Metadata Stripper", "Strip EXIF and GPS metadata from images", R.drawable.pencil_shield_check, ToolCategory.Images),
    Tool("paste-image", "Paste Image", "Paste an image from your clipboard and save it", R.drawable.pencil_clipboard_paste, ToolCategory.Images),
    Tool("placeholder-genny", "Placeholder Generator", "Generate placeholder images", R.drawable.pencil_layout_grid, ToolCategory.Images),
    Tool("svg-optimiser", "SVG Optimiser", "Optimise and minify SVG files", R.drawable.pencil_file_image, ToolCategory.Images),

    Tool("image-to-pdf", "Images to PDF", "Turn images into a PDF", R.drawable.pencil_file_image, ToolCategory.Pdf),
    Tool("paper-sizes", "Paper Sizes", "Reference for paper dimensions", R.drawable.pencil_file_text, ToolCategory.Pdf),
    Tool("pdf-compressor", "PDF Compressor", "Shrink PDF filesizes", R.drawable.pencil_shrink, ToolCategory.Pdf),
    Tool("pdf-organiser", "PDF Organiser", "Merge, split and rearrange PDF pages", R.drawable.pencil_file_stack, ToolCategory.Pdf),
    Tool("pdf-page-numberer", "PDF Page Numbers", "Add page numbers or stamps to documents", R.drawable.pencil_file_digit, ToolCategory.Pdf),
    Tool("pdf-preflight", "PDF Preflight", "Analyse PDFs for print-readiness issues", R.drawable.pencil_file_search, ToolCategory.Pdf),
    Tool("pdf-rotate-crop", "PDF Rotate & Crop", "Rotate or crop pages or entire documents", R.drawable.pencil_crop, ToolCategory.Pdf),
    Tool("pdf-to-images", "PDF to Images", "Turn PDF pages into images", R.drawable.pencil_images, ToolCategory.Pdf),
    Tool("imposer", "Print Imposer", "Impose PDF pages for booklet, saddle-stitch, and N-up printing", R.drawable.pencil_layers, ToolCategory.Pdf),
    Tool("riso-separator", "Riso Separator", "Split an image into spot colour layers for risograph printing", R.drawable.pencil_printer, ToolCategory.Pdf),
    Tool("zine-imposer", "Zine Imposer", "Create 8-page mini-zine imposition layouts", R.drawable.pencil_book_open, ToolCategory.Pdf),

    Tool("cert-decoder", "Certificate Decoder", "Decode X509 certs, chains and signing requests", R.drawable.pencil_file_badge, ToolCategory.Security),
    Tool("file-encrypter", "File Encrypter", "Encrypt or decrypt files", R.drawable.pencil_file_lock, ToolCategory.Security),
    Tool("jwt-decoder", "JWT Decoder", "Decode a JWT's header, payload & claims", R.drawable.pencil_key_square, ToolCategory.Security),
    Tool("password-genny", "Password Generator", "Generate strong passwords or multi-word passphrases", R.drawable.pencil_key_square, ToolCategory.Security),

    Tool("matte-generator", "Matte Generator", "Put non-square images on a square matte", R.drawable.pencil_square, ToolCategory.SocialMedia),
    Tool("scroll-generator", "Seamless Scroll Generator", "Split images for Instagram carousel scrolls", R.drawable.pencil_gallery_vertical, ToolCategory.SocialMedia),
    Tool("social-cropper", "Social Media Cropper", "Crop images for Instagram, Bluesky & Threads", R.drawable.pencil_crop, ToolCategory.SocialMedia),
    Tool("watermarker", "Watermarker", "Add watermarks to images", R.drawable.pencil_stamp, ToolCategory.SocialMedia),

    Tool("ipa-transcriber", "IPA Transcription", "Transcribe English text into IPA", R.drawable.pencil_ear, ToolCategory.TurboNerd),
    Tool("nfc-reader-writer", "NFC Reader/Writer", "Read and write NFC tags", R.drawable.pencil_audio_lines, ToolCategory.TurboNerd),
    Tool("recipe-table", "Recipe Table", "Write a recipe as a Cooking for Engineers table", R.drawable.pencil_chef_hat, ToolCategory.TurboNerd),
    Tool("shavian-transliterator", "Shavian Transliterator", "Transliterate English text to the Shavian alphabet", R.drawable.pencil_languages, ToolCategory.TurboNerd),

    Tool("stupid-units", "Stupid Units", "Convert between bananas, Waleses and Warhols", R.drawable.pencil_banana, ToolCategory.Experiments),
    Tool("rhyme-finder", "Rhyme Finder", "Find English words that rhyme", R.drawable.pencil_ear, ToolCategory.Experiments),
    Tool("iban-checker", "IBAN Checker", "Check an IBAN and/or BIC", R.drawable.pencil_landmark, ToolCategory.Experiments),

    Tool("doc-converter", "Document Converter", "Convert documents between Markdown, HTML, Word, LaTeX, EPUB and more", R.drawable.pencil_file_type_2, ToolCategory.Typography),
    Tool("font-explorer", "Font File Explorer", "Explore font file contents", R.drawable.pencil_file_type, ToolCategory.Typography),
    Tool("font-subsetter", "Font Subsetter", "Subset fonts to only the characters you need", R.drawable.pencil_scissors_line_dashed, ToolCategory.Typography),
    Tool("glyph-browser", "Glyph Browser", "Browse unicode glyphs", R.drawable.pencil_type, ToolCategory.Typography),
    Tool("large-type", "Large Type", "Text, but big", R.drawable.pencil_case_upper, ToolCategory.Typography),
    Tool("line-height-calc", "Line Height Calculator", "Calculate optimal line heights", R.drawable.pencil_type, ToolCategory.Typography),
    Tool("px-to-rem", "PX to REM", "Convert pixels to rem units", R.drawable.pencil_ruler, ToolCategory.Typography),
    Tool("text-diff", "Text Diff", "Compare two texts and highlight differences", R.drawable.pencil_git_compare, ToolCategory.Typography),
    Tool("text-editor", "Text Editor", "Distraction-free Markdown writer", R.drawable.pencil_pen_line, ToolCategory.Typography),
    Tool("markdown-writer", "Text Scratchpad", "Text editor with manipulation tools", R.drawable.pencil_pen_line, ToolCategory.Typography),
    Tool("typo-calc", "Typography Calculator", "Convert between typographic units", R.drawable.pencil_hash, ToolCategory.Typography),
    Tool("unicode-inspector", "Unicode Inspector", "Reveal hidden and lookalike Unicode characters", R.drawable.pencil_scan_text, ToolCategory.Typography),
    Tool("word-counter", "Word Counter", "Count words, characters and more", R.drawable.pencil_book_open, ToolCategory.Typography),
)

/** The ported tools; the home, the fan, search, favourites and recents list only these. */
val tools: List<Tool> = allTools.filter { it.id in toolPages }

// iOS debug builds only; the shell shows it in every build
val canonGallery = Tool("canon-gallery", "Canon Gallery", "Every canon component", R.drawable.pencil_grid_3x3, ToolCategory.DevTools)

/** The Workflows page, opened like a tool; in no list of tools, so the fan and search skip it. */
val workflowsTool = Tool("workflows", "Workflows", "Execute multi-tool sequences", R.drawable.pencil_workflow, ToolCategory.DevTools)

/** The Experiments page, opened like a tool, as [workflowsTool]. */
val experimentsTool = Tool("experiments", "Experiments", "Alien Delphi's Experiments", R.drawable.pencil_flask_conical, ToolCategory.Experiments)

val greatestHits = listOf(workflowsTool) + listOf("qr-genny", "auto-subtitle", "background-remover").mapNotNull { id -> tools.firstOrNull { it.id == id } }

fun toolWithId(id: String): Tool? = when (id) {
    canonGallery.id -> canonGallery
    workflowsTool.id -> workflowsTool
    experimentsTool.id -> experimentsTool
    else -> allTools.firstOrNull { it.id == id }
}

fun toolsIn(category: ToolCategory): List<Tool> = tools.filter { it.category == category }

/** Each category in `order` that has a ported tool, with its tools. */
fun shownCategories(order: List<ToolCategory>): List<Pair<ToolCategory, List<Tool>>> =
    order.map { it to toolsIn(it) }.filter { it.second.isNotEmpty() }

// dt-ios ToolRegistry searchKeywords
private val searchKeywords: Map<String, List<String>> = mapOf(
    "base-converter" to listOf("binary", "octal", "decimal", "hexadecimal"),
    "crop-factor" to listOf("sensor", "lens", "full frame", "focal length", "aperture", "camera"),
    "expression-builder" to listOf("LaTeX", "Typst", "MathML", "equation", "formula"),
    "code-genny" to listOf("barcode", "EAN", "UPC", "Code 128"),
    "encoder" to listOf("base64", "URL encode", "hash", "SHA", "MD5"),
    "qr-genny" to listOf("QR code", "barcode", "scan"),
    "colorblind-sim" to listOf("deuteranopia", "protanopia", "tritanopia", "accessibility", "a11y"),
    "colour-camera" to listOf("eyedropper", "color picker", "sample"),
    "colour-converter" to listOf("hex", "rgb", "hsl", "oklch", "color", "cmyk"),
    "contrast-checker" to listOf("WCAG", "accessibility", "a11y"),
    "tailwind-shades" to listOf("css", "design tokens"),
    "meta-tag-genny" to listOf("SEO", "open graph", "twitter card", "og:image"),
    "regex-tester" to listOf("regular expression", "pattern match"),
    "background-remover" to listOf("cutout", "transparent", "remove bg"),
    "favicon-genny" to listOf("icon", "website", "tab icon"),
    "image-clipper" to listOf("crop", "transparent", "PNG", "trim"),
    "image-diff" to listOf("compare", "difference", "onion skin", "swipe", "pixel", "regression"),
    "image-ditherer" to listOf("dither", "Floyd-Steinberg", "Atkinson", "Bayer", "halftone", "1-bit", "retro"),
    "image-stitcher" to listOf("stitch", "mosaic", "combine", "merge", "collage", "grid"),
    "image-tracer" to listOf("vectorise", "bitmap to vector", "trace"),
    "paste-image" to listOf("clipboard", "save image"),
    "placeholder-genny" to listOf("dummy image", "wireframe"),
    "svg-optimiser" to listOf("minify", "compress", "vector"),
    "riso-separator" to listOf("risograph", "spot colour", "separation", "halftone", "plates"),
    "cert-decoder" to listOf("X.509", "PEM", "SSL", "TLS", "CSR"),
    "file-encrypter" to listOf("age", "encrypt", "decrypt", "passphrase", "X25519", "scrypt"),
    "social-cropper" to listOf("instagram", "twitter", "facebook", "resize"),
    "nfc-reader-writer" to listOf("NFC", "NDEF", "tag"),
    "recipe-table" to listOf("cooking", "ClaraScript", "Cooking for Engineers"),
    "shavian-transliterator" to listOf("Shaw alphabet", "transliterate"),
    "stupid-units" to listOf("banana", "Smoot", "Wales", "Warhol", "football field"),
    "rhyme-finder" to listOf("rhyme", "poetry", "lyrics", "near rhyme"),
    "iban-checker" to listOf("IBAN", "BIC", "SWIFT", "bank code", "Bankleitzahl"),
    "font-subsetter" to listOf("woff", "ttf", "otf", "unicode-range", "@font-face", "webfont"),
    "px-to-rem" to listOf("pixel", "em", "css", "web"),
    "text-diff" to listOf("compare", "diff", "merge"),
    "unicode-inspector" to listOf("zero width", "homoglyph", "confusable", "bidi", "NFC", "invisible"),
)

// dt-ios ToolRegistry isBeta
val Tool.isBeta get() = id == "background-remover"

// dt-ios ToolRegistry alsoTry
val Tool.alsoTry get() = if (id == "colour-camera") toolWithId("pixel-picker") else null

/** dt-ios ToolRegistry.search: name, description, category or a keyword contains the query, ignoring case. */
fun searchTools(query: String, experiments: Boolean = true): List<Tool> {
    val searched = if (experiments) tools else tools.filter { it.category != ToolCategory.Experiments }
    if (query.isEmpty()) return searched
    return searched.filter { tool ->
        listOf(tool.name, tool.description, tool.category.title).plus(searchKeywords[tool.id].orEmpty())
            .any { it.contains(query, ignoreCase = true) }
    }
}
