package com.entprep.offline.ui.theme

import androidx.compose.ui.graphics.Color

// Light Palette — Clinical Teal & Slate
val primaryLight = Color(0xFF005B75)
val onPrimaryLight = Color(0xFFFFFFFF)
val primaryContainerLight = Color(0xFFC4E9F8)
val onPrimaryContainerLight = Color(0xFF001F2A)
val secondaryLight = Color(0xFF476270)
val onSecondaryLight = Color(0xFFFFFFFF)
val secondaryContainerLight = Color(0xFFCAE6F7)
val onSecondaryContainerLight = Color(0xFF021E2B)
val tertiaryLight = Color(0xFF5D527C)
val onTertiaryLight = Color(0xFFFFFFFF)
val tertiaryContainerLight = Color(0xFFE4D9FF)
val onTertiaryContainerLight = Color(0xFF1A0F35)
val errorLight = Color(0xFFBA1A1A)
val onErrorLight = Color(0xFFFFFFFF)
val errorContainerLight = Color(0xFFFFDAD6)
val onErrorContainerLight = Color(0xFF410002)
val backgroundLight = Color(0xFFF6F9FB)
val onBackgroundLight = Color(0xFF171C1F)
val surfaceLight = Color(0xFFF6F9FB)
val onSurfaceLight = Color(0xFF171C1F)
val surfaceVariantLight = Color(0xFFDCE4E9)
val onSurfaceVariantLight = Color(0xFF40484D)
val outlineLight = Color(0xFF70787E)
val outlineVariantLight = Color(0xFFC0C8CE)
val surfaceContainerLowestLight = Color(0xFFFFFFFF)
val surfaceContainerLowLight = Color(0xFFF0F4F7)
val surfaceContainerLight = Color(0xFFEAEFF2)
val surfaceContainerHighLight = Color(0xFFE4E9ED)
val surfaceContainerHighestLight = Color(0xFFDEE3E7)

// Dark Palette — Deep Clinical Navy & Cyan
val primaryDark = Color(0xFF7FD1EE)
val onPrimaryDark = Color(0xFF003546)
val primaryContainerDark = Color(0xFF004D64)
val onPrimaryContainerDark = Color(0xFFC4E9F8)
val secondaryDark = Color(0xFFAECCDB)
val onSecondaryDark = Color(0xFF183340)
val secondaryContainerDark = Color(0xFF2F4A58)
val onSecondaryContainerDark = Color(0xFFCAE6F7)
val tertiaryDark = Color(0xFFC8BEEC)
val onTertiaryDark = Color(0xFF2F244B)
val tertiaryContainerDark = Color(0xFF463B63)
val onTertiaryContainerDark = Color(0xFFE4D9FF)
val errorDark = Color(0xFFFFB4AB)
val onErrorDark = Color(0xFF690005)
val errorContainerDark = Color(0xFF93000A)
val onErrorContainerDark = Color(0xFFFFDAD6)
val backgroundDark = Color(0xFF0F1417)
val onBackgroundDark = Color(0xFFDFE3E6)
val surfaceDark = Color(0xFF0F1417)
val onSurfaceDark = Color(0xFFDFE3E6)
val surfaceVariantDark = Color(0xFF40484D)
val onSurfaceVariantDark = Color(0xFFC0C8CE)
val outlineDark = Color(0xFF8A9298)
val outlineVariantDark = Color(0xFF40484D)
val surfaceContainerLowestDark = Color(0xFF0A0F12)
val surfaceContainerLowDark = Color(0xFF171C1F)
val surfaceContainerDark = Color(0xFF1B2023)
val surfaceContainerHighDark = Color(0xFF252B2E)
val surfaceContainerHighestDark = Color(0xFF303639)

// Semantic Medical Feedback Colors
val CorrectGreenLight = Color(0xFF15803D)
val CorrectGreenContainerLight = Color(0xFFDCFCE7)
val CorrectGreenDark = Color(0xFF4ADE80)
val CorrectGreenContainerDark = Color(0xFF14532D)

val WrongRedLight = Color(0xFFB91C1C)
val WrongRedContainerLight = Color(0xFFFEE2E2)
val WrongRedDark = Color(0xFFF87171)
val WrongRedContainerDark = Color(0xFF7F1D1D)

val WarningAmberLight = Color(0xFFB45309)
val WarningAmberContainerLight = Color(0xFFFEF3C7)
val WarningAmberDark = Color(0xFFFBBF24)
val WarningAmberContainerDark = Color(0xFF78350F)

// Subject Badge Colors
val EarColor = Color(0xFF0284C7)
val NoseColor = Color(0xFF7C3AED)
val ThroatColor = Color(0xFFE11D48)
val CustomSubjectColor = Color(0xFF059669)

fun subjectAccentColor(subject: String): Color = when (subject.trim().lowercase()) {
  "ear" -> EarColor
  "nose" -> NoseColor
  "throat" -> ThroatColor
  else -> CustomSubjectColor
}
