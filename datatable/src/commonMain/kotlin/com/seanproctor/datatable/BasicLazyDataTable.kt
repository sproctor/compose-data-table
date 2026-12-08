/*
 * Copyright 2019 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.seanproctor.datatable

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.layout.SubcomposeMeasureScope
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.constrain
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isFinite
import androidx.compose.ui.unit.isSpecified
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private enum class LazySlots {
    ColumnHeaders,
    Footer,
    FooterBackground,
}

private data class StickySlot(val isHeader: Boolean, val index: Int)

private data class BodySlot(val key: Any)

/**
 * A data table that composes and measures only the rows in its viewport, for tables with many
 * rows.
 *
 * Compared with [BasicDataTable]:
 * - Column widths can't depend on composed body cells, so columns take a [LazyTableColumnWidth]
 *   ([LazyTableColumnWidth.Fixed], [LazyTableColumnWidth.Flex], [LazyTableColumnWidth.Fraction],
 *   their combinations, or [LazyTableColumnWidth.PerRow] to fit content computed from the data).
 * - Rows are declared with [LazyDataTableScope.rows]/[LazyDataTableScope.items] and each row's
 *   builder only runs when the row is laid out. Sticky rows are declared with
 *   [LazyDataTableScope.headerRow] and [LazyDataTableScope.footerRow] instead of
 *   `isHeader`/`isFooter`.
 * - Rows that scroll out of view are disposed. Give rows a `key` to keep cell state attached to
 *   the right row when the data is reordered.
 *
 * With a [rowHeight] the scroll extent is exact. Without one, the height of rows that haven't been
 * measured yet is estimated from the average height of the rows measured so far, so
 * [DataTableScrollState.totalSize] can change while scrolling.
 *
 * @param columns The table's columns.
 * @param modifier Modifier for the table. Give it a bounded height (e.g. `fillMaxSize()`), or every
 * row will be composed.
 * @param state Scroll state, shared with [BasicDataTable].
 * @param separator Drawn at the bottom of each row except the last.
 * @param headerHeight Height used for intrinsic measurements of the column header row.
 * @param rowHeight Height of every row (including the column header row, as in [BasicDataTable]).
 * When unspecified, each row is as tall as its tallest cell.
 * @param contentPadding Padding around each cell's content.
 * @param headerBackgroundColor Background of the column header row.
 * @param footerBackgroundColor Background of the [footer].
 * @param footer Optional content stuck to the bottom of the table, above the [LazyDataTableScope.footerRow]s.
 * @param cellContentProvider Renders cells and headers (styling and sort UI).
 * @param sortColumnIndex Index of the sorted column, if any.
 * @param sortAscending Whether the sorted column is ascending.
 * @param logger Optional logging of layout decisions, for debugging.
 * @param content Declares the rows.
 */
