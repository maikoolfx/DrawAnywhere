package com.shezik.drawanywhere.view.toolbar

import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.shezik.drawanywhere.R
import com.shezik.drawanywhere.ui.theme.DrawAnywhereTheme
import com.shezik.drawanywhere.view.canvas.PrecisionRulerController

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PrecisionRulerControls(controller: PrecisionRulerController) {
    val state by controller.state.collectAsState()

    DrawAnywhereTheme {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .clip(CircleShape)
                .background(Color(0xB8141A20))
                .padding(4.dp),
        ) {
            Icon(
                imageVector = Icons.Default.Straighten,
                contentDescription = stringResource(R.string.precision_ruler_control),
                tint = Color.White,
                modifier = Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(if (state.phase == com.shezik.drawanywhere.view.canvas.RulerPhase.IDLE) Color(0xCC26343B) else Color(0xE000AFC3))
                    .combinedClickable(
                        onClick = controller::onBubbleTap,
                        onLongClick = { controller.setEnabled(false) },
                    ),
            )
            IconButton(
                onClick = controller::undo,
                enabled = state.lines.isNotEmpty(),
                modifier = Modifier.size(44.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Undo,
                    contentDescription = stringResource(R.string.undo_last_ruler_line),
                    tint = if (state.lines.isNotEmpty()) Color.White else Color.White.copy(alpha = 0.35f),
                )
            }
        }
    }
}
