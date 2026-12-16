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

package com.google.ai.edge.gallery

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import com.google.ai.edge.gallery.ui.modelmanager.ModelManagerViewModel
import com.google.ai.edge.gallery.ui.navigation.GalleryNavHost

/**
 * Top level composable representing the main screen of the application.
 *
 * LocalJarvis: forces a right-to-left [LayoutDirection] for the entire tree so the Persian UI is
 * mirrored regardless of the system locale. Persian (Farsi) is a right-to-left script, and even
 * when the app's resources resolve to `values-fa`, Compose still inherits the layout direction
 * from the platform configuration on devices whose system language is LTR. Forcing RTL here
 * guarantees chat bubbles, the drawer, the top app bar, and the chat input all flow the way a
 * Persian speaker expects.
 */
@Composable
fun GalleryApp(
  navController: NavHostController = rememberNavController(),
  modelManagerViewModel: ModelManagerViewModel,
) {
  CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
    GalleryNavHost(navController = navController, modelManagerViewModel = modelManagerViewModel)
  }
}