@Composable
fun BasicLazyDataTable(
    columns: List<LazyDataColumn>,
    modifier: Modifier = Modifier,
    state: DataTableState = rememberDataTableState(),
    separator: @Composable () -> Unit = { },
    headerHeight: Dp = Dp.Unspecified,
    rowHeight: Dp = Dp.Unspecified,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp),
    headerBackgroundColor: Color = Color.Unspecified,
    footerBackgroundColor: Color = Color.Unspecified,
    footer: (@Composable () -> Unit)? = null,
    cellContentProvider: CellContentProvider = DefaultCellContentProvider,
    sortColumnIndex: Int? = null,
    sortAscending: Boolean = true,
    logger: ((String) -> Unit)? = null,
    content: LazyDataTableScope.() -> Unit
) {
    val tableScope = LazyDataTableScopeImpl(content)
    val columnCount = columns.size
    val bodyCount = tableScope.bodyCount
    val stickyHeaderCount = tableScope.stickyHeaders.size
    val stickyFooterCount = tableScope.stickyFooters.size

    fun checkCells(row: LazyTableRowScopeImpl, description: String) {
        check(row.cells.size <= columnCount) { "$description has too many cells." }
        check(row.cells.size >= columnCount) { "$description doesn't have enough cells." }
    }

    @Composable
    fun RowContent(row: LazyTableRowScopeImpl, showSeparator: Boolean) {
        Box(
            Modifier
                .background(row.backgroundColor)
                .fillMaxSize()
                .then(if (row.onClick != null) Modifier.clickable { row.onClick?.invoke() } else Modifier)
        ) {
            if (showSeparator) {
                Box(Modifier.align(Alignment.BottomStart)) {
                    separator()
                }
            }
        }
        row.cells.forEachIndexed { columnIndex, cellData ->
            Box(Modifier.padding(contentPadding)) {
                cellContentProvider.RowCellContent {
                    cellData(TableCellScopeImpl(columnIndex))
                }
            }
        }
    }

    // Slot content: the band's background first, then exactly one composable per cell.
    val columnHeadersContent = @Composable {
        Box(
            Modifier
                .background(headerBackgroundColor)
                .fillMaxSize()
        ) {
            Box(Modifier.align(Alignment.BottomStart)) {
                separator()
            }
        }
        columns.forEachIndexed { columnIndex, columnDefinition ->
            val sorted = columnIndex == sortColumnIndex
            cellContentProvider.HeaderCellContent(
                sorted = sorted,
                sortAscending = sortAscending,
                isSortIconTrailing = columnDefinition.isSortIconTrailing,
                onClick = columnDefinition.onSort?.let {
                    { it(columnIndex, if (sorted) !sortAscending else sortAscending) }
                }
            ) {
                Box(Modifier.padding(contentPadding)) {
                    columnDefinition.header()
                }
            }
        }
    }
    val stickyContents = List(stickyHeaderCount + stickyFooterCount) { i ->
        val isHeader = i < stickyHeaderCount
        val index = if (isHeader) i else i - stickyHeaderCount
        val row = LazyTableRowScopeImpl().apply {
            (if (isHeader) tableScope.stickyHeaders[index] else tableScope.stickyFooters[index])()
        }
        checkCells(row, if (isHeader) "Header row $index" else "Footer row $index")
        val showSeparator = isHeader || index < stickyFooterCount - 1
        StickySlot(isHeader, index) to @Composable { RowContent(row, showSeparator) }
    }
    // One lambda per body row for this composition, so re-measuring (e.g. while scrolling) hands
    // SubcomposeLayout the same lambda and rows that stay on screen don't recompose. The row's
    // builder runs inside the slot's composition, so state it reads recomposes just that row.
    // Pruned to the rows laid out in each pass, so scrolling doesn't accumulate entries.
    val bodyContents = HashMap<Int, @Composable () -> Unit>()
    fun bodyContent(bodyIndex: Int): @Composable () -> Unit = bodyContents.getOrPut(bodyIndex) {
        val showSeparator = bodyIndex < bodyCount - 1 || stickyFooterCount > 0
        @Composable {
            val row = tableScope.buildRow(bodyIndex)
            checkCells(row, "Row $bodyIndex")
            RowContent(row, showSeparator)
        }
    }
    val footerBackground = @Composable {
        Box(
            Modifier
                .background(footerBackgroundColor)
                .fillMaxSize()
        )
    }

    val layoutDirection = LocalLayoutDirection.current
    val heightIndex = remember { RowHeightIndex() }
    val perRowCache = remember { PerRowWidthCache() }
    val columnAlignment = columns.map { it.alignment }
    val verticalScroll = state.verticalScrollState
    val horizontalScroll = state.horizontalScrollState

    // Rows that leave the window aren't subcomposed in the next pass, so SubcomposeLayout disposes
    // their compositions (no reuse pool: a parked composition would keep its effects running).
    SubcomposeLayout(
        modifier = modifier
            .clip(RectangleShape)
            .then(verticalScroll.awaitLayoutModifier)
            .scrollable(
                state = verticalScroll,
                orientation = Orientation.Vertical,
                interactionSource = verticalScroll.internalInteractionSource,
            )
            .then(horizontalScroll.awaitLayoutModifier)
            .scrollable(
                state = horizontalScroll,
                orientation = Orientation.Horizontal,
                interactionSource = horizontalScroll.internalInteractionSource,
            )
    ) { constraints ->
        val fixedRowHeight = if (rowHeight.isSpecified) rowHeight.roundToPx() else null

        // 1. Column headers and sticky rows: always composed, and the only rows widths look at.
        val columnHeaders = RowMeasurables(
            subcompose(LazySlots.ColumnHeaders, columnHeadersContent),
            columnCount,
            isColumnHeader = true,
        )
        val stickyRows = stickyContents.map { (slot, slotContent) ->
            RowMeasurables(subcompose(slot, slotContent), columnCount)
        }
        val stickyHeaders = stickyRows.subList(0, stickyHeaderCount)
        val stickyFooters = stickyRows.subList(stickyHeaderCount, stickyRows.size)

        // 2. Column widths, from the column header row, the sticky rows and PerRow functions.
        val nonBodyRows = listOf(columnHeaders) + stickyRows
        fun intrinsicHeight(row: RowMeasurables) =
            (if (row.isColumnHeader) headerHeight else rowHeight).roundToPxOrInf(this)

        val horizontalPadding = contentPadding.calculateStartPadding(layoutDirection).roundToPx() +
            contentPadding.calculateEndPadding(layoutDirection).roundToPx()

        perRowCache.beginPass()
        fun resolve(spec: LazyTableColumnWidth.Inflexible, column: Int, ordinal: IntArray): Int = when (spec) {
            is LazyTableColumnWidth.Fixed -> spec.width.roundToPx()
            is LazyTableColumnWidth.Fraction ->
                if (constraints.hasBoundedWidth) (constraints.maxWidth * spec.fraction).roundToInt() else 0

            is LazyTableColumnWidth.PerRow -> {
                // Each PerRow in a column (e.g. both sides of a Min) has its own cache entry.
                val bodyWidth = perRowCache.widthOf(spec, column, ordinal[0]++, bodyCount)
                    ?.let { it.roundToPx() + horizontalPadding } ?: 0
                nonBodyRows.fold(bodyWidth) { acc, row ->
                    max(acc, row.cell(column).maxIntrinsicWidth(intrinsicHeight(row)))
                }
            }

            is LazyTableColumnWidth.Min -> min(resolve(spec.a, column, ordinal), resolve(spec.b, column, ordinal))
            is LazyTableColumnWidth.Max -> max(resolve(spec.a, column, ordinal), resolve(spec.b, column, ordinal))
        }

        var totalFlex = 0.0
        val columnWidths = IntArray(columnCount)
        for (column in 0 until columnCount) {
            val spec = columns[column].width
            val base = spec.inflexibleBase
            columnWidths[column] = if (base != null) {
                resolve(base, column, intArrayOf(0))
            } else {
                nonBodyRows.maxOfOrNull { it.cell(column).minIntrinsicWidth(intrinsicHeight(it)) } ?: 0
            }
            totalFlex += spec.flexValue
        }
        perRowCache.endPass()
        val neededColumnWidth = columnWidths.sum()
        var remainingSpace = max(constraints.minWidth, neededColumnWidth) - neededColumnWidth

        // Grow flexible columns to fill the minimum width (the whole width with fillMaxWidth).
        // Weights are summed in Double so very large finite weights don't overflow to infinity.
        if (totalFlex > 0 && remainingSpace > 0) {
            for (column in 0 until columnCount) {
                val flex = columns[column].width.flexValue.toDouble()
                if (flex > 0) {
                    val roundedSpace = (remainingSpace * (flex / totalFlex)).roundToInt()
                    totalFlex -= flex
                    if (totalFlex > 0) {
                        columnWidths[column] += roundedSpace
                        remainingSpace -= roundedSpace
                    } else {
                        columnWidths[column] += remainingSpace
                        remainingSpace = 0
                    }
                }
            }
        }

        val totalWidth = columnWidths.sum()
        val tableWidth = totalWidth.coerceIn(constraints.minWidth, constraints.maxWidth)

        fun RowMeasurables.measureRow(isHeader: Boolean, isFooter: Boolean): MeasuredTableRow {
            val cells = List(columnCount) { column ->
                cell(column).measure(Constraints(minWidth = 0, maxWidth = columnWidths[column]))
            }
            val height = fixedRowHeight ?: cells.maxOfOrNull { it.height } ?: 0
            return MeasuredTableRow(
                isHeader = isHeader,
                isFooter = isFooter,
                height = height,
                background = background.measure(Constraints.fixed(tableWidth, height)),
                cells = cells,
                columnWidths = columnWidths,
                columnAlignment = columnAlignment,
                layoutDirection = layoutDirection,
            )
        }

        // 3. Everything that isn't a body row, so the body's share of the viewport is known.
        val headerRows = buildList {
            add(columnHeaders.measureRow(isHeader = true, isFooter = false))
            stickyHeaders.forEach { add(it.measureRow(isHeader = true, isFooter = false)) }
        }
        val footerRows = stickyFooters.mapTo(mutableListOf()) { it.measureRow(isHeader = false, isFooter = true) }
        if (footer != null) {
            val footerPlaceables = subcompose(LazySlots.Footer, footer).map {
                it.measure(Constraints(minWidth = max(constraints.minWidth, tableWidth)))
            }
            val height = footerPlaceables.maxOfOrNull { it.height } ?: 0
            val footerBackgroundPlaceable = subcompose(LazySlots.FooterBackground, footerBackground)
                .firstOrNull()
                ?.measure(Constraints.fixed(tableWidth, height))
            // The footer slot sits above the sticky footer rows.
            footerRows.add(
                0,
                MeasuredTableRow(
                    isHeader = false,
                    isFooter = true,
                    height = height,
                    background = footerBackgroundPlaceable,
                    cells = footerPlaceables,
                    columnWidths = null,
                    columnAlignment = null,
                    layoutDirection = layoutDirection,
                )
            )
        }
        val chromeHeight = headerRows.sumOf { it.height } + footerRows.sumOf { it.height }

        // 4. Body row heights. Without a fixed height, measured heights are kept by row key and
        // indexed by position for this row declaration (see RowHeightIndex).
        val heights = if (fixedRowHeight == null) {
            heightIndex.also {
                it.ensure(columnWidths, density, fontScale)
                it.sync(tableScope)
            }
        } else {
            null
        }

        fun estimatedBodyHeight(): Long =
            if (fixedRowHeight != null) fixedRowHeight.toLong() * bodyCount else heights!!.prefix(bodyCount)

        // Pull the scroll position back in range if the content shrank since the last pass.
        if (constraints.hasBoundedHeight) {
            verticalScroll.coerceOffset(clampToInt(chromeHeight + estimatedBodyHeight() - constraints.maxHeight))
        }
        val scrollOffset = verticalScroll.offset

        // Body coordinates to fill: the viewport minus the sticky headers and footers.
        val windowEnd: Long = if (constraints.hasBoundedHeight) {
            scrollOffset.toLong() + max(0, constraints.maxHeight - chromeHeight)
        } else {
            Long.MAX_VALUE
        }

        // 5. First body row intersecting the window, and its (estimated) top.
        var firstBody = 0
        var firstBodyTop = 0L
        if (fixedRowHeight != null) {
            if (fixedRowHeight > 0) {
                firstBody = (scrollOffset / fixedRowHeight).coerceAtMost(max(0, bodyCount - 1))
                firstBodyTop = firstBody.toLong() * fixedRowHeight
            }
        } else if (bodyCount > 0) {
            firstBody = heights!!.rowAt(scrollOffset.toLong())
            firstBodyTop = heights.prefix(firstBody)
        }

        // 6. Compose and measure body rows one at a time until the window is covered.
        val measuredBody = mutableListOf<MeasuredTableRow>()
        val composedRows = HashSet<Int>()
        var nextBody = firstBody
        var bodyBottom = firstBodyTop
        while (nextBody < bodyCount && bodyBottom < windowEnd) {
            val measured = RowMeasurables(
                subcompose(BodySlot(tableScope.keyOf(nextBody)), bodyContent(nextBody)),
                columnCount,
            ).measureRow(isHeader = false, isFooter = false)
            heights?.record(nextBody, measured.height)
            composedRows += nextBody
            measuredBody += measured
            bodyBottom += measured.height
            nextBody++
        }
        bodyContents.keys.retainAll(composedRows)

        val totalHeight = clampToInt(chromeHeight + estimatedBodyHeight())
        val tableSize = constraints.constrain(IntSize(tableWidth, max(constraints.minHeight, totalHeight)))
        logger?.invoke(
            "Lazy data table size: $tableSize, body rows ${firstBody until nextBody} of $bodyCount"
        )

        verticalScroll.totalSize = totalHeight
        horizontalScroll.totalSize = totalWidth
        verticalScroll.viewportSize = tableSize.height
        horizontalScroll.viewportSize = tableSize.width
        // Estimates may have been corrected by this pass; the next pass uses the new range.
        verticalScroll.coerceOffset(totalHeight - tableSize.height)
        horizontalScroll.coerceOffset(totalWidth - tableSize.width)

        layout(tableSize.width, tableSize.height) {
            val viewportHeight = tableSize.height
            val offsetX = -horizontalScroll.offset
            var headerOffset = 0
            headerRows.forEach { row ->
                row.place(this, offsetX, headerOffset, 0, viewportHeight)
                headerOffset += row.height
            }
            var footerOffset = viewportHeight
            footerRows.asReversed().forEach { row ->
                footerOffset -= row.height
                row.place(this, offsetX, footerOffset, 0, viewportHeight)
            }
            var top = firstBodyTop - scrollOffset
            measuredBody.forEach { row ->
                val y = top.toInt()
                top += row.height
                if (y > -row.height && y < viewportHeight) {
                    row.place(this, offsetX, y + headerOffset, upperBound = headerOffset, lowerBound = footerOffset)
                }
            }
        }
    }
}

