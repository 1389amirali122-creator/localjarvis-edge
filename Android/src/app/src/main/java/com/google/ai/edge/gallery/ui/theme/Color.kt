/*
 * Copyright 2025 Google LLC
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.google.ai.edge.gallery.ui.theme

import androidx.compose.ui.graphics.Color

// LocalJarvis: brand palette. Cyan (#37DCF2) primary on a dark navy (#0F1A2E) base, with a
// supporting cyan-glow gradient. These are referenced by the dark color scheme overrides below
// and by the LocalJarvis-specific chat bubble colors in `Theme.kt`.
val jarvisCyan = Color(0xFF37DCF2)
val jarvisCyanDim = Color(0xFF1FA9BD)
val jarvisCyanDeep = Color(0xFF0B6E7E)
val jarvisDarkNavy = Color(0xFF0F1A2E)
val jarvisDarkNavySurface = Color(0xFF16223A)
val jarvisDarkNavySurfaceHigh = Color(0xFF1E2C49)
val jarvisDarkNavyOutline = Color(0xFF38486B)
val jarvisUserBubble = Color(0xFF1E7896)
val jarvisAgentBubble = Color(0xFF16223A)
val jarvisLinkCyan = Color(0xFF6FE3F4)

val primaryLight = Color(0xFF0B57D0)
val onPrimaryLight = Color(0xFFFFFFFF)
val primaryContainerLight = Color(0xFFD3E3FD)
val onPrimaryContainerLight = Color(0xFF0842A0)
val secondaryLight = Color(0xFF00639B)
val onSecondaryLight = Color(0xFFFFFFFF)
val secondaryContainerLight = Color(0xFFC2E7FF)
val onSecondaryContainerLight = Color(0xFF004A77)
val tertiaryLight = Color(0xFF146C2E)
val onTertiaryLight = Color(0xFFFFFFFF)
val tertiaryContainerLight = Color(0xFFC4EED0)
val onTertiaryContainerLight = Color(0xFF0F5223)
val errorLight = Color(0xFFB3261E)
val onErrorLight = Color(0xFFFFFFFF)
val errorContainerLight = Color(0xFFF9DEDC)
val onErrorContainerLight = Color(0xFF8C1D18)
val backgroundLight = Color(0xFFFFFFFF)
val onBackgroundLight = Color(0xFF1F1F1F)
val surfaceLight = Color(0xFFFFFFFF)
val onSurfaceLight = Color(0xFF1F1F1F)
val surfaceVariantLight = Color(0xFFE1E3E1)
val onSurfaceVariantLight = Color(0xFF444746)
val surfaceContainerLowestLight = Color(0xFFFFFFFF)
val surfaceContainerLowLight = Color(0xFFF8FAFD)
val surfaceContainerLight = Color(0xFFF0F4F9)
val surfaceContainerHighLight = Color(0xFFE9EEF6)
val surfaceContainerHighestLight = Color(0xFFDDE3EA)
val inverseSurfaceLight = Color(0xFF303030)
val inverseOnSurfaceLight = Color(0xFFF2F2F2)
val outlineLight = Color(0xFF747775)
val outlineVariantLight = Color(0xFFC4C7C5)
val inversePrimaryLight = Color(0xFFA8C7FA)
val surfaceDimLight = Color(0xFFD3DBE5)
val surfaceBrightLight = Color(0xFFFFFFFF)
val scrimLight = Color(0xFF000000)

// LocalJarvis: dark theme overridden to the Jarvis palette — cyan primary on dark navy. The
// upstream blue-on-black dark scheme values are preserved above as `*DarkUpstream` for anyone
// who wants to revert. Only the semantic color slots that the Compose MaterialTheme reads are
// remapped; the rest of the app continues to use the upstream color tokens for light theme and
// for surface containers that don't need to match the brand.
val primaryDarkUpstream = Color(0xFFA8C7FA)
val onPrimaryDarkUpstream = Color(0xFF062E6F)
val primaryContainerDarkUpstream = Color(0xFF0842A0)
val onPrimaryContainerDarkUpstream = Color(0xFFD3E3FD)
val backgroundDarkUpstream = Color(0xFF131314)
val surfaceDarkUpstream = Color(0xFF131314)

val primaryDark = jarvisCyan
val onPrimaryDark = jarvisDarkNavy
val primaryContainerDark = jarvisCyanDeep
val onPrimaryContainerDark = jarvisCyan
val secondaryDark = Color(0xFF7FCFFF)
val onSecondaryDark = Color(0xFF003355)
val secondaryContainerDark = Color(0xFF004A77)
val onSecondaryContainerDark = Color(0xFFC2E7FF)
val tertiaryDark = Color(0xFF6DD58C)
val onTertiaryDark = Color(0xFF0A3818)
val tertiaryContainerDark = Color(0xFF0F5223)
val onTertiaryContainerDark = Color(0xFFC4EED0)
val errorDark = Color(0xFFF2B8B5)
val onErrorDark = Color(0xFF601410)
val errorContainerDark = Color(0xFF8C1D18)
val onErrorContainerDark = Color(0xFFF9DEDC)
val backgroundDark = jarvisDarkNavy
val onBackgroundDark = Color(0xFFE3E9F2)
val surfaceDark = jarvisDarkNavy
val onSurfaceDark = Color(0xFFE3E9F2)
val surfaceVariantDark = jarvisDarkNavyOutline
val onSurfaceVariantDark = Color(0xFFB8C4D8)
val surfaceContainerLowestDark = Color(0xFF0A1322)
val surfaceContainerLowDark = jarvisDarkNavySurface
val surfaceContainerDark = jarvisDarkNavySurface
val surfaceContainerHighDark = jarvisDarkNavySurfaceHigh
val surfaceContainerHighestDark = Color(0xFF28365A)
val inverseSurfaceDark = Color(0xFFE3E9F2)
val inverseOnSurfaceDark = jarvisDarkNavy
val outlineDark = jarvisDarkNavyOutline
val outlineVariantDark = Color(0xFF2A3754)
val inversePrimaryDark = Color(0xFF0B57D0)
val surfaceDimDark = jarvisDarkNavy
val surfaceBrightDark = jarvisDarkNavySurfaceHigh
val scrimDark = Color(0xFF000000)

// Non-semantic static palette colors (md.ref.palette), unchanged across light and dark themes.
val staticGreen60: Color = Color(0xFF1AA64A)
