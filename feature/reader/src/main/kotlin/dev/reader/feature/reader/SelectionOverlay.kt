package dev.reader.feature.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.reader.feature.reader.pagination.SelectionHandle
import kotlin.math.roundToInt

private val HandleSize = 28.dp
private const val BarHeightDp = 48f

/**
 * Оверлей выделения текста: два перетаскиваемых маркера и контекстная панель
 * («Копировать», опционально «Заметка»/«Перевод»). Координаты [startRoot]/[endRoot] —
 * в px контейнера оверлея; drag конвертируется в локальные координаты блока
 * ([blockOffset] — позиция блока в том же контейнере).
 *
 * Оверлей прозрачен и тапы не перехватывает: снятие выделения — тапом по тексту (VM).
 */
@Composable
fun SelectionOverlay(
    startRoot: Offset,
    endRoot: Offset,
    blockOffset: Offset,
    aiEnabled: Boolean,
    onDrag: (SelectionHandle, Float, Float) -> Unit,
    onCopy: () -> Unit,
    onAddNote: (() -> Unit)? = null,
    onTranslate: (() -> Unit)? = null,
) {
    val density = LocalDensity.current
    val handlePx = with(density) { HandleSize.toPx() }
    val barHeightPx = with(density) { BarHeightDp.dp.toPx() }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val maxX = constraints.maxWidth.toFloat()
        val maxY = constraints.maxHeight.toFloat()

        // Контекстная панель: над начальным маркером; у верхнего края — под конечным.
        // Полная ширина + выравнивание по половине экрана — панель не уходит за границы.
        val aboveY = startRoot.y - barHeightPx - 8f
        val barY = if (aboveY >= 8f) {
            aboveY
        } else {
            (endRoot.y + handlePx / 2f + 8f).coerceAtMost(maxY - barHeightPx - 8f)
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .offset { IntOffset(0, barY.roundToInt()) },
            horizontalArrangement = if (startRoot.x > maxX / 2f) Arrangement.End else Arrangement.Start,
        ) {
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                tonalElevation = 3.dp,
            ) {
                Row {
                    TextButton(onClick = onCopy) { Text("Копировать") }
                    if (onAddNote != null) {
                        TextButton(onClick = onAddNote) { Text("Заметка") }
                    }
                    if (aiEnabled && onTranslate != null) {
                        TextButton(onClick = onTranslate) { Text("Перевод") }
                    }
                }
            }
        }

        SelectionHandleMarker(SelectionHandle.START, startRoot, blockOffset, handlePx, onDrag)
        SelectionHandleMarker(SelectionHandle.END, endRoot, blockOffset, handlePx, onDrag)
    }
}

/**
 * Маркер выделения: кружок у края диапазона, перетаскиваемый жестом drag.
 * Во время жеста позиция = снимок на старте + накопленный сдвиг (эхо VM не двигает
 * маркер дважды); по завершении маркер притягивается к позиции из VM.
 */
@Composable
private fun SelectionHandleMarker(
    handle: SelectionHandle,
    root: Offset,
    blockOffset: Offset,
    handlePx: Float,
    onDrag: (SelectionHandle, Float, Float) -> Unit,
) {
    val currentRoot by rememberUpdatedState(root)
    val currentBlockOffset by rememberUpdatedState(blockOffset)
    // Снимок позиции на старте жеста: пока жест активен, эхо VM маркер не двигает.
    var dragStartRoot by remember(handle) { mutableStateOf<Offset?>(null) }
    var dragOffset by remember(handle) { mutableStateOf(Offset.Zero) }
    val base = dragStartRoot ?: currentRoot

    Box(
        modifier = Modifier
            .offset {
                IntOffset(
                    (base.x + dragOffset.x - handlePx / 2f).roundToInt(),
                    (base.y + dragOffset.y - handlePx / 2f).roundToInt(),
                )
            }
            .size(HandleSize)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
            .border(1.dp, MaterialTheme.colorScheme.primary, CircleShape)
            .pointerInput(handle) {
                detectDragGestures(
                    onDragStart = {
                        dragStartRoot = currentRoot
                        dragOffset = Offset.Zero
                    },
                    onDrag = { _, amount ->
                        dragOffset += amount
                        val current = (dragStartRoot ?: currentRoot) + dragOffset
                        // Маркер живёт в координатах контейнера; VM ждёт локальных координат блока.
                        onDrag(handle, current.x - currentBlockOffset.x, current.y - currentBlockOffset.y)
                    },
                    onDragEnd = {
                        dragStartRoot = null
                        dragOffset = Offset.Zero
                    },
                    onDragCancel = {
                        dragStartRoot = null
                        dragOffset = Offset.Zero
                    },
                )
            },
    )
}