/**
 * Scroll state holds Int pixels; a larger extent (billions of pixels) is capped rather than
 * allowed to wrap to a negative size.
 */
private fun clampToInt(value: Long): Int =
    value.coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()

/** The measurables of one row's slot: its background followed by one per cell. */
private class RowMeasurables(
    measurables: List<Measurable>,
    columnCount: Int,
    val isColumnHeader: Boolean = false,
) {
    init {
        check(measurables.size == columnCount + 1) {
            "Each cell must emit exactly one layout; got ${measurables.size - 1} for $columnCount columns."
        }
    }

    val background: Measurable = measurables[0]
    private val cells: List<Measurable> = measurables.subList(1, measurables.size)

    fun cell(column: Int): Measurable = cells[column]
}

/**
 * Max of each [LazyTableColumnWidth.PerRow]'s per-row widths, one entry per PerRow position (column
 * and order within the column's width spec, so both inputs of a `Min`/`Max` stay cached).
 * Recomputed only when the PerRow's identity ([LazyTableColumnWidth.PerRow.key], else the
 * instance) or the row count changes. Kept in Dp so a density change needs no recomputation.
 * Entries not used in a pass are dropped.
 */
private class PerRowWidthCache {
    private class Entry(val identity: Any, val bodyCount: Int, val width: Dp)

