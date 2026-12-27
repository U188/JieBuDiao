package com.iduanju.jiebudiao.ui.theme

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object IdjType {
    private fun style(weight: FontWeight, size: Int, height: Int) = TextStyle(
        fontWeight = weight, fontSize = size.sp, lineHeight = height.sp, letterSpacing = 0.sp,
    )

    val masthead = style(FontWeight.ExtraBold, 24, 32)
    val heroTitle = style(FontWeight.Bold, 22, 30)
    val sectionTitle = style(FontWeight.ExtraBold, 19, 26)
    val navigationTitle = style(FontWeight.Bold, 18, 25)
    val category = style(FontWeight.Medium, 15, 22)
    val workTitle = style(FontWeight.Medium, 14, 20)
    val body = style(FontWeight.Normal, 15, 23)
    val action = style(FontWeight.Medium, 14, 20)
    val meta = style(FontWeight.Normal, 12, 17)
    val dockLabel = style(FontWeight.Medium, 12, 16)
    val score = style(FontWeight.Bold, 21, 26).copy(fontStyle = FontStyle.Italic)
    val heroScore = score.copy(fontSize = 30.sp, lineHeight = 34.sp)
    val matchScore = style(FontWeight.SemiBold, 26, 32).copy(fontFeatureSettings = "tnum")
}
