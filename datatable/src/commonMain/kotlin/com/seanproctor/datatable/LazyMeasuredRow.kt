/*
 * Copyright 2026 Sean Proctor
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.seanproctor.datatable

import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection

/**
 * One fully measured horizontal band of the table: the column header row, a body row, a sticky
 * header/footer row, or the `footer` slot.
 *
 * The [background] spans the table's width and is not scrolled horizontally. The [cells] are laid
 * out left to right in [columnWidths] (aligned per [columnAlignment]) and do scroll horizontally.
 * When [columnWidths] is null (the `footer` slot) every cell is placed at the band's origin.
 */
internal class MeasuredTableRow(
    val isHeader: Boolean,
    val isFooter: Boolean,
    val height: Int,
    private val background: Placeable?,
    private val cells: List<Placeable>,
    private val columnWidths: IntArray?,
    private val columnAlignment: List<Alignment>?,
    private val layoutDirection: LayoutDirection,
) {
    /**
     * Places the band with its top at [y]. Content scrolled horizontally by [offsetX]. Anything
     * outside the vertical range [upperBound]..[lowerBound] is clipped, so body rows never draw
     * under sticky headers and footers. Cells are also clipped to the band itself, so a cell
     * taller than its row does not draw over its neighbors.
     */
    fun place(
        scope: Placeable.PlacementScope,
        offsetX: Int,
        y: Int,
        upperBound: Int,
        lowerBound: Int,
    ) {
        val top = maxOf(upperBound, y)
        val bottom = minOf(lowerBound, y + height)
        with(scope) {
            background?.let { placeClipped(it, 0, y, top, bottom) }
            var x = offsetX
            cells.forEachIndexed { index, placeable ->
                if (columnWidths == null) {
                    placeClipped(placeable, offsetX, y, top, bottom)
                } else {
                    val columnWidth = columnWidths[index]
                    val alignmentOffset = columnAlignment!![index].align(
                        size = IntSize(placeable.width, placeable.height),
                        space = IntSize(columnWidth, height),
                        layoutDirection = layoutDirection
                    )
                    placeClipped(
                        placeable,
                        x + alignmentOffset.x,
                        y + alignmentOffset.y,
                        top,
                        bottom
                    )
                    x += columnWidth
                }
            }
        }
    }

}

private fun Placeable.PlacementScope.placeClipped(
    placeable: Placeable,
    x: Int,
    y: Int,
    upperBound: Int,
    lowerBound: Int,
) {
    placeable.placeWithLayer(x, y) {
        shape = BandClipShape(
            top = (upperBound - y).toFloat(),
            bottom = (lowerBound - y).toFloat(),
        )
        clip = true
    }
}

/** Clips a placeable to the vertical band [top]..[bottom], in the placeable's own coordinates. */
private data class BandClipShape(val top: Float, val bottom: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val rect = size.toRect()
        return Outline.Rectangle(
            rect.copy(
                top = maxOf(rect.top, top),
                bottom = minOf(rect.bottom, bottom),
            )
        )
    }
}