    private val entries = HashMap<Long, Entry>()
    private val used = HashSet<Long>()

    fun beginPass() {
        used.clear()
    }

    fun widthOf(spec: LazyTableColumnWidth.PerRow, column: Int, ordinal: Int, bodyCount: Int): Dp? {
        if (bodyCount == 0) return null
        val slot = (column.toLong() shl 32) or ordinal.toLong()
        used += slot
        val identity: Any = spec.key ?: spec
        entries[slot]?.takeIf { it.identity == identity && it.bodyCount == bodyCount }?.let { return it.width }
        var width = 0.dp
        for (row in 0 until bodyCount) {
            val rowWidth = spec.width(row)
            if (rowWidth.isSpecified && rowWidth.isFinite && rowWidth > width) {
                width = rowWidth
            }
        }
        entries[slot] = Entry(identity, bodyCount, width)
        return width
    }

    fun endPass() {
        entries.keys.retainAll(used)
    }
}

/**
 * Measured body row heights, used without a fixed row height to estimate the scroll extent and to
 * find the first visible row.
 *
 * Heights are remembered by row key (the index for rows without one), so they follow rows that
 * move. For the current row declaration they're also indexed by position in two Fenwick trees
 * (sum of known heights, count of known rows), so the estimated top of any row, i.e. known heights
 * above it plus the average for the unknown ones, takes O(log n) and the first row at a scroll
 * offset O(log^2 n) instead of a scan from row 0.
 *
 * Everything is dropped when the resolved column widths, density or font scale change, since
 * those can change every row's height. When the row declaration changes, heights of keys that no
 * longer exist are dropped.
 */
