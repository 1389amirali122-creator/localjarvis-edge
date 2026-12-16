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

@file:OptIn(ExperimentalMaterial3Api::class)

package com.google.ai.edge.gallery

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.ai.edge.gallery.data.AppBarAction
import com.google.ai.edge.gallery.data.AppBarActionType

/** The top app bar. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GalleryTopAppBar(
  title: String,
  modifier: Modifier = Modifier,
  leftAction: AppBarAction? = null,
  rightAction: AppBarAction? = null,
  scrollBehavior: TopAppBarScrollBehavior? = null,
  subtitle: String = "",
) {
  // LocalJarvis: the brand title is rendered in the Jarvis cyan primary color so the word
  // mark pops against the dark navy top app bar. Non-brand titles (e.g. task labels) keep
  // the upstream onSurface color.
  val isBrandTitle = title == stringResource(R.string.app_name)
  val titleColor =
    if (isBrandTitle) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
  CenterAlignedTopAppBar(
    title = {
      Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          if (isBrandTitle) {
            Icon(
              painterResource(R.drawable.logo),
              modifier = Modifier.size(20.dp),
              contentDescription = null,
              // LocalJarvis: tint the logo drawable with the cyan primary so it matches the
              // word mark instead of inheriting whatever colors the vector drawable ships.
              tint = MaterialTheme.colorScheme.primary,
            )
          }
          BasicText(
            text = title,
            maxLines = 1,
            color = { titleColor },
            style =
              if (isBrandTitle) {
                MaterialTheme.typography.titleMedium.copy(
                  fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold
                )
              } else {
                MaterialTheme.typography.titleMedium
              },
            autoSize =
              TextAutoSize.StepBased(minFontSize = 14.sp, maxFontSize = 16.sp, stepSize = 1.sp),
          )
        }
        if (subtitle.isNotEmpty()) {
          Text(
            subtitle,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.secondary,
          )
        }
      }
    },
    modifier = modifier,
    scrollBehavior = scrollBehavior,
    // The button at the left.
    navigationIcon = {
      when (leftAction?.actionType) {
        AppBarActionType.NAVIGATE_UP -> {
          IconButton(onClick = leftAction.actionFn) {
            Icon(
              imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
              contentDescription = stringResource(R.string.cd_navigate_back_icon),
              // LocalJarvis: tint navigation icons with the cyan primary for a consistent
              // brand accent across the top app bar.
              tint = MaterialTheme.colorScheme.primary,
            )
          }
        }
        AppBarActionType.MENU -> {
          IconButton(onClick = leftAction.actionFn) {
            Icon(
              imageVector = Icons.Rounded.Menu,
              contentDescription = stringResource(R.string.cd_menu),
              tint = MaterialTheme.colorScheme.primary,
            )
          }
        }

        else -> {}
      }
    },
    // The "action" component at the right.
    actions = {
      when (rightAction?.actionType) {
        // Click an icon to open "app setting".
        AppBarActionType.APP_SETTING -> {
          IconButton(onClick = rightAction.actionFn) {
            Icon(
              imageVector = Icons.Rounded.Settings,
              contentDescription = stringResource(R.string.cd_app_settings_icon),
              // LocalJarvis: settings icon uses the cyan primary too, matching the menu and
              // back buttons.
              tint = MaterialTheme.colorScheme.primary,
            )
          }
        }

        // Click a button to navigate up.
        AppBarActionType.NAVIGATE_UP -> {
          // LocalJarvis: localize the "Done" button label for Persian.
          TextButton(onClick = rightAction.actionFn) {
            Text(
              stringResource(R.string.done),
              color = MaterialTheme.colorScheme.primary,
            )
          }
        }

        // Click an icon to open "import from URL" dialog.
        AppBarActionType.IMPORT_FROM_URL -> {
          IconButton(onClick = rightAction.actionFn) {
            Icon(
              imageVector = Icons.Rounded.Link,
              contentDescription = stringResource(R.string.cd_hf_import_from_url_button),
              tint = MaterialTheme.colorScheme.primary,
            )
          }
        }

        else -> {}
      }
    },
  )
}
