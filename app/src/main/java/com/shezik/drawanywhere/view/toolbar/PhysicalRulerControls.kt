/*
DrawAnywhere: An Android application that lets you draw on top of other apps.
Copyright (C) 2025-2026 shezik

This program is free software: you can redistribute it and/or modify it under the
terms of the GNU Affero General Public License as published by the Free Software
Foundation, either version 3 of the License, or (at your option) any later version.

This program is distributed in the hope that it will be useful, but WITHOUT ANY
WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A
PARTICULAR PURPOSE. See the GNU Affero General Public License for more details.

You should have received a copy of the GNU Affero General Public License along
with this program. If not, see <https://www.gnu.org/licenses/>.
*/

package com.shezik.drawanywhere.view.toolbar

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.shezik.drawanywhere.R
import com.shezik.drawanywhere.ui.theme.DrawAnywhereTheme
import com.shezik.drawanywhere.view.canvas.PhysicalRulerController
import java.util.Locale

@Composable
fun PhysicalRulerControls(controller: PhysicalRulerController) {
    val state by controller.state.collectAsState()
    var calibrating by remember { mutableStateOf(!state.isCalibrated) }

    DrawAnywhereTheme {
        Column(
            modifier = Modifier
                .widthIn(max = 300.dp)
                .background(Color(0xE61A2026), RoundedCornerShape(18.dp))
                .padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { calibrating = !calibrating }) {
                    Icon(
                        imageVector = Icons.Default.Tune,
                        contentDescription = stringResource(R.string.physical_ruler_calibrate),
                        tint = Color.White,
                    )
                }
                IconButton(onClick = controller::recenter) {
                    Icon(
                        imageVector = Icons.Default.CenterFocusStrong,
                        contentDescription = stringResource(R.string.physical_ruler_recenter),
                        tint = Color.White,
                    )
                }
                Text(
                    text = stringResource(R.string.physical_ruler),
                    color = Color.White,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { controller.setEnabled(false) }) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.physical_ruler_exit),
                        tint = Color.White,
                    )
                }
            }

            if (calibrating || !state.isCalibrated) {
                Text(
                    text = stringResource(R.string.physical_ruler_calibration_instructions),
                    color = Color.White.copy(alpha = 0.82f),
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    text = stringResource(R.string.physical_ruler_calibration_reference),
                    color = Color.White,
                    style = MaterialTheme.typography.labelSmall,
                )
                Canvas(Modifier.fillMaxWidth().height(24.dp)) {
                    val pxWidth = controller.pixelsPerCm * 3f
                    val lineWidth = pxWidth.coerceAtMost(size.width - 16.dp.toPx())
                    val startX = (size.width - lineWidth) / 2f
                    val centerY = size.height / 2f
                    drawLine(Color(0xFF80F4FF), androidx.compose.ui.geometry.Offset(startX, centerY), androidx.compose.ui.geometry.Offset(startX + lineWidth, centerY), 2.dp.toPx())
                    drawLine(Color.White, androidx.compose.ui.geometry.Offset(startX, centerY - 5.dp.toPx()), androidx.compose.ui.geometry.Offset(startX, centerY + 5.dp.toPx()), 1.dp.toPx())
                    drawLine(Color.White, androidx.compose.ui.geometry.Offset(startX + lineWidth, centerY - 5.dp.toPx()), androidx.compose.ui.geometry.Offset(startX + lineWidth, centerY + 5.dp.toPx()), 1.dp.toPx())
                }
                Slider(
                    value = state.calibrationFactor,
                    onValueChange = controller::previewCalibrationFactor,
                    valueRange = PhysicalRulerController.CALIBRATION_MIN..PhysicalRulerController.CALIBRATION_MAX,
                    steps = 149,
                )
                Text(
                    text = stringResource(
                        R.string.physical_ruler_calibration_factor,
                        String.format(Locale.ROOT, "%.2f", state.calibrationFactor),
                    ),
                    color = Color.White,
                    style = MaterialTheme.typography.labelSmall,
                )
                Button(
                    onClick = {
                        controller.saveCalibration()
                        calibrating = false
                    },
                    modifier = Modifier.align(Alignment.End),
                ) {
                    Text(stringResource(R.string.physical_ruler_save_calibration))
                }
            }
        }
    }
}