private class RowHeightIndex {
    private val byKey = HashMap<Any, Int>()
    private var settings: List<Any>? = null

    private var scope: LazyDataTableScopeImpl? = null
    private var count = 0
    private var heightAt = IntArray(0)
    private var sumTree = LongArray(1)
    private var countTree = IntArray(1)
    private var knownSum = 0L
    private var knownCount = 0

    fun ensure(columnWidths: IntArray, density: Float, fontScale: Float) {
        val newSettings = listOf(columnWidths.toList(), density, fontScale)
        if (newSettings != settings) {
            settings = newSettings
            byKey.clear()
            scope = null
        }
    }

    /** Re-indexes the remembered heights for [newScope]'s rows if the declaration changed. */
    fun sync(newScope: LazyDataTableScopeImpl) {
        if (newScope === scope) return
        scope = newScope
        count = newScope.bodyCount
        heightAt = IntArray(count) { -1 }
        sumTree = LongArray(count + 1)
        countTree = IntArray(count + 1)
        knownSum = 0
        knownCount = 0
        if (byKey.isEmpty()) return
        val retained = HashMap<Any, Int>()
        for (index in 0 until count) {
            val key = newScope.keyOf(index)
            val height = byKey[key] ?: continue
            retained[key] = height
            set(index, height)
        }
        byKey.clear()
        byKey.putAll(retained)
    }

