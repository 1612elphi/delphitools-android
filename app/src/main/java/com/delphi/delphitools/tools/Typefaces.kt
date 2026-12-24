package com.delphi.delphitools.tools

import android.content.Context
import android.graphics.Typeface
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.createFontFamilyResolver

/** dt-ios UIFont.delphi and delphiMono: one of the app's families for a tool that draws on a platform canvas. */
fun FontFamily.typeface(context: Context, weight: FontWeight): Typeface =
    createFontFamilyResolver(context).resolve(this, weight).value as Typeface
