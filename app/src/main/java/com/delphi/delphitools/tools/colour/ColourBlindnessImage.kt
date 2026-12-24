package com.delphi.delphitools.tools.colour

import com.delphi.delphitools.colour.ColourBlindness
import com.delphi.delphitools.colour.ColourVision

/** dt-ios ColourBlindnessImage: the vision matrix over every pixel, alpha kept. */
object ColourBlindnessImage {
    /** `pixels` are ARGB, not premultiplied. */
    fun simulate(pixels: IntArray, type: ColourBlindness) = IntArray(pixels.size) { ColourVision.simulate(pixels[it], type) }
}
