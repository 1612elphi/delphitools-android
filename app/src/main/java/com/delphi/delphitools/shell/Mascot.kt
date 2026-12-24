package com.delphi.delphitools.shell

import androidx.annotation.DrawableRes
import androidx.compose.ui.graphics.Color
import com.delphi.delphitools.R

/** dt-ios Mascot: who the home's tab is named after; a tap on the mascot in the About settings picks the next one. */
enum class Mascot(val toolsName: String, @param:DrawableRes val drawable: Int) {
    Delphi("delphitools", R.drawable.mascot_delphi),
    Emma("emmatools", R.drawable.mascot_emma),
    Alien("⊠≏◐⋚⊶▚tools", R.drawable.mascot_alien_delphi),
    Vito("vitotools", R.drawable.mascot_vito);

    val next get() = entries[(ordinal + 1) % entries.size]

    /** Null: the theme's foreground. */
    val colour: Color? get() = guest?.colour

    /** [colour] as it is drawn on a light or dark ground. */
    fun drawnColour(dark: Boolean): Color? = guest?.drawnColour(dark)

    private val guest get() = launchGuests.firstOrNull { it.drawable == drawable }
}