    fun record(index: Int, height: Int) {
        byKey[scope!!.keyOf(index)] = height
        set(index, height)
    }

    private fun set(index: Int, height: Int) {
        val old = heightAt[index]
        if (old == height) return
        val sumDelta = height.toLong() - max(old, 0)
        val countDelta = if (old < 0) 1 else 0
        heightAt[index] = height
        knownSum += sumDelta
        knownCount += countDelta
        var i = index + 1
        while (i <= count) {
            sumTree[i] += sumDelta
            countTree[i] += countDelta
            i += i and -i
        }
    }

    private val averageHeight: Long
        get() = if (knownCount == 0) 0 else knownSum / knownCount

    /** Estimated top of row [index] (= total height of rows `0 until index`). */
    fun prefix(index: Int): Long {
        var sum = 0L
        var known = 0
        var i = index
        while (i > 0) {
            sum += sumTree[i]
            known += countTree[i]
            i -= i and -i
        }
        return sum + (index - known) * averageHeight
    }

    /** Last row whose estimated top is at or above [offset]; row 0 when nothing is known yet. */
    fun rowAt(offset: Long): Int {
        if (knownCount == 0) return 0
        var low = 0
        var high = count - 1
        while (low < high) {
            val mid = (low + high + 1) ushr 1
            if (prefix(mid) <= offset) low = mid else high = mid - 1
        }
        return low
    }
}
